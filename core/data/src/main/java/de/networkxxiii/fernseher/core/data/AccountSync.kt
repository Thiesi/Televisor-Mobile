package de.networkxxiii.fernseher.core.data

import kotlinx.coroutines.delay
import java.time.Duration
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.api.ApiMe
import de.networkxxiii.fernseher.core.api.ApiMeGenres
import de.networkxxiii.fernseher.core.api.ApiMeLineup
import de.networkxxiii.fernseher.core.api.ApiMePlan
import de.networkxxiii.fernseher.core.api.Fetched
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.api.StaleException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/**
 * What the device and the account last agreed on, per synced setting, with the server's etag:
 * the line-up spec ("" for the default), the hidden genres ("film,sports"; "" for none) and the
 * plan (picks in the selection code, and the preference; null mode while the account has no plan).
 */
data class SyncBase(
    val lineup: String = "",
    val lineupEtag: String = "",
    val genres: String = "",
    val genresEtag: String = "",
    val picks: String = "",
    val mode: String? = null,
    val planEtag: String = "",
    /**
     * The etag of the whole account (`GET /me`) while the fields above are exactly that answer; ""
     * after any write. The server makes it from the content, so after a change here that the website
     * took back it would be the old one again, although the agreement has moved on.
     */
    val meEtag: String = "",
)

/**
 * Keeps the settings in step with the account while signed in (M4.3). A setting the device has
 * changed since the last agreement ([SyncBase]) is written to the server with `If-Match`; one it
 * hasn't changed takes the server's value. When both changed, the picks are merged (additions,
 * removals and stars from both sides) and the device's line-up, hidden genres and preference win
 * (the newer change, as on the website where the last write wins).
 *
 * Reads happen when the app comes to the front, on refresh, after signing in and, for the "my picks"
 * widget, in the background; writes a moment after a change. Offline nothing is lost: the difference to the base is written next time.
 */
