package de.networkxxiii.fernseher.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The sync against a fake API: what is stored, what is sent, and what survives a lost connection. */
@RunWith(AndroidJUnit4::class)
class SyncerTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val server = MockWebServer()
    private val fake = FakeApi()
    private lateinit var db: CacheDatabase
    private lateinit var syncer: Syncer
    private lateinit var repo: GuideRepository
    private lateinit var archive: Archive

    @Before
    fun setUp() {
        server.dispatcher = fake
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CacheDatabase::class.java).build()
        syncer = Syncer(
            FernseherApi(OkHttpClient(), server.url("/api/v1/")),
            db,
            Clock.fixed(now, ZoneOffset.UTC),
            spacing = Duration.ZERO,
        )
        archive = Archive(FernseherApi(OkHttpClient(), server.url("/api/v1/")))
        repo = GuideRepository(db, syncer, archive)
    }

    @After
    fun tearDown() {
        db.close()
        server.close()
    }

    private fun day(s: String) = LocalDate.parse(s)

    private suspend fun allProgrammes() =
        repo.programmes(Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-01-31T00:00:00Z")).first()

    @Test
    fun firstSyncStoresChannelsGenresAndEveryDayNearestFirst() = runTest {
        val outcome = syncer.sync()

        assertEquals(SyncOutcome.Done(fresh = 3, unchanged = 0), outcome)
        assertEquals(
            "today, tomorrow, yesterday",
            listOf("/api/v1/days/2026-12-09", "/api/v1/days/2026-12-10", "/api/v1/days/2026-12-08"),
            fake.paths.filter { it.startsWith("/api/v1/days/") },
        )
        assertEquals(listOf("das-erste", "zdf"), repo.channels.first().map { it.key })
        assertEquals(listOf("Film & Serie", "Kultur"), repo.genres("de").first().map { it.label })
        assertEquals(listOf("Film & series", "Culture"), repo.genres("en").first().map { it.label })
        assertEquals(10, allProgrammes().size)

        val status = repo.status.first()
        assertEquals(Instant.parse("2026-12-09T11:00:00Z"), status.epgUpdated)
        assertEquals(now, status.lastSync)
        assertEquals(listOf(day("2026-12-08"), day("2026-12-09"), day("2026-12-10")), status.days)
        assertFalse(status.isStale(now))
    }

    @Test
    fun aProgrammeAcrossFiveInTheMorningIsStoredOnce() = runTest {
        syncer.sync()
        // Programme 9_2 runs from 04:30 to 05:30 Berlin time, so both 08 and 09 deliver it.
        assertEquals(1, allProgrammes().count { it.id == 9_2L })
        assertEquals(allProgrammes().map { it.id }.toSet().size, allProgrammes().size)
    }

    @Test
    fun theSecondSyncSendsEtagsAndUnchangedDaysCostA304() = runTest {
        syncer.sync()
        fake.paths.clear()

        val outcome = syncer.sync()

        assertEquals(SyncOutcome.Done(fresh = 0, unchanged = 3), outcome)
        // Channels and genres are always read in full; everything else costs a 304.
        assertEquals(fake.paths.filterNot { it == "/api/v1/channels" || it == "/api/v1/genres" }, fake.notModified)
        assertEquals(10, allProgrammes().size)
    }

    @Test
    fun aShortChannelListIsReplacedEvenWhenTheServerCallsItUnchanged() = runTest {
        // The state a phone was found in (2026-12-16): a channel list short of channels the server
        // has, stored with the ETag the server's current list carries, so a conditional read kept it.
        syncer.sync()
        db.cache().replaceChannels(listOf(ChannelRow("zdf", 2, "ZDF")), listOf(VariantRow("zdf", "zdf", "ZDF", 0)))
        assertEquals(listOf("zdf"), repo.channels.first().map { it.key })
        fake.paths.clear()

        syncer.sync()

        assertEquals(listOf("das-erste", "zdf"), repo.channels.first().map { it.key })
        assertFalse("/api/v1/channels" in fake.notModified)
    }

    @Test
    fun afterOneSyncEverythingStaysReadableWithoutNetwork() = runTest {
        syncer.sync()
        server.close()

        val outcome = syncer.sync()

        assertEquals(SyncOutcome.Failed(SyncError.Offline, fresh = 0), outcome)
        assertEquals(10, allProgrammes().size)
        assertEquals(2, repo.channels.first().size)
        val status = repo.status.first()
        assertEquals(SyncError.Offline, status.lastError)
        assertEquals("the last complete sync is kept", now, status.lastSync)
    }

    @Test
    fun aDayBeforeTheSyncedOnesComesFromTheArchiveAndIsNotStored() = runTest {
        syncer.sync()
        val before = fake.paths.size

        val load = repo.day(day("2026-12-05")).first { it !is DayLoad.Loading }

        assertEquals(listOf(42L, 51L, 53L, 52L), (load as DayLoad.Ready).programmes.map { it.id })
        assertEquals(listOf("/api/v1/days/2026-12-05"), fake.paths.drop(before))
        assertEquals("not stored in the cache", 10, allProgrammes().size)
        // Kept in memory: asking again costs no request.
        repo.day(day("2026-12-05")).first { it !is DayLoad.Loading }
        assertEquals(before + 1, fake.paths.size)
        // A synced day still comes from the cache.
        assertTrue(repo.day(day("2026-12-09")).first() is DayLoad.Ready)
        assertEquals(before + 1, fake.paths.size)
    }

    @Test
    fun anArchiveDayWithoutNetworkSaysSo() = runTest {
        syncer.sync()
        server.close()
        assertEquals(DayLoad.Failed(SyncError.Offline), repo.day(day("2026-12-04")).first { it !is DayLoad.Loading })
    }

    @Test
    fun aFailureHalfwayKeepsTheSyncedDaysButClaimsNoFreshness() = runTest {
        fake.failDay = "2026-12-10"

        val outcome = syncer.sync()

        assertEquals(SyncOutcome.Failed(SyncError.Server, fresh = 1), outcome)
        assertEquals(listOf(82L, 91L, 92L, 93L), allProgrammes().map { it.id }.sorted())
        val status = repo.status.first()
        assertNull(status.lastSync)
        assertTrue("no complete sync yet, so the data may be old", status.isStale(now))
        // The index's days and the archive's start are kept, so the stored days can be reached.
        assertEquals(listOf(day("2026-12-08"), day("2026-12-09"), day("2026-12-10")), status.days)
        assertEquals(day("2026-12-03"), status.archiveFirst)
    }

    @Test
    fun rateLimitingStopsTheSync() = runTest {
        fake.rateLimited = true
        assertEquals(SyncOutcome.Failed(SyncError.RateLimited, fresh = 0), syncer.sync())
    }

    @Test
    fun daysThatLeaveTheIndexArePruned() = runTest {
        syncer.sync()
        fake.days = listOf("2026-12-09", "2026-12-10", "2026-12-11")
        fake.index++

        syncer.sync()

        val ids = allProgrammes().map { it.id }.toSet()
        assertFalse("ended before the first listed day", 8_1L in ids)
        assertTrue("runs into the first listed day", 9_2L in ids)
        assertTrue(11_1L in ids)
    }

    @Test
    fun aRecentSyncIsNotRepeatedOnStart() = runTest {
        syncer.sync()
        fake.paths.clear()
        assertNull(syncer.syncIfDue(Duration.ofMinutes(30)))
        assertTrue(fake.paths.isEmpty())
    }

    /** A small API: two channels, two genres, and four programmes a day (two of them shared with the neighbours). */
    private class FakeApi : Dispatcher() {
        val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val notModified: MutableList<String> = Collections.synchronizedList(mutableListOf())
        @Volatile var days = listOf("2026-12-08", "2026-12-09", "2026-12-10")
        @Volatile var index = 1
        @Volatile var failDay: String? = null
        @Volatile var rateLimited = false

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath
            paths += path
            if (rateLimited) return MockResponse.Builder().code(429)
                .body("""{"error":{"status":429,"message":"Too many requests."}}""").build()
            val lang = request.url.queryParameter("lang")
            val (etag, body) = when {
                path == "/api/v1/" -> "\"i$index\"" to info()
                path == "/api/v1/channels" -> "\"c1\"" to CHANNELS
                path == "/api/v1/genres" && lang == "de" -> "\"gde\"" to GENRES_DE
                path == "/api/v1/genres" && lang == "en" -> "\"gen\"" to GENRES_EN
                path.startsWith("/api/v1/days/") -> {
                    val d = path.removePrefix("/api/v1/days/")
                    if (d == failDay) return MockResponse.Builder().code(500)
                        .body("""{"error":{"status":500,"message":"Oops."}}""").build()
                    "\"d$d\"" to day(LocalDate.parse(d))
                }
                else -> return MockResponse.Builder().code(404).build()
            }
            if (request.headers["If-None-Match"] == etag) {
                notModified += path
                return MockResponse.Builder().code(304).addHeader("ETag", etag).build()
            }
            return MockResponse.Builder().code(200).addHeader("ETag", etag).body(body).build()
        }

        private fun info() = """{"api":1,"release":"test","epg_updated":"2026-12-09T11:00:00Z",""" +
            """"days":[${days.joinToString(",") { "\"$it\"" }}],"archive_first":"2026-12-03"}"""

        /** Ids are <day of month><n>: n=1 in the morning, 3 in the evening, 2 across 05:00 into the next day. */
        private fun day(d: LocalDate): String {
            val start = BroadcastDay.start(d)
            val n = d.dayOfMonth
            val events = buildList {
                // The programme of the previous day that runs across 05:00 into this one.
                add(event("${n - 1}2".toLong(), "zdf", start.minusSeconds(1800), start.plusSeconds(1800)))
                add(event("${n}1".toLong(), "das-erste", start.plusSeconds(3600), start.plusSeconds(7200)))
                add(event("${n}3".toLong(), "zdf", start.plusSeconds(15 * 3600), start.plusSeconds(16 * 3600)))
                add(event("${n}2".toLong(), "zdf", BroadcastDay.end(d).minusSeconds(1800), BroadcastDay.end(d).plusSeconds(1800)))
            }
            return """{"date":"$d","start":"$start","end":"${BroadcastDay.end(d)}","events":[${events.joinToString(",")}]}"""
        }

        private fun event(id: Long, channel: String, start: Instant, end: Instant) =
            """{"id":$id,"channel":"$channel","start":"$start","end":"$end","title":"P$id","subtitle":"",""" +
                """"description":"","genre":"film","flags":["subtitles"],"min_age":null,"mediathek":false,"group":null}"""

        companion object {
            const val CHANNELS = """{"channels":[{"number":1,"key":"das-erste","name":"Das Erste",""" +
                """"variants":[{"slug":"das-erste","name":"Das Erste"}]},{"number":2,"key":"zdf","name":"ZDF",""" +
                """"variants":[{"slug":"zdf","name":"ZDF"}]}]}"""
            const val GENRES_DE = """{"genres":[{"code":"film","label":"Film & Serie","colour":"#e9609e","filter":true},""" +
                """{"code":"culture","label":"Kultur","colour":null,"filter":true}]}"""
            const val GENRES_EN = """{"genres":[{"code":"film","label":"Film & series","colour":"#e9609e","filter":true},""" +
                """{"code":"culture","label":"Culture","colour":null,"filter":true}]}"""
        }
    }
}
