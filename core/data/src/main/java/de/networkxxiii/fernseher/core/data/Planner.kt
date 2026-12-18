package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.api.ApiPickIn
import de.networkxxiii.fernseher.core.api.ApiPlanRequest
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * A plan the server made, for the request it was made for ([key]), when ([at]), and against which
 * programme data ([epg]: the EPG grab the device knew, in epoch seconds).
 */
data class SavedPlan(val key: String, val result: ApiPlanResult, val at: Long, val epg: Long? = null) {
    val time: Instant get() = Instant.ofEpochSecond(at)

    fun toJson(): String = buildJsonObject {
        put("key", key)
        put("at", at)
        if (epg != null) put("epg", epg)
        put("result", ApiJson.encodeToJsonElement(ApiPlanResult.serializer(), result))
    }.toString()

    companion object {
        fun fromJson(text: String): SavedPlan {
            val o = ApiJson.parseToJsonElement(text).jsonObject
            return SavedPlan(
                o.getValue("key").jsonPrimitive.content,
                ApiJson.decodeFromJsonElement(ApiPlanResult.serializer(), o.getValue("result")),
                o.getValue("at").jsonPrimitive.long,
                o["epg"]?.jsonPrimitive?.longOrNull,
            )
        }
    }
}

/** The plan for the background (reminders): what [Planner.current] found. */
sealed interface CurrentPlan {
    data object NoPicks : CurrentPlan
    data class Known(val plan: SavedPlan) : CurrentPlan

    /** No connection and no plan stored for these picks. */
    data object Unknown : CurrentPlan
}

/** The plan of the picks as the planner shows it. [last] is the previous plan for the same picks, if any. */
sealed interface PlanState {
    /** Nothing picked. */
    data object Empty : PlanState
    /**
     * [last] is the stored plan for exactly these picks. [kept] is the stored plan when picks were only
     * taken out since (same mode and channels): the planner shows it without them, so it keeps its place.
     */
    data class Loading(val last: SavedPlan?, val kept: SavedPlan? = null) : PlanState
    data class Ready(val plan: SavedPlan) : PlanState
    data class Failed(val error: SyncError, val last: SavedPlan?, val kept: SavedPlan? = null) : PlanState
}

/** Where the last plan is kept, so the planner shows it without a connection. */
interface PlanStore {
    fun load(): SavedPlan?
    fun save(plan: SavedPlan)

    /** Changes to the picks' airings not yet dismissed ([PlanChanges]). */
    fun loadChanges(): List<PlanChange>
    fun saveChanges(list: List<PlanChange>)

    class Memory : PlanStore {
        @Volatile private var plan: SavedPlan? = null
        @Volatile private var changes: List<PlanChange> = emptyList()
        override fun load() = plan
        override fun save(plan: SavedPlan) {
            this.plan = plan
        }
        override fun loadChanges() = changes
        override fun saveChanges(list: List<PlanChange>) {
            changes = list
        }
    }

    /** A file outside backups (the plan is rebuilt from the picks, which are backed up). */
    class InFile(private val file: File) : PlanStore {
        override fun load(): SavedPlan? = runCatching {
            if (file.exists()) SavedPlan.fromJson(file.readText()) else null
        }.getOrNull()

        /** The planner screen and the reminders may save at once: one writer at a time, each with its own temp file. */
        override fun save(plan: SavedPlan) = write(file, plan.toJson())

        private val changesFile get() = File(file.parentFile, file.name + ".changes")

        override fun loadChanges(): List<PlanChange> =
            runCatching { if (changesFile.exists()) PlanChange.listFromJson(changesFile.readText()) else emptyList() }.getOrDefault(emptyList())

        override fun saveChanges(list: List<PlanChange>) {
            if (list.isEmpty()) synchronized(LOCK) { changesFile.delete() } else write(changesFile, PlanChange.listToJson(list))
        }

        private fun write(target: File, text: String) {
            synchronized(LOCK) {
                runCatching {
                    val tmp = File.createTempFile(target.name, ".tmp", target.parentFile)
                    tmp.writeText(text)
                    if (!tmp.renameTo(target)) tmp.delete()
                }
            }
        }

        private companion object {
            val LOCK = Any()
        }
    }
}

/**
 * The planner: the picks (kept in [Settings], in the website's selection code) and their plan, which
 * the server makes (`POST plan`, the website's own planner). The plan is asked for again when the
 * picks, the preference or the hidden channels change, when the programme data changes, and on
 * [retry]; the last one is kept for when there is no connection.
 */