class AccountSync(
    private val api: FernseherApi,
    private val settings: Settings,
    private val account: Account,
    private val prefs: SharedPreferences?,
) {
    private val lock = Mutex()

    private val _dropped = MutableStateFlow(readDropped())

    /**
     * Picks added on this device that no longer fitted into the planner when the account's picks came
     * in (it had filled up meanwhile, perhaps by a kept search): the planner says so until [droppedSeen].
     */
    val dropped: StateFlow<List<Long>> = _dropped.asStateFlow()

    fun droppedSeen() = noteDropped(emptyList())

    private fun readDropped(): List<Long> =
        prefs?.getString(K_DROPPED, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    private fun noteDropped(list: List<Long>) {
        _dropped.value = list
        prefs?.edit()?.apply { if (list.isEmpty()) remove(K_DROPPED) else putString(K_DROPPED, list.joinToString(",")) }?.apply()
    }

    private val _downloads = MutableStateFlow(prefs?.getBoolean(K_DOWNLOADS, false) ?: false)

    /**
     * Whether the account may download to Televisor and cut clips: a grant the station gives by hand
     * (the account's `downloads`). False signed out, and until the account has said so.
     */
    val downloads: StateFlow<Boolean> = _downloads.asStateFlow()

    // Whether [downloads] is the account's answer: an app from before the field had read the account
    // already and would be told "unchanged" (304), so it reads it once in full.
    private fun downloadsKnown() = prefs?.contains(K_DOWNLOADS) ?: memoryKnown

    @Volatile private var memoryKnown = false

    private fun noteDownloads(allowed: Boolean) {
        _downloads.value = allowed
        memoryKnown = true
        prefs?.edit()?.putBoolean(K_DOWNLOADS, allowed)?.apply()
    }

    /**
     * The server refused a download or clip for want of the grant (taken away meanwhile): they go
     * from the screens at once, and the next read of the account takes its full answer.
     */
    fun downloadsRefused() {
        noteDownloads(false)
        base = base.copy(meEtag = "")
    }

    /** For tests: the account's grant as if read. */
    @VisibleForTesting
    fun setDownloads(allowed: Boolean) = noteDownloads(allowed)

    @Volatile private var memory: SyncBase? = null

    /** The last agreement; written outside backups with the account. */
    var base: SyncBase
        get() = memory ?: read().also { memory = it }
        private set(value) {
            memory = value
            prefs?.edit()?.apply {
                putString(K_LINEUP, value.lineup).putString(K_LINEUP_ETAG, value.lineupEtag)
                putString(K_GENRES, value.genres).putString(K_GENRES_ETAG, value.genresEtag)
                putString(K_PICKS, value.picks).putString(K_PLAN_ETAG, value.planEtag)
                putString(K_ME_ETAG, value.meEtag)
                if (value.mode == null) remove(K_MODE) else putString(K_MODE, value.mode)
            }?.apply()
        }

    private fun read(): SyncBase {
        val p = prefs ?: return SyncBase()
        return SyncBase(
            p.getString(K_LINEUP, null).orEmpty(), p.getString(K_LINEUP_ETAG, null).orEmpty(),
            p.getString(K_GENRES, null).orEmpty(), p.getString(K_GENRES_ETAG, null).orEmpty(),
            p.getString(K_PICKS, null).orEmpty(), p.getString(K_MODE, null), p.getString(K_PLAN_ETAG, null).orEmpty(),
            p.getString(K_ME_ETAG, null).orEmpty(),
        )
    }

    /** After signing in: the account's settings are the device's now, and the agreement. */
    fun remember(me: ApiMe) {
        noteDownloads(me.downloads)
        base = SyncBase(
            me.lineup.spec.orEmpty(), me.lineup.etag,
            canonGenres(me.hiddenGenres.genres), me.hiddenGenres.etag,
            canonPicks(me.plan.picks), me.plan.mode, me.plan.etag,
        )
    }

    /** Signed out: nothing to agree on any more. */
    fun forget() {
        memory = null
        _dropped.value = emptyList()
        _downloads.value = false
        memoryKnown = false
        prefs?.edit()?.apply { listOf(K_LINEUP, K_LINEUP_ETAG, K_GENRES, K_GENRES_ETAG, K_PICKS, K_MODE, K_PLAN_ETAG, K_ME_ETAG, K_DROPPED, K_DOWNLOADS).forEach(::remove) }?.apply()
    }

    /**
     * Writes a moment after each change of a synced setting, while signed in, from [scope]: in the
     * app the main thread, where the settings are changed, so a change can't slip in between a
     * check and a write.
     */
    @OptIn(FlowPreview::class)
    fun watch(scope: CoroutineScope) {
        scope.launch {
            combine(account.state, settings.lineupSpec, settings.hiddenGenres, settings.picks, settings.planMode) { state, _, _, _, _ -> state }
                .debounce(WRITE_AFTER_MS)
                .collect { state -> if (state is AccountState.SignedIn && dirty()) push() }
        }
    }

    /** Local values in the account's formats. */
    private fun localLineup() = settings.lineupSpec.value
    private fun localGenres() = Account.genres(settings.hiddenGenres.value).orEmpty()
    private fun localPicks() = Selection.encode(settings.picks.value)
    private fun localMode() = settings.planMode.value.code

    private fun lineupDirty(b: SyncBase) = localLineup() != b.lineup
    private fun genresDirty(b: SyncBase) = localGenres() != b.genres
    private fun planDirty(b: SyncBase) = localPicks() != b.picks || localMode() != (b.mode ?: PlanMode.Balanced.code)

    /** The device has changed a synced setting since the last agreement. */
    fun dirty(): Boolean = base.let { lineupDirty(it) || genresDirty(it) || planDirty(it) }

    /** Reads the account and brings both sides together: takes what changed there, writes what changed here. */
    suspend fun pull(): Unit = lock.withLock {
        val gen = account.generation
        val token = account.token() ?: return@withLock
        guarded {
            // Unchanged there since the agreement (304): only what changed here is left to write.
            val etag = base.meEtag.ifEmpty { null }?.takeIf { downloadsKnown() }
            when (val fetched = still(gen) { api.me(token, etag) }) {
                is Fetched.Fresh -> {
                    noteDownloads(fetched.body.downloads)
                    takeLineup(fetched.body.lineup)
                    takeGenres(fetched.body.hiddenGenres)
                    takePlan(fetched.body.plan)
                    base = base.copy(meEtag = fetched.etag.orEmpty())
                }
                Fetched.NotModified -> Unit
            }
            write(token, gen)
        }
    }

    /**
     * While the app is on screen: reads the account [every] so often (the website checks once a minute
     * while its tab is visible), so changes made on the website show without a pull to refresh. Runs
     * until cancelled; signed out, it only waits.
     */
    suspend fun follow(every: Duration = FOLLOW_EVERY): Nothing {
        while (true) {
            delay(every.toMillis())
            if (account.state.value is AccountState.SignedIn) pull()
        }
    }

    /** Writes what the device changed since the last agreement. */
    suspend fun push(): Unit = lock.withLock {
        val gen = account.generation
        val token = account.token() ?: return@withLock
        guarded { write(token, gen) }
    }

    /**
     * The server changed the plan itself (a suggestion taken) and answered with it: taken in as from
     * a read, with the device's own changes since the last agreement kept and written. [gen] is the
     * sign-in the request was made in; another one's plan is ignored.
     */
    suspend fun took(plan: ApiMePlan, gen: Int): Unit = lock.withLock {
        if (account.generation != gen) return@withLock
        val token = account.token() ?: return@withLock
        guarded {
            takePlan(plan)
            write(token, gen)
        }
    }

    /**
     * Takes one pick out of the account's plan (the "my picks" widget), after the device has already
     * dropped it: no If-Match, so nothing on the website is overwritten. True when done, or nothing is
     * left to do (signed out, or the token refused); false to try again later (offline, a server error).
     */
    suspend fun removePick(event: Long): Boolean = lock.withLock {
        val gen = account.generation
        val token = account.token() ?: return@withLock true
        // Picked again on the device meanwhile: the removal is withdrawn (the sync carries the pick).
        if (settings.picks.value.any { it.event == event }) return@withLock true
        guarded {
            val r = still(gen) { api.removePick(token, event) }
            takePlan(r.plan)
            write(token, gen)
        }
    }

    /** Signed out or in again while a request was out: its answer belongs to another session. */
    private class Superseded : Exception()

    /** [call]'s answer, or its error, only if the session is still the one it was made for. */
    private suspend fun <T> still(gen: Int, call: suspend () -> T): T {
        val result = try {
            call()
        } catch (e: ApiException) {
            if (account.generation != gen) throw Superseded()
            throw e
        }
        if (account.generation != gen) throw Superseded()
        return result
    }

    /**
     * Network and server trouble leave the difference for next time; a refused token signs out.
     * False when it is worth trying again (offline, a server error or a malformed answer).
     */
    private suspend fun guarded(block: suspend () -> Unit): Boolean {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 401) account.forget()
            // Refused for good (a 4xx other than "too many requests"): trying again won't help.
            return e.status in 400..499 && e.status != 429
        } catch (_: IOException) {
            // Offline: next time.
            return false
        } catch (_: SerializationException) {
            // A malformed answer: next time.
            return false
        } catch (_: Superseded) {
            // Dropped: nothing of it touches the new session.
        }
        return true
    }

    private suspend fun write(token: String, gen: Int) {
        // Each setting on its own: a write that comes back "stale" takes the server's value in and tries once more.
        for (i in 1..MAX_TRIES) if (!lineupDirty(base) || writeLineup(token, gen)) break
        for (i in 1..MAX_TRIES) if (!genresDirty(base) || writeGenres(token, gen)) break
        for (i in 1..MAX_TRIES) if (!planDirty(base) || writePlan(token, gen)) break
    }

    /** True when done (written, or given up); false to try again after a stale write. */
    private suspend fun writeLineup(token: String, gen: Int): Boolean {
        val sent = localLineup()
        return attempt({ takeLineup(ApiJson.decodeFromString(ApiMeLineup.serializer(), it)) }, { settings.setLineup(base.lineup) }) {
            val r = still(gen) { api.putLineup(token, base.lineupEtag, sent) }
            if (localLineup() == sent) settings.setLineup(r.spec.orEmpty())
            base = base.copy(lineup = r.spec.orEmpty(), lineupEtag = r.etag, meEtag = "")
        }
    }

    private suspend fun writeGenres(token: String, gen: Int): Boolean {
        val sent = localGenres()
        return attempt({ takeGenres(ApiJson.decodeFromString(ApiMeGenres.serializer(), it)) }, { settings.setHiddenGenres(codes(base.genres)) }) {
            val r = still(gen) { api.putHiddenGenres(token, base.genresEtag, sent) }
            if (localGenres() == sent) settings.setHiddenGenres(codes(r.genres))
            base = base.copy(genres = canonGenres(r.genres), genresEtag = r.etag, meEtag = "")
        }
    }

    private suspend fun writePlan(token: String, gen: Int): Boolean {
        val picks = localPicks()
        val mode = localMode()
        val reset = {
            settings.setPicks(Selection.decode(base.picks))
            settings.setPlanMode(PlanMode.of(base.mode))
        }
        return attempt({ takePlan(ApiJson.decodeFromString(ApiMePlan.serializer(), it)) }, reset) {
            val r = still(gen) { api.putPlan(token, base.planEtag, picks, mode) }
            if (localPicks() == picks) settings.setPicks(Selection.decode(r.picks))
            base = base.copy(picks = canonPicks(r.picks), mode = r.mode ?: mode, planEtag = r.etag, meEtag = "")
        }
    }

    /**
     * One write. Stale: the server's current value comes in ([onStale]) and the write is tried again.
     * Refused as invalid: the device's value can't be stored, so the device takes the last agreed one ([reset]).
     */
    private suspend fun attempt(onStale: (String) -> Unit, reset: () -> Unit, put: suspend () -> Unit): Boolean = try {
        put()
        true
    } catch (e: StaleException) {
        onStale(e.current)
        false
    } catch (e: ApiException) {
        if (e.status == 400) {
            reset()
            true
        } else {
            throw e
        }
    }

    /** The account's line-up: taken if the device hasn't changed its own; else the device's stays, to be written. */
    private fun takeLineup(remote: ApiMeLineup) {
        val b = base
        if (!lineupDirty(b)) settings.setLineup(remote.spec.orEmpty())
        base = b.copy(lineup = remote.spec.orEmpty(), lineupEtag = remote.etag, meEtag = "")
    }

    private fun takeGenres(remote: ApiMeGenres) {
        val b = base
        if (!genresDirty(b)) settings.setHiddenGenres(codes(remote.genres))
        base = b.copy(genres = canonGenres(remote.genres), genresEtag = remote.etag, meEtag = "")
    }

    /** The account's plan: picks merged with the device's changes since the last agreement; its preference unless the device changed its own. */
    private fun takePlan(remote: ApiMePlan) {
        val b = base
        val local = settings.picks.value
        val (merged, dropped) = if (localPicks() == b.picks) Selection.decode(remote.picks) to emptyList()
        else mergeCounting(Selection.decode(b.picks), local, Selection.decode(remote.picks))
        val modeChanged = localMode() != (b.mode ?: PlanMode.Balanced.code)
        settings.setPicks(merged)
        if (dropped.isNotEmpty()) noteDropped((_dropped.value + dropped).distinct())
        if (!modeChanged) remote.mode?.let { settings.setPlanMode(PlanMode.of(it)) }
        base = b.copy(picks = canonPicks(remote.picks), mode = remote.mode, planEtag = remote.etag, meEtag = "")
    }

    private fun codes(genres: String?): Set<String> = genres.orEmpty().split(',').filter { it.isNotEmpty() }.toSet()

    /** The account's values in the device's own spelling, so that only real differences count. */
    private fun canonGenres(genres: String?) = Account.genres(codes(genres)).orEmpty()
    private fun canonPicks(picks: String?) = Selection.encode(Selection.decode(picks))

    companion object {
        private const val K_LINEUP = "sync_lineup"
        private const val K_LINEUP_ETAG = "sync_lineup_etag"
        private const val K_GENRES = "sync_genres"
        private const val K_GENRES_ETAG = "sync_genres_etag"
        private const val K_PICKS = "sync_picks"
        private const val K_MODE = "sync_mode"
        private const val K_PLAN_ETAG = "sync_plan_etag"
        private const val K_ME_ETAG = "sync_me_etag"
        private const val K_DROPPED = "sync_dropped"
        private const val K_DOWNLOADS = "account_downloads"
        private const val MAX_TRIES = 3

        /** How long after the last change the settings are written. */
        const val WRITE_AFTER_MS = 1_500L

        /** How often [follow] reads the account: as the website, once a minute. */
        val FOLLOW_EVERY: Duration = Duration.ofMinutes(1)

        /**
         * The picks after changes on both sides since [base]: the account's, without what the
         * device removed, with the device's stars and stars removed, then what the device added (in its order).
         */
        fun merge(base: List<Pick>, local: List<Pick>, remote: List<Pick>): List<Pick> = mergeCounting(base, local, remote).first

        /** [merge], and the ids of the device's additions that didn't fit (the account's picks come first). */
        fun mergeCounting(base: List<Pick>, local: List<Pick>, remote: List<Pick>): Pair<List<Pick>, List<Long>> {
            val baseById = base.associateBy { it.event }
            val localById = local.associateBy { it.event }
            val removed = base.map { it.event }.filter { it !in localById }.toSet()
            val starred = local.filter { p -> baseById[p.event]?.let { it.important != p.important } == true }.associate { it.event to it.important }
            val kept = remote.filter { it.event !in removed }.map { p -> starred[p.event]?.let { p.copy(important = it) } ?: p }
            val have = kept.map { it.event }.toSet()
            val added = local.filter { it.event !in baseById && it.event !in have }
            val all = kept + added
            return all.take(Selection.MAX) to all.drop(Selection.MAX).map { it.event }
        }
    }
}
