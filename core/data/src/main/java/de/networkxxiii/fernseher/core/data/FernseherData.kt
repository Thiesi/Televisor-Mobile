package de.networkxxiii.fernseher.core.data

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.room.Room
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * The app's data objects, created once per process (no DI framework, by decision). Screens and the
 * background sync reach them through [get]; tests [install] their own (an in-memory cache, a fake API,
 * a fixed clock).
 */
class FernseherData(
    val database: CacheDatabase,
    val api: FernseherApi,
    val clock: Clock = Clock.systemUTC(),
    val settings: Settings = Settings(),
    planStore: PlanStore = PlanStore.Memory(),
    vault: TokenVault = TokenVault.Memory(),
    accountPrefs: SharedPreferences? = null,
    airPrefs: SharedPreferences? = null,
) {
    /** Televisor's switch, as its answers tell it (every answer, from anywhere in the app). */
    val onAir = OnAir(api, airPrefs).also { api.onAir = it::seen }

    /**
     * The token for a programme's details, only for an account with the downloads grant: Televisor's
     * minimal mode shows such accounts the broadcasters' descriptions. Any other request stays anonymous.
     */
    fun eventToken(): String? = if (accountSync.downloads.value) account.token() else null

    /** The NETWORK XXIII account, if signed in (M4): sync of the settings with the website. */
    val account = Account(api, settings, vault, accountPrefs, clock)

    /** Keeps the settings in step with the account while signed in. */
    val accountSync = AccountSync(api, settings, account, accountPrefs)

    val syncer = Syncer(api, database, clock)

    val archive = Archive(api)

    val guide = GuideRepository(database, syncer, archive)

    /** The shown channels in the person's order, with their variants (the default line-up until changed). */
    val lineup: Flow<List<LineupEntry>> = combine(guide.channels, settings.lineupSpec, Lineup::personal)

    /**
     * Where syncs started from the screens run: the whole process, not a screen, so leaving the app
     * mid-sync (the first one takes a minute) does not cut it off. The main thread, as a screen's own
     * scope; the sync moves its work off it.
     */
    private val job = SupervisorJob()
    private val scope by lazy { CoroutineScope(job + Dispatchers.Main.immediate) }
    private val watching = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Starts writing the settings to the account a moment after each change (once per process). */
    fun watchAccount() {
        if (watching.compareAndSet(false, true)) accountSync.watch(scope)
    }

    /** Stops the process-wide work (tests, which make a new instance each time). */
    fun close() = job.cancel()

    /** Syncs in the background unless the last complete sync is younger than [maxAge] (always without). */
    fun syncInBackground(maxAge: Duration? = null) {
        scope.launch { if (maxAge != null) syncer.syncIfDue(maxAge) else syncer.sync() }
    }

    /** Finishes a sign-in the browser came back with, for the whole process (the screen may change meanwhile). */
    fun completeSignIn(code: String?, state: String?, error: String?, device: String, language: String) {
        scope.launch { account.complete(code, state, error, device, language) }
    }

    /**
     * When a screen comes to the front: asks Televisor whether it is on, unless it answered in the
     * last ten minutes (its own Retry-After); the screens follow the answer.
     */
    fun checkOnAir() {
        scope.launch { onAir.check(ON_AIR_FRESH) }
    }

    /** Reads the account's settings and writes the device's changes, if signed in. */
    fun syncAccount() {
        scope.launch { accountSync.pull() }
    }

    /**
     * [syncAccount] to its end, for a background check; on the main thread, where the settings are
     * changed, as the sync needs it.
     */
    suspend fun checkAccount() = withContext(Dispatchers.Main.immediate) { accountSync.pull() }

    /** While a screen is on: reads the account once a minute, so changes made on the website show. */
    suspend fun followAccount(): Nothing = accountSync.follow()

    /** Signs out, for the whole process. */
    fun signOut() {
        scope.launch { account.signOut() }
    }

    /** Every channel as shown or hidden, for the settings. */
    val lineupRows: Flow<List<LineupRow>> = combine(guide.channels, settings.lineupSpec, Lineup::arrange)

    /**
     * Downloads to Televisor and clips, signed in (M8.5), with the account's grant for them: refused
     * for want of it, they go from the screens and the account is read again.
     */
    val library = Library(api, account, accountSync.downloads, {
        accountSync.downloadsRefused()
        // Read again at most once a minute: should the account ever claim the grant while the
        // downloads are still refused, the lists would otherwise open and be refused over and over.
        val at = android.os.SystemClock.elapsedRealtime()
        if (lastGrantRead == 0L || at - lastGrantRead >= GRANT_READ_EVERY_MS) {
            lastGrantRead = at
            syncAccount()
        }
    })

    @Volatile private var lastGrantRead = 0L

    /** The "Planned before" marks of programmes on screen, signed in (M9). */
    val plannedBefore = PlannedBefore(api, account, clock, { scope })

    /** Past plans, signed in (M9). */
    val pastPlans = PastPlans(api, account) { plannedBefore.forget() }

    /** Kept searches, their suggestions and additions, signed in (M9). */
    val keptSearches = KeptSearches(api, account, accountSync, accountPrefs)

    init {
        // Descriptions withheld or shown again: every cached day is read again in full, now.
        onAir.detailChanged = {
            scope.launch {
                database.cache().forgetDayEtags()
                syncer.sync()
            }
        }
        account.agreed = accountSync::remember
        account.forgotten = {
            accountSync.forget()
            keptSearches.forget()
            plannedBefore.forget()
            afterSignOut()
        }
    }

    /** While a screen is on: reads the kept searches once a minute, for the planner's notice and chips. */
    suspend fun followSearches(): Nothing = keptSearches.follow()

    /** The planner's picks and their plan. */
    val planner = Planner(api, settings, lineupRows, guide.status.map { it.epgUpdated }, clock, planStore) { guide.programme(it)?.start }

    /** What the reminders depend on: when it changes, they are set again. */
    val reminderInputs: Flow<List<Any?>> = combine(
        planner.requestKey,
        guide.status.map { it.epgUpdated }.distinctUntilChanged(),
        settings.reminderMinutes,
    ) { key, epg, minutes -> listOf(key, epg, minutes) }.distinctUntilChanged()

    /** What the home-screen widgets show: line-up, hidden genres, picks and their preference, programme data. */
    val widgetInputs: Flow<List<Any?>> = combine(
        settings.lineupSpec,
        settings.hiddenGenres,
        planner.requestKey,
        guide.status.map { it.epgUpdated }.distinctUntilChanged(),
        onAir.state.map { it.refused }.distinctUntilChanged(),
    ) { lineup, hidden, key, epg, refused -> listOf(lineup, hidden, key, epg, refused) }.distinctUntilChanged()

    companion object {
        /** How often a refused download makes the account be read again, at most. */
        private const val GRANT_READ_EVERY_MS = 60_000L

        /** An answer from Televisor this recent says enough about its switch. */
        val ON_AIR_FRESH: Duration = Duration.ofMinutes(10)

        @Volatile private var instance: FernseherData? = null

        /** The app's own part of a sign-out (its queued account work, its notifications), set at start. */
        @Volatile var afterSignOut: () -> Unit = {}

        fun get(context: Context): FernseherData = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        /** Replaces the process's data objects; null makes the next [get] create the real ones. */
        @VisibleForTesting
        fun install(data: FernseherData?) {
            instance = data
        }

        private fun create(context: Context) = FernseherData(
            database = Room.databaseBuilder(context, CacheDatabase::class.java, "cache.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build(),
            api = FernseherApi(
                OkHttpClient.Builder().callTimeout(Duration.ofSeconds(30)).build(),
                userAgent = "Televisor-Android/${versionName(context)}",
            ),
            settings = Settings(context.getSharedPreferences(Settings.FILE, Context.MODE_PRIVATE)),
            planStore = PlanStore.InFile(java.io.File(context.noBackupFilesDir, "plan.json")),
            // Outside backups (only settings.xml is backed up): the token and the account's name.
            vault = TokenVault.Keystore(context.getSharedPreferences("account_token", Context.MODE_PRIVATE)),
            accountPrefs = context.getSharedPreferences(Account.FILE, Context.MODE_PRIVATE),
            airPrefs = context.getSharedPreferences(OnAir.FILE, Context.MODE_PRIVATE),
        )

        private fun versionName(context: Context): String =
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                ?: "unknown"
    }
}

/** The daily background sync. A failure for lack of network is retried later by WorkManager. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val outcome = FernseherData.get(applicationContext).syncer.sync()
        // New programme data may move planned airings: the reminders are set again.
        if (outcome is SyncOutcome.Done) afterSync(applicationContext)
        return when (outcome) {
            is SyncOutcome.Failed -> if (outcome.error == SyncError.Offline) Result.retry() else Result.success()
            else -> Result.success()
        }
    }

    companion object {
        private const val NAME = "daily-sync"

        /** Run after a complete background sync; the app sets it to update the reminders. */
        @Volatile var afterSync: (Context) -> Unit = {}

        /** Schedules the daily sync once; calling it again keeps the existing schedule. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
