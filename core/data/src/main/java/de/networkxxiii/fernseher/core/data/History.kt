package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiPastDay
import de.networkxxiii.fernseher.core.api.ApiPastSettings
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.api.Fetched
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

/**
 * Past plans (M9), the website's plan archive (`/planner/past`): what the plan scheduled on TV, one
 * broadcast day at a time, with entries to remove and the switch (off deletes everything recorded).
 * Signed out there is nothing; the server keeps the record, the device only shows it.
 */
class PastPlans(
    private val api: FernseherApi,
    account: Account,
    /** Told when past plans changed, so the "planned before" marks are asked again. */
    private val changed: () -> Unit = {},
) {
    private val shelves = Shelves(account, Duration.ofDays(1))

    /** One broadcast day; [day] null for the latest day with entries. */
    fun day(day: LocalDate?): Flow<Shelf<ApiPastDay>> =
        shelves.shelf("past|$day", { token, etag -> api.pastPlans(token, day, etag) }) { false }

    fun reload() = shelves.reload()

    /** Removes one entry; the planner stays as it is. */
    suspend fun remove(entry: Long): Done<Unit> = shelves.act { api.deletePastEntry(it, entry) }.also { changed() }

    /** Switches past plans on or off; off deletes every entry (ask the person first). */
    suspend fun setEnabled(on: Boolean): Done<ApiPastSettings> = shelves.act { api.setPastPlans(it, on) }.also {
        // Every day's list differs now: none of the ones seen may come back from their etag.
        shelves.forget()
        changed()
    }
}

/**
 * The "Planned before: {day}" mark (the website's nudge): for programmes on screen, when the account
 * last planned the same programme (or a rerun of it) on TV, from past plans. Screens [want] the ids
 * they show; the requests gather for a moment and go out together, at most
 * [FernseherApi.PLANNED_BEFORE_MAX] ids each. Answers are kept for [KEEP]; signed out nothing is asked.
 */
class PlannedBefore(
    private val api: FernseherApi,
    private val account: Account,
    private val clock: Clock,
    private val scope: () -> CoroutineScope,
    private val gather: Duration = Duration.ofMillis(500),
) {
    private val _marks = MutableStateFlow<Map<Long, Instant>>(emptyMap())

    /** Programme id → start of the latest planned airing of the same programme that has ended. */
    val marks: StateFlow<Map<Long, Instant>> = _marks.asStateFlow()

    private val lock = Any()
    private var generation = -1

    // Counts forget(): an answer to a batch asked before it is out of date.
    private var epoch = 0

    // Ids asked, with when; ids still to ask.
    private val asked = HashMap<Long, Instant>()
    private val pending = LinkedHashSet<Long>()
    private var job: Job? = null

    /** The marks of [ids] are wanted (they are on screen): asked unless known and recent. */
    fun want(ids: Collection<Long>) {
        if (account.state.value !is AccountState.SignedIn || ids.isEmpty()) return
        val now = clock.instant()
        synchronized(lock) {
            sameSignIn()
            val due = ids.filter { id -> asked[id]?.let { Duration.between(it, now) >= KEEP } ?: true }
            if (due.isEmpty()) return
            due.forEach { asked[it] = now }
            pending += due
            if (job?.isActive != true) job = scope().launch { drain() }
        }
    }

    /** Past plans changed (an entry removed, the switch): every mark is asked again when next shown. */
    fun forget() = synchronized(lock) {
        epoch++
        asked.clear()
        _marks.value = emptyMap()
    }

    /** Another sign-in (or none): its marks were the previous account's. */
    private fun sameSignIn() {
        if (account.generation != generation) {
            generation = account.generation
            asked.clear()
            pending.clear()
            _marks.value = emptyMap()
        }
    }

    private suspend fun drain() {
        while (true) {
            delay(gather.toMillis())
            val (batch, gen, asOf) = synchronized(lock) {
                val b = pending.take(FernseherApi.PLANNED_BEFORE_MAX)
                if (b.isEmpty()) {
                    job = null
                    return
                }
                pending.removeAll(b.toSet())
                Triple(b, generation, epoch)
            }
            val token = account.token()
            val found = if (token == null) null else try {
                (api.plannedBefore(token, batch) as? Fetched.Fresh)?.body?.events
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                null
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null
            }
            synchronized(lock) {
                if (account.generation != gen || generation != gen) return@synchronized
                if (epoch != asOf) {
                    batch.forEach { asked.remove(it) }
                    return@synchronized
                }
                if (found == null) {
                    // Not answered: asked again when next shown.
                    batch.forEach { asked.remove(it) }
                } else {
                    val answered = found.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
                    _marks.value = _marks.value - batch.toSet() + answered
                }
            }
        }
    }

    companion object {
        /** How long an answer is kept before the mark is asked again. */
        val KEEP: Duration = Duration.ofMinutes(30)
    }
}
