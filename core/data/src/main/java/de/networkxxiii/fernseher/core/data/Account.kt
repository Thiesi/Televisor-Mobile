package de.networkxxiii.fernseher.core.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import de.networkxxiii.fernseher.core.api.ApiDeviceSettings
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiMe
import de.networkxxiii.fernseher.core.api.ApiPairStart
import de.networkxxiii.fernseher.core.api.ApiPairStartIn
import de.networkxxiii.fernseher.core.api.ApiTokenResult
import de.networkxxiii.fernseher.core.api.PairPoll
import de.networkxxiii.fernseher.core.api.ApiTokenRequest
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.io.IOException
import android.security.keystore.KeyPermanentlyInvalidatedException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.time.Clock
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException

/** Signed in to Televisor with a NETWORK XXIII account, or not (the app works the same without). */
sealed interface AccountState {
    data object SignedOut : AccountState
    data class SignedIn(val name: String, val email: String) : AccountState {
        /** How the account is shown: its name, else its address. */
        val label: String get() = name.ifBlank { email }
    }
}

/** How a sign-in ended, when it didn't work. [message] is the server's own text where it has one. */
sealed interface SignInProblem {
    /** Cancelled in the browser. */
    data object Cancelled : SignInProblem

    /** Started too long ago, in another app run, or not by this app: start again. */
    data object Expired : SignInProblem
    data class NoAccess(val message: String?) : SignInProblem
    data class Disabled(val message: String?) : SignInProblem
    data object Offline : SignInProblem

    /** The login service or the server failed, or answered too often (rate limit). */
    data object Server : SignInProblem

    /** No browser on the device to sign in with. */
    data object NoBrowser : SignInProblem
}

/** Where the app's own token is kept: encrypted on the device (Keystore), never backed up. */
interface TokenVault {
    fun load(): String?
    fun save(token: String)
    fun clear()

    class Memory : TokenVault {
        @Volatile private var token: String? = null
        override fun load() = token
        override fun save(token: String) {
            this.token = token
        }
        override fun clear() {
            token = null
        }
    }

    /** AES-GCM with a key that never leaves the Android Keystore; the ciphertext in [prefs]. */
    class Keystore(private val prefs: SharedPreferences) : TokenVault {
        /** Decrypted once per process: the Keystore is slow and is asked from the main thread. */
        @Volatile private var cached: String? = null

        override fun load(): String? {
            cached?.let { return it }
            val stored = prefs.getString(KEY, null) ?: return null
            return try {
                val bytes = Base64.getDecoder().decode(stored)
                val cipher = Cipher.getInstance(AES_GCM)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
                String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8).also { cached = it }
            } catch (_: AEADBadTagException) {
                lost()
            } catch (_: UnrecoverableKeyException) {
                lost()
            } catch (_: KeyPermanentlyInvalidatedException) {
                lost()
            } catch (_: IllegalArgumentException) {
                lost()
            } catch (_: GeneralSecurityException) {
                // The Keystore failed this time: signed out for now, the token stays for the next try.
                null
            } catch (_: ProviderException) {
                null
            }
        }

        /** The token can't be read any more (key gone after a restore or a Keystore reset): signed out. */
        private fun lost(): String? {
            clear()
            return null
        }

        /** Throws [GeneralSecurityException] or [ProviderException] when the Keystore fails. */
        override fun save(token: String) {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            prefs.change { putString(KEY, Base64.getEncoder().encodeToString(sealed)) }
            cached = token
        }

        override fun clear() {
            cached = null
            prefs.change { remove(KEY) }
        }

        private fun key(): SecretKey {
            val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
        }

        private companion object {
            const val PROVIDER = "AndroidKeyStore"
            const val ALIAS = "televisor_app_token"
            const val AES_GCM = "AES/GCM/NoPadding"
            const val IV_BYTES = 12
            const val KEY = "token"
        }
    }
}

/** PKCE (RFC 7636, S256) and the random state and nonce of a sign-in. */
object Pkce {
    private val random = SecureRandom()

