package de.networkxxiii.fernseher

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.data.CacheDao
import de.networkxxiii.fernseher.core.data.CacheDatabase
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.SyncRow
import de.networkxxiii.fernseher.core.data.TokenVault
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.rules.ExternalResource

/**
 * The app's data objects for JVM tests: an in-memory cache that answers on the calling thread (so
 * Compose tests see its data without waiting), a clock fixed at [NOW], and an API address that refuses
 * connections (or a fake server's), so no test ever reaches the real server. Order it before the Compose rule.
 */
class TestDataRule(
    private val seed: suspend CacheDao.() -> Unit = FRESH,
    /** Signed in with this app token, if given. */
    private val token: String? = null,
    /** Signed in: whether the account has the grant for downloads and clips. */
    private val downloads: Boolean = true,
    /** The API's address; by default one that refuses connections. */
    private val apiUrl: () -> HttpUrl = { "http://127.0.0.1:9/api/v1/".toHttpUrl() },
) : ExternalResource() {
    lateinit var db: CacheDatabase
        private set

    override fun before() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CacheDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        runBlocking { db.cache().seed() }
        val data = FernseherData(
            db,
            FernseherApi(OkHttpClient(), apiUrl()),
            Clock.fixed(NOW, ZoneOffset.UTC),
            vault = TokenVault.Memory().apply { token?.let(::save) },
        )
        if (token != null) data.accountSync.setDownloads(downloads)
        FernseherData.install(data)
    }

    override fun after() {
        FernseherData.get(ApplicationProvider.getApplicationContext()).close()
        FernseherData.install(null)
        db.close()
    }

    companion object {
        val NOW: Instant = Instant.parse("2026-12-09T12:00:00Z")

        /** Synced five minutes ago, data from an hour ago: no notice, and no sync on start. */
        val FRESH: suspend CacheDao.() -> Unit = {
            putSync(
                SyncRow(
                    epgUpdated = NOW.minusSeconds(3600).epochSecond,
                    lastSync = NOW.minusSeconds(300).epochSecond,
                    days = (8..31).joinToString(",") { "2026-12-%02d".format(it) },
                ),
            )
        }

        /** Synced recently, but the server's data is two days old: the notice shows, no sync on start. */
        val STALE: suspend CacheDao.() -> Unit = {
            putSync(
                SyncRow(
                    epgUpdated = Instant.parse("2026-12-07T13:05:00Z").epochSecond,
                    lastSync = NOW.minusSeconds(300).epochSecond,
                    days = "2026-12-08,2026-12-09",
                ),
            )
        }
    }
}
