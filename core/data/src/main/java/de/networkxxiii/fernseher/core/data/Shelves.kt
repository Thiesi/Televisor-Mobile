package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.Fetched
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

/** A list from the person's account as a screen shows it. */
sealed interface Shelf<out T> {
    data object SignedOut : Shelf<Nothing>
    data object Loading : Shelf<Nothing>
    data class Ready<T>(val value: T) : Shelf<T>

    /** Not loaded: [offline] without a connection, else the server's [message]; [last] what was shown before. */
    data class Failed<T>(val offline: Boolean, val message: String?, val last: T?) : Shelf<T>
}

/** What an action came to: done with its answer, or not, with the server's sentence (in the asked language) and code. */
sealed interface Done<out T> {
    data class Ok<T>(val value: T) : Done<T>
    data class No(val offline: Boolean, val message: String?, val code: String?) : Done<Nothing>
}

/**
 * The lists of one part of the account (the library, past plans, kept searches) and the actions on
 * them, signed in: a list loads again after each action, a few seconds after while it is [busy],
 * half a minute after a failure, and on [reload]. Signed out there is nothing.
 */
internal class Shelves(private val account: Account, private val every: Duration) {
    // Bumped by each action (and by [reload]): the lists on screen load again at once.
    private val changes = MutableStateFlow(0)

    // The last list seen per request, with its ETag: a page opened again shows it at once and asks
    // only whether it changed. Dropped on sign-out.
    private class Seen(val value: Any, val etag: String?)
    private val seen = ConcurrentHashMap<String, Seen>()

    fun reload() {
        changes.value++
    }

    /** Forgets the lists seen: the next one shown is loaded afresh (its etag would claim it unchanged). */
    fun forget() = seen.clear()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T : Any> shelf(key: String, load: suspend (token: String, etag: String?) -> Fetched<T>, busy: (T) -> Boolean): Flow<Shelf<T>> =
        account.state.map { it is AccountState.SignedIn }.distinctUntilChanged().flatMapLatest { signedIn ->
            if (!signedIn) {
                seen.clear()
                flowOf<Shelf<T>>(Shelf.SignedOut)
            } else flow<Shelf<T>> {
                // Per sign-in: another account's lists are never shown, even for a moment.
                val cacheKey = "${account.generation}|$key"
                @Suppress("UNCHECKED_CAST")
                var last: T? = seen[cacheKey]?.value as T?
                var etag: String? = seen[cacheKey]?.etag
                emit(last?.let { Shelf.Ready(it) } ?: Shelf.Loading)
                while (true) {
                    val bumped = changes.value
                    val generation = account.generation
                    val token = account.token() ?: return@flow emit(Shelf.SignedOut)
                    var failed = false
                    try {
                        when (val fetched = load(token, etag)) {
                            is Fetched.Fresh -> {
                                last = fetched.body
                                etag = fetched.etag
                                seen[cacheKey] = Seen(fetched.body, fetched.etag)
                                emit(Shelf.Ready(fetched.body))
                            }
                            Fetched.NotModified -> emit(last?.let { Shelf.Ready(it) } ?: Shelf.Loading)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        failed = true
                        refused(e, generation)
                        emit(Shelf.Failed(offline = false, message = e.sentence(), last = last))
                    } catch (_: IOException) {
                        failed = true
                        emit(Shelf.Failed(offline = true, message = null, last = last))
                    } catch (_: SerializationException) {
                        failed = true
                        emit(Shelf.Failed(offline = false, message = null, last = last))
                    }
                    // While something is under way, again in a few seconds; after a failure, in half a
                    // minute; otherwise after the next action.
                    val wait = when {
                        failed -> RETRY.toMillis()
                        last?.let(busy) == true -> every.toMillis()
                        else -> Long.MAX_VALUE
                    }
                    withTimeoutOrNull(wait) { changes.first { it != bumped } }
                }
            }
        }

    /** One action; with [change], the lists look again afterwards (also after a refusal, which may still have changed something). */
    suspend fun <T> act(change: Boolean = true, call: suspend (token: String) -> T): Done<T> {
        val generation = account.generation
        val token = account.token() ?: return Done.No(offline = false, message = null, code = SIGNED_OUT)
        return try {
            Done.Ok(call(token)).also { if (change) changes.value++ }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            refused(e, generation)
            if (change) changes.value++
            Done.No(offline = false, message = e.sentence(), code = e.code)
        } catch (_: IOException) {
            Done.No(offline = true, message = null, code = null)
        } catch (_: SerializationException) {
            Done.No(offline = false, message = null, code = null)
        }
    }

    /** A refused token signs out, unless the person signed in again while the request was out. */
    private fun refused(e: ApiException, generation: Int) {
        if (e.status == 401 && account.generation == generation) account.forget()
    }

    /** The server's own sentence (from its JSON error); a proxy's page says nothing usable. */
    private fun ApiException.sentence(): String? = text.takeIf { code != null }

    companion object {
        /** How soon a list that couldn't be loaded tries again. */
        val RETRY: Duration = Duration.ofSeconds(30)

        /** [Done.No.code] of an action tried while signed out. */
        const val SIGNED_OUT = "signed_out"
    }
}
