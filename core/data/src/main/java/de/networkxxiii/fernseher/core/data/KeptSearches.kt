package de.networkxxiii.fernseher.core.data

import android.content.SharedPreferences
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiMePlan
import de.networkxxiii.fernseher.core.api.ApiOffer
import de.networkxxiii.fernseher.core.api.ApiSearch
import de.networkxxiii.fernseher.core.api.ApiSearchIn
import de.networkxxiii.fernseher.core.api.ApiSearchMade
import de.networkxxiii.fernseher.core.api.ApiSearches
import de.networkxxiii.fernseher.core.api.Fetched
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/**
 * Kept searches (M9, the website's `/planner/searches`): searches the server checks against new
 * programme data every ten minutes, adding matches to the planner or suggesting them. The device
 * keeps only whether the account has any (so the background check knows to run) and which finds it
 * has already told of; both go on sign-out.
 */
class KeptSearches(
    private val api: FernseherApi,
    private val account: Account,
    private val sync: AccountSync,
    private val prefs: SharedPreferences?,
    every: Duration = POLL,
) {
    private val shelves = Shelves(account, every)
    private val lock = Mutex()

    private val _latest = MutableStateFlow<ApiSearches?>(null)

    /** The last answer seen (this sign-in), for the planner's chips and the notice of new finds. */
    val latest: StateFlow<ApiSearches?> = _latest.asStateFlow()
    private var latestEtag: String? = null
    private var latestGeneration = -1

    private val _has = MutableStateFlow(prefs?.getBoolean(K_HAS, false) ?: false)

    /** The account keeps searches (as last seen): the background check runs for them. */
    val has: StateFlow<Boolean> = _has.asStateFlow()

    /** The searches, their suggestions and additions, as the kept-searches page shows them (again every minute while shown). */
    fun page(): Flow<Shelf<ApiSearches>> =
        shelves.shelf("searches", { token, etag -> api.searches(token, etag) }) { true }
            .onEach { if (it is Shelf.Ready) learn(it.value, null, account.generation) }

    fun reload() = shelves.reload()

    /**
     * Reads the searches now (the planner's chips, the background check): what changed since the
     * last read, or the last answer if nothing did; null when it couldn't be read.
     */
    suspend fun check(): ApiSearches? = lock.withLock {
        val gen = account.generation
        val token = account.token() ?: return@withLock null
        if (latestGeneration != gen) {
            _latest.value = null
            latestEtag = null
        }
        try {
            when (val fetched = api.searches(token, latestEtag)) {
                is Fetched.Fresh -> learn(fetched.body, fetched.etag, gen)
                Fetched.NotModified -> Unit
            }
            _latest.value.takeIf { account.generation == gen }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 401 && account.generation == gen) account.forget()
            null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    /**
     * While the app is on screen, signed in with kept searches (or not yet known to have none): reads
     * them [every] so often, so the planner's notice and chips follow what the server's checks find.
     */
    suspend fun follow(every: Duration = FOLLOW_EVERY): Nothing {
        var round = 0
        while (true) {
            // Without kept searches, less often: one kept on the website meanwhile still shows.
            val due = has.value || latest.value == null || round % WITHOUT_EVERY == 0
            if (account.state.value is AccountState.SignedIn && due) check()
            round++
            delay(every.toMillis())
        }
    }

    private fun learn(found: ApiSearches, etag: String?, gen: Int) {
        if (account.generation != gen) return
        latestGeneration = gen
        if (etag != null) latestEtag = etag
        _latest.value = found
        setHas(found.searches.isNotEmpty())
    }

    private fun setHas(on: Boolean) {
        if (_has.value == on) return
        _has.value = on
        prefs?.edit()?.putBoolean(K_HAS, on)?.apply()
    }

    /** Keeps a search; its first check may already have added picks, which the device takes in. */
    suspend fun keep(query: String, genres: Collection<String>, leaveOut: Collection<String>, mode: String = ApiSearch.ADD): Done<ApiSearchMade> {
        val done = shelves.act { api.keepSearch(it, ApiSearchIn(query, genres.joinToString(","), leaveOut.joinToString(","), mode)) }
        if (done is Done.Ok) {
            setHas(true)
            if (done.value.added > 0) sync.pull()
            check()
        }
        return done
    }

    suspend fun setMode(search: Long, mode: String): Done<ApiSearch> = shelves.act { api.setSearchMode(it, search, mode) }

    /** Stops keeping a search; the picks it made stay in the planner. */
    suspend fun delete(search: Long): Done<Unit> = shelves.act { api.deleteSearch(it, search) }.also { if (it is Done.Ok) check() }

    /** Everything found so far counts as seen, here and on the website (the kept-searches page was opened). */
    suspend fun seen(): Done<Unit> = shelves.act(change = false) { api.searchesSeen(it) }.let { done ->
        if (done is Done.Ok) {
            _latest.value = _latest.value?.let { s ->
                s.copy(new = 0, suggestions = s.suggestions.map { it.copy(new = false) }, added = s.added.map { it.copy(new = false) })
            }
            Done.Ok(Unit)
        } else {
            done as Done.No
        }
    }

    /** Puts a suggestion into the planner; the account's new plan comes in as from a read. A full planner is `planner_full`. */
    suspend fun take(offer: Long): Done<ApiMePlan> {
        val gen = account.generation
        val done = shelves.act { api.takeSuggestion(it, offer) }
        if (done is Done.Ok) sync.took(done.value, gen)
        return done
    }

    /** "Not interested": never offered again. */
    suspend fun dismiss(offer: Long): Done<Unit> = shelves.act { api.dismissSuggestion(it, offer) }

    /**
     * The new finds in [found] not told of before, now noted as told. Finds no longer listed are
     * forgotten, so the list stays as short as the server's.
     */
    fun untold(found: ApiSearches): List<ApiOffer> = synchronized(this) {
        val listed = found.suggestions + found.added
        val before = told ?: prefs?.getStringSet(K_TOLD, null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        val fresh = listed.filter { it.new && it.id !in before }
        val now = before.filter { id -> listed.any { it.id == id } }.toSet() + fresh.map { it.id }
        told = now
        prefs?.edit()?.putStringSet(K_TOLD, now.map { it.toString() }.toSet())?.apply()
        fresh
    }

    /** The finds told of already (as in the preferences, which survive a restart). */
    private var told: Set<Long>? = null

    /** Signed out: nothing of the account stays. */
    fun forget() {
        _latest.value = null
        latestEtag = null
        _has.value = false
        synchronized(this) { told = null }
        shelves.forget()
        prefs?.edit()?.remove(K_HAS)?.remove(K_TOLD)?.apply()
    }

    companion object {
        /** Without kept searches, [follow] reads them every this many rounds. */
        const val WITHOUT_EVERY = 10

        private const val K_HAS = "searches_has"
        private const val K_TOLD = "searches_told"

        /** How often the kept-searches page looks again while shown. */
        val POLL: Duration = Duration.ofMinutes(1)

        /** How often [follow] reads the searches: as the account, once a minute. */
        val FOLLOW_EVERY: Duration = Duration.ofMinutes(1)

        /** A search too short to keep: fewer than three letters (the server's rule, in its own normalising). */
        const val MIN_LETTERS = 3

        /** Whether [query] is long enough to keep: at least [MIN_LETTERS] characters in its words. */
        fun keepable(query: String): Boolean = Filters.words(query).joinToString("").length >= MIN_LETTERS

        /**
         * The kept search that is the same as a search for [query] with [chosen] and [leftOut] genres, as
         * the website tells (its words, normalised, and the genre sets; a chosen genre is never also left out).
         */
        fun same(searches: List<ApiSearch>, query: String, chosen: Set<String>, leftOut: Set<String>): ApiSearch? {
            val words = Filters.words(query)
            val out = leftOut - chosen
            return searches.firstOrNull { s ->
                Filters.words(s.query) == words && codes(s.genres) == chosen && codes(s.leaveOut) - codes(s.genres) == out
            }
        }

        private fun codes(s: String): Set<String> = s.split(',').filter { it.isNotEmpty() }.toSet()
    }
}