class Planner(
    private val api: FernseherApi,
    private val settings: Settings,
    lineupRows: Flow<List<LineupRow>>,
    private val epgUpdated: Flow<Instant?>,
    private val clock: Clock,
    private val store: PlanStore,
    /** An airing's start in the programme data on the device; null when it isn't there (or not known). */
    private val airingStart: suspend (Long) -> Instant? = { null },
) {
    val picks: StateFlow<List<Pick>> = settings.picks
    val mode: StateFlow<PlanMode> = settings.planMode

    /** Ids of the picked programmes. */
    val picked: Flow<Set<Long>> = picks.map { list -> list.map { it.event }.toSet() }

    /** [picked] as it is now: where a screen collects it, its first frame already shows the picks. */
    fun pickedNow(): Set<Long> = picks.value.map { it.event }.toSet()

    /** Picks: the website's "+ Plan" adds at the end; removing takes it out. At most [Selection.MAX]. */
    fun setPicked(event: Long, on: Boolean) {
        val list = picks.value
        val has = list.any { it.event == event }
        when {
            on && !has && list.size < Selection.MAX -> settings.setPicks(list + Pick(event))
            !on && has -> settings.setPicks(list.filterNot { it.event == event })
        }
    }

    /** The website's ★: marking an unpicked programme important picks it. */
    fun setImportant(event: Long, on: Boolean) {
        val list = picks.value
        if (list.any { it.event == event }) {
            settings.setPicks(list.map { if (it.event == event) it.copy(important = on) else it })
        } else if (on && list.size < Selection.MAX) {
            settings.setPicks(list + Pick(event, important = true))
        }
    }

    fun clear() = settings.setPicks(emptyList())

    /** Several picks out at once (the planner's selection, a kept search's picks): one change, one plan. */
    fun removeAll(events: Set<Long>) {
        val list = picks.value
        if (list.none { it.event in events }) return
        settings.setPicks(list.filterNot { it.event in events })
    }

    fun setMode(mode: PlanMode) = settings.setPlanMode(mode)

    private val attempt = MutableStateFlow(0)

    fun retry() {
        attempt.value++
    }

    /** Variants of hidden channels: the website offers no reruns there. */
    private val skip = lineupRows.map { rows ->
        rows.filter { it.hidden }.flatMap { r -> r.entry.variants.map { it.slug } }.sorted()
    }.distinctUntilChanged()

    private fun requestOf(picks: Flow<List<Pick>>): Flow<ApiPlanRequest?> = combine(picks, mode, skip) { p, m, s ->
        if (p.isEmpty()) null else ApiPlanRequest(p.map { ApiPickIn(it.event, it.important) }, m.code, s)
    }.distinctUntilChanged()

    private val request: Flow<ApiPlanRequest?> = requestOf(picks)

    /** What the plan depends on, as one key (null without picks): a change means a new plan. */
    val requestKey: Flow<String?> = request.map { r -> r?.let(::keyOf) }

    private suspend fun ask(r: ApiPlanRequest, epg: Long?, keep: Boolean = true): SavedPlan {
        val plan = SavedPlan(keyOf(r), api.plan(r), clock.instant().epochSecond, epg)
        // Not cut off half-way: the changes found are written before the plan they were found
        // against, so a plan once stored has always had its changes noted.
        if (keep) withContext(NonCancellable + Dispatchers.IO) {
            val old = store.load()
            // New programme data may have moved or dropped a planned airing: noted until dismissed.
            var found = old?.let { PlanChanges.between(it, plan, clock.instant()) }.orEmpty()
            // With picks added or removed as well, a pick may have moved for one of them, which is no
            // news: then only an airing the new data moved or dropped counts. An airing missing from the
            // device's data (not synced yet) counts as dropped: rather a notice too many than one lost.
            // A plan kept on the device without a removed pick (no stamp) counts as other picks too.
            if (old != null && (old.epg == null || !PlanChanges.samePicks(old.key, plan.key))) {
                found = found.filter { c -> airingStart(c.was ?: c.event) != c.from }
            }
            note(found, plan)
            store.save(plan)
        }
        return plan
    }

    private val changeState = MutableStateFlow<List<PlanChange>?>(null)
    private val changeLock = Mutex()

    private suspend fun known(): List<PlanChange> =
        changeState.value ?: withContext(Dispatchers.IO) { store.loadChanges() }.also { changeState.compareAndSet(null, it) }

    private suspend fun note(found: List<PlanChange>, plan: SavedPlan) {
        changeLock.withLock {
            val known = known()
            if (found.isEmpty() && known.isEmpty()) return@withLock
            val merged = PlanChanges.merge(known, found, plan, picks.value.map { it.event }.toSet(), clock.instant())
            if (merged == known) return@withLock
            withContext(Dispatchers.IO) { store.saveChanges(merged) }
            changeState.value = merged
        }
    }

    /** The picks' airings that moved or went since the person last looked, still picked and still ahead. */
    val changes: Flow<List<PlanChange>> = combine(changeState.onStart { known() }.filterNotNull(), picked) { list, p ->
        list.filter { it.event in p && PlanChanges.current(it, clock.instant()) }
    }

    /** The person has seen the changes. */
    suspend fun dismissChanges() = changeLock.withLock {
        withContext(Dispatchers.IO) { store.saveChanges(emptyList()) }
        changeState.value = emptyList()
    }

    /**
     * The plan of the picks now, for the background: the stored one if it was made for these picks
     * and this programme data, else a new one from the server; without a connection, the stored one
     * for these picks, however old.
     */
    suspend fun current(): CurrentPlan {
        val r = request.first() ?: return CurrentPlan.NoPicks
        val epg = epgUpdated.first()?.epochSecond
        val last = withContext(Dispatchers.IO) { store.load() }?.takeIf { it.key == keyOf(r) }
        if (last != null && last.epg == epg) return CurrentPlan.Known(last)
        return try {
            CurrentPlan.Known(ask(r, epg))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            last?.let { CurrentPlan.Known(it) } ?: CurrentPlan.Unknown
        } catch (_: SerializationException) {
            last?.let { CurrentPlan.Known(it) } ?: CurrentPlan.Unknown
        }
    }

    /**
     * A pick about to go where there may be no network (the widget's ✕): the stored plan, if it is the
     * one of the picks now, is kept without it, so the widget still draws the rest offline. It is marked
     * as not the server's plan for those picks (no programme data stamp), so it is asked again online.
     */
    suspend fun keepStoredWithout(event: Long) {
        val r = request.first() ?: return
        val rest = r.copy(picks = r.picks.filterNot { it.event == event })
        if (rest.picks.size == r.picks.size) return
        withContext(NonCancellable + Dispatchers.IO) {
            val last = store.load()?.takeIf { it.key == keyOf(r) } ?: return@withContext
            val result = last.result.copy(
                assignments = last.result.assignments.filterNot { it.event == event },
                conflicts = last.result.conflicts.filterNot { event in it },
            )
            store.save(SavedPlan(keyOf(rest), result, last.at, epg = null))
        }
    }

    /** The stored plan if it was made for the picks as they are now, without asking the server (a widget at a programme boundary). */
    suspend fun stored(): CurrentPlan {
        val r = request.first() ?: return CurrentPlan.NoPicks
        val last = withContext(Dispatchers.IO) { store.load() }?.takeIf { it.key == keyOf(r) }
        return last?.let { CurrentPlan.Known(it) } ?: CurrentPlan.Unknown
    }

    /** The plan of the picks, kept for the background and for offline use. */
    val state: Flow<PlanState> = stateOf(request, keep = true)

    /**
     * The plan of a shared selection (a `?p=` link), with this device's mode and line-up, as the
     * website shows it. Not kept: the stored plan stays the one of the own picks.
     */
    fun sharedState(shared: List<Pick>): Flow<PlanState> = stateOf(requestOf(flowOf(shared)), keep = false)

    /** Takes a shared selection over as the own picks (the website's "Use this selection"). */
    fun adopt(shared: List<Pick>) = settings.setPicks(shared.take(Selection.MAX))

    /** Adds a shared selection to the own picks (the website's "Add to my selection"); how many didn't fit. */
    fun add(shared: List<Pick>): Int {
        val (merged, dropped) = Selection.merge(picks.value, shared)
        settings.setPicks(merged)
        return dropped
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun stateOf(request: Flow<ApiPlanRequest?>, keep: Boolean): Flow<PlanState> =
        combine(request, epgUpdated.distinctUntilChanged(), attempt) { r, e, _ -> r to e }
        .flatMapLatest { (r, epg) ->
            if (r == null) flowOf<PlanState>(PlanState.Empty) else flow<PlanState> {
                val key = keyOf(r)
                val stored = if (keep) withContext(Dispatchers.IO) { store.load() } else null
                val last = stored?.takeIf { it.key == key }
                val kept = stored?.takeIf { last == null && onlyTakenOut(it.key, key) }
                emit(PlanState.Loading(last, kept))
                // Taps in a row (remove, star, …) settle into one request.
                delay(SETTLE_MS)
                emit(
                    try {
                        PlanState.Ready(ask(r, epg?.epochSecond, keep))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        PlanState.Failed(if (e.status == 429) SyncError.RateLimited else SyncError.Server, last, kept)
                    } catch (_: IOException) {
                        PlanState.Failed(SyncError.Offline, last, kept)
                    } catch (_: SerializationException) {
                        PlanState.Failed(SyncError.Server, last, kept)
                    },
                )
            }
        }
        // Off the main thread: the settle delay and the request run on a background clock.
        .flowOn(Dispatchers.Default)

    /** Whether the plan for [before] differs from [after] only by picks taken out (not starred, moved or added). */
    private fun onlyTakenOut(before: String, after: String): Boolean {
        val (picksBefore, restBefore) = before.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val (picksAfter, restAfter) = after.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        if (restBefore != restAfter) return false
        val was = picksBefore.split(".").toSet()
        return picksAfter.split(".").filter { it.isNotEmpty() }.all { it in was }
    }

    private fun keyOf(r: ApiPlanRequest) =
        r.picks.joinToString(".") { it.event.toString(36) + if (it.important) "!" else "" } + "|" + r.mode + "|" + r.skipChannels.joinToString(",")

    private companion object {
        const val SETTLE_MS = 300L
    }
}