    /** 32 random bytes, base64url without padding: 43 characters from the URL-safe set. */
    fun secret(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun challenge(verifier: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
    }
}

/**
 * The account: signing in (the station's login in a Custom Tab, code + PKCE; Televisor's server
 * exchanges the code and issues the app's own token), who is signed in, and signing out. [prefs]
 * holds the started sign-in and the account's name; it is a file outside backups, like the token.
 */
class Account(
    private val api: FernseherApi,
    private val settings: Settings,
    private val vault: TokenVault,
    private val prefs: SharedPreferences?,
    private val clock: Clock,
) {
    private val current = MutableStateFlow(read())
    val state: StateFlow<AccountState> = current.asStateFlow()

    private val finishing = MutableStateFlow(false)

    /** A sign-in came back from the browser and is being finished. */
    val working: StateFlow<Boolean> = finishing.asStateFlow()

    private val lastProblem = MutableStateFlow<SignInProblem?>(null)

    /** Why the last sign-in didn't work, until it is dismissed or a new one starts. */
    val problem: StateFlow<SignInProblem?> = lastProblem.asStateFlow()

    fun dismiss() {
        lastProblem.value = null
    }

    /** No browser could open the sign-in. */
    fun noBrowser() {
        pending = null
        lastProblem.value = SignInProblem.NoBrowser
    }

    /** Told the account's settings right after signing in (the sync's first agreement), and when signed out. */
    internal var agreed: (ApiMe) -> Unit = {}
    internal var forgotten: () -> Unit = {}

    /** Counts sign-ins and sign-outs: an answer the sync asked for under another count is stale. */
    @Volatile var generation = 0
        private set

    /** The app's token while signed in. */
    fun token(): String? = vault.load()

    private fun read(): AccountState {
        if (vault.load() == null) return AccountState.SignedOut
        return AccountState.SignedIn(prefs?.getString(NAME, null).orEmpty(), prefs?.getString(EMAIL, null).orEmpty())
    }

    /** Starts a sign-in: remembers its verifier, state and nonce, and gives the page to open in the browser. */
    fun start(): String {
        lastProblem.value = null
        val verifier = Pkce.secret()
        val state = Pkce.secret()
        val nonce = Pkce.secret()
        pending = Pending(verifier, state, nonce, clock.millis())
        return api.loginUrl(Pkce.challenge(verifier), state, nonce).toString()
    }

    /**
     * Finishes the sign-in the browser came back with. On success the device's own settings have
     * gone to the server, which applied the website's first sign-in rules; the account's settings
     * that come back replace the device's. Null when it worked.
     */
    suspend fun complete(code: String?, state: String?, error: String?, device: String, language: String): SignInProblem? {
        val started = pending
        if (started == null || started.state != state) {
            // Not the sign-in this app started (another app's intent, or one already finished): it
            // doesn't disturb one that is under way, and is only mentioned when nothing else is going on.
            if (started == null && !finishing.value && current.value == AccountState.SignedOut) lastProblem.value = SignInProblem.Expired
            return SignInProblem.Expired
        }
        finishing.value = true
        try {
            return finish(code, state, error, device, language).also { lastProblem.value = it }
        } finally {
            finishing.value = false
        }
    }

    private suspend fun finish(code: String?, state: String?, error: String?, device: String, language: String): SignInProblem? {
        val started = pending?.takeIf { it.state == state } ?: return SignInProblem.Expired
        pending = null
        if (clock.millis() - started.at >= PENDING_MS) return SignInProblem.Expired
        if (error != null || code.isNullOrEmpty()) return if (error == "access_denied") SignInProblem.Cancelled else SignInProblem.Server
        return try {
            signedIn(api.token(ApiTokenRequest(code, started.verifier, started.nonce, device.take(60), deviceSettings()), language))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            when (e.code) {
                "no_access" -> SignInProblem.NoAccess(e.text)
                "disabled" -> SignInProblem.Disabled(e.text)
                "invalid_grant", "invalid_request" -> SignInProblem.Expired
                else -> SignInProblem.Server
            }
        } catch (_: IOException) {
            SignInProblem.Offline
        } catch (_: SerializationException) {
            SignInProblem.Server
        }
    }

    /** Keeps the token the server issued and takes over the account's settings; null when that worked. */
    private suspend fun signedIn(result: ApiTokenResult): SignInProblem? {
        try {
            vault.save(result.token)
        } catch (e: GeneralSecurityException) {
            return dropped(result.token)
        } catch (e: ProviderException) {
            return dropped(result.token)
        }
        generation++
        val user = result.me.user.takeIf { it.name.isNotEmpty() || it.email.isNotEmpty() } ?: result.user
        prefs?.change { putString(NAME, user.name).putString(EMAIL, user.email) }
        // All on the main thread, without a pause: no sync runs between the token and the agreement.
        agreed(result.me)
        apply(result.me)
        current.value = AccountState.SignedIn(user.name, user.email)
        return null
    }

    /**
     * Starts pairing this TV (M6.3): the code to confirm on the website, with this device's settings
     * for the first sign-in rules. Throws [IOException] (offline) and [ApiException] (rate limited).
     */
    suspend fun pairStart(device: String, language: String): ApiPairStart =
        api.pairStart(ApiPairStartIn(device.take(60), deviceSettings()), language)

    /**
     * Asks once whether the pairing was confirmed. When it was, the TV is signed in exactly as after a
     * sign-in on the phone (token kept, the account's settings taken over).
     */
    suspend fun pairPoll(pairing: ApiPairStart, language: String): PairOutcome = try {
        when (val poll = api.pairPoll(pairing.poll, language)) {
            PairPoll.Pending -> PairOutcome.Pending
            is PairPoll.Done -> signedIn(poll.result)?.let { PairOutcome.Failed(it) } ?: PairOutcome.SignedIn
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        when (e.code) {
            "slow_down" -> PairOutcome.Pending
            "declined" -> PairOutcome.Declined
            "expired" -> PairOutcome.Expired
            "disabled" -> PairOutcome.Failed(SignInProblem.Disabled(e.text))
            "no_access" -> PairOutcome.Failed(SignInProblem.NoAccess(e.text))
            else -> PairOutcome.Failed(SignInProblem.Server)
        }
    } catch (_: IOException) {
        // A dropped connection between two polls: the next one tries again.
        PairOutcome.Offline
    } catch (_: SerializationException) {
        PairOutcome.Failed(SignInProblem.Server)
    }

    /**
     * Signs out: the token is revoked on the server where that is possible (a failure leaves it to
     * expire or to be signed out on the account page) and forgotten here. The settings stay on the device.
     */
    suspend fun signOut() {
        val token = vault.load()
        forget()
        if (token != null) {
            try {
                api.revoke(token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Offline, or already revoked: nothing more to do here.
            }
        }
    }

    /** The token couldn't be kept on the device: given back to the server, and the sign-in failed. */
    private suspend fun dropped(token: String): SignInProblem {
        try {
            api.revoke(token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // It expires unused, or is signed out on the account page.
        }
        return SignInProblem.Server
    }

    /** The server no longer knows the token (revoked on the account page, expired): signed out here too. */
    fun forget() {
        generation++
        forgotten()
        vault.clear()
        prefs?.change { remove(NAME).remove(EMAIL) }
        current.value = AccountState.SignedOut
    }

    /** The device's settings in the website's formats; null for what is the default here. */
    private fun deviceSettings() = ApiDeviceSettings(
        lineup = settings.lineupSpec.value.ifEmpty { null },
        hiddenGenres = genres(settings.hiddenGenres.value),
        picks = Selection.encode(settings.picks.value).ifEmpty { null },
        mode = settings.planMode.value.code,
    )

    /** The account's settings on this device (null is the default). */
    fun apply(me: ApiMe) {
        settings.setLineup(me.lineup.spec.orEmpty())
        settings.setHiddenGenres(me.hiddenGenres.genres.orEmpty().split(',').filter { it.isNotEmpty() }.toSet())
        settings.setPicks(Selection.decode(me.plan.picks))
        me.plan.mode?.let { settings.setPlanMode(PlanMode.of(it)) }
    }

    private var pending: Pending?
        get() {
            val p = prefs ?: return memory
            val v = p.getString(P_VERIFIER, null) ?: return null
            return Pending(v, p.getString(P_STATE, null).orEmpty(), p.getString(P_NONCE, null).orEmpty(), p.getLong(P_AT, 0))
        }
        set(value) {
            memory = value
            prefs?.change {
                if (value == null) {
                    remove(P_VERIFIER).remove(P_STATE).remove(P_NONCE).remove(P_AT)
                } else {
                    putString(P_VERIFIER, value.verifier).putString(P_STATE, value.state).putString(P_NONCE, value.nonce).putLong(P_AT, value.at)
                }
            }
        }
    private var memory: Pending? = null

    private data class Pending(val verifier: String, val state: String, val nonce: String, val at: Long)

    companion object {
        /** The file for the account's name and the started sign-in (outside backups). */
        const val FILE = "account"
        private const val NAME = "name"
        private const val EMAIL = "email"
        private const val P_VERIFIER = "pending_verifier"
        private const val P_STATE = "pending_state"
        private const val P_NONCE = "pending_nonce"
        private const val P_AT = "pending_at"

        /** A sign-in left longer than this in the browser starts again. */
        const val PENDING_MS = 15 * 60 * 1000L

        /** The website's genre filters in their order (`epg.genre.FILTERS`), as the API expects them. */
        private val FILTER_ORDER = listOf("film", "sports", "news", "docu", "children", "culture", "music")

        fun genres(codes: Set<String>): String? =
            (FILTER_ORDER.filter { it in codes } + codes.filter { it !in FILTER_ORDER }.sorted()).joinToString(",").ifEmpty { null }
    }
}

/** What one pairing poll found. */
sealed interface PairOutcome {
    /** Not confirmed yet (or polled too soon): ask again after the interval. */
    data object Pending : PairOutcome
    data object SignedIn : PairOutcome
    /** The person said no on the website. */
    data object Declined : PairOutcome
    /** The code ran out (10 minutes) or was used: a new one is needed. */
    data object Expired : PairOutcome
    /** No connection just now; the next poll tries again. */
    data object Offline : PairOutcome
    data class Failed(val problem: SignInProblem) : PairOutcome
}

/** Changes [this] in one write (core-ktx's `edit {}`, which this module doesn't depend on). */
internal inline fun SharedPreferences.change(block: SharedPreferences.Editor.() -> Unit) = edit().apply(block).apply()
