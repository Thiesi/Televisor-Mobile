package de.networkxxiii.fernseher.widgets

import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures.at
import de.networkxxiii.fernseher.core.api.ApiAssignment
import de.networkxxiii.fernseher.core.api.ApiPlanOption
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The "my picks" widget's background checks of the account: when they run, and what they take over. */
@RunWith(AndroidJUnit4::class)
class AccountCheckTest {
    @Volatile private var picks = "3.7"
    @Volatile private var refuse = false
    @Volatile private var searches = """{"searches":[]}"""
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val etag = "\"$picks\""
                calls += "${request.method} ${request.url.encodedPath}"
                return when {
                    refuse -> MockResponse(code = 401, body = """{"error":{"status":401,"message":"Signed out","code":"token"}}""")
                    request.url.encodedPath == "/api/v1/me/searches" -> MockResponse(code = 200, body = searches)
                    request.url.encodedPath != "/api/v1/me" -> MockResponse(code = 404)
                    request.headers["If-None-Match"] == etag -> MockResponse(code = 304).also { calls += "304" }
                    else -> MockResponse.Builder().addHeader("ETag", etag)
                        .body("""{"plan":{"picks":"$picks","mode":"balanced","etag":"\"p-$picks\""}}""").build()
                }
            }
        }
    }
    private val data = TestDataRule(token = "tok") { server.url("/api/v1/") }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() = server.start()
        override fun after() = server.close()
    }).around(data)

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val now = TestDataRule.NOW // 13:00 in Berlin

    private fun place() = shadowOf(AppWidgetManager.getInstance(app)).createWidget(PicksWidgetProvider::class.java, R.layout.widget_loading)

    private fun work(name: String) = WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().filter { !it.state.isFinished }

    /** Runs [block] off the main thread, as WorkManager does, while the main thread does its own work. */
    private fun <T> offMain(block: suspend () -> T): T = runBlocking {
        val result = async(Dispatchers.IO) { block() }
        val until = System.currentTimeMillis() + 10_000
        while (!result.isCompleted && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("finished in time", result.isCompleted)
        result.await()
    }

    private fun check() = offMain { TestListenableWorkerBuilder<AccountCheckWorker>(app).build().doWork() }

    private fun live(event: Long, from: String, to: String) =
        ApiAssignment(event, "Film $event", reason = "as_selected", option = ApiPlanOption("live", at(from), at(to), event, listOf("zdf")))

    @Test
    fun itChecksOnlySignedInWithThePicksWidgetPlaced() {
        AccountCheck.arrange(app)
        assertTrue(work(AccountCheck.PERIODIC).isEmpty())
        // "Now and next" doesn't depend on the account's picks.
        shadowOf(AppWidgetManager.getInstance(app)).createWidget(NowWidgetProvider::class.java, R.layout.widget_loading)
        AccountCheck.arrange(app)
        assertTrue(work(AccountCheck.PERIODIC).isEmpty())
        place()
        AccountCheck.arrange(app)
        AccountCheck.arrange(app)
        val info = work(AccountCheck.PERIODIC).single()
        assertEquals(TimeUnit.MINUTES.toMillis(15), info.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        // The last one taken off the home screen.
        PicksWidgetProvider().onDisabled(app)
        assertTrue(work(AccountCheck.PERIODIC).isEmpty())
    }

    @Test
    fun aPickTheServerTookOutGoesAndAnUnchangedAccountChangesNothing() {
        place()
        assertEquals(ListenableWorker.Result.success(), check())
        val settings = FernseherData.get(app).settings
        assertEquals(listOf(Pick(3), Pick(7)), settings.picks.value)
        WorkManager.getInstance(app).cancelAllWork()
        check()
        assertEquals(1, calls.count { it == "304" })
        assertTrue("nothing to draw", work("widgets").isEmpty())
        // The airing is over: the server has taken 3 out.
        picks = "7"
        check()
        assertEquals(listOf(Pick(7)), settings.picks.value)
        assertEquals(WorkInfo.State.ENQUEUED, work("widgets").single().state)
        assertEquals(1, work("reminders").size)
        assertTrue(calls.toString(), calls.none { it.startsWith("PUT") })
    }

    @Test
    fun withoutTheWidgetOrTheTokenItStops() {
        check()
        assertTrue("no widget, no request", calls.isEmpty())
        place()
        AccountCheck.arrange(app)
        refuse = true
        check()
        assertEquals(AccountState.SignedOut, FernseherData.get(app).account.state.value)
        assertTrue(work(AccountCheck.PERIODIC).isEmpty())
    }

    @Test
    fun anExtraCheckFollowsTheEndOfAPlannedAiring() {
        val plan = ApiPlanResult(
            listOf(
                live(1, "11:00", "12:00"),
                live(2, "12:10", "13:40"),
                live(3, "20:15", "21:45"),
                ApiAssignment(4, "Doku", reason = "mediathek", option = ApiPlanOption("mediathek", media = 4)),
            ),
        )
        assertEquals(at("13:43"), AccountCheck.nextAfterAiring(plan, now))
        // Drawn again at the very end: the check for the airing just ended isn't lost to the next one.
        assertEquals(at("13:43"), AccountCheck.nextAfterAiring(plan, at("13:40").plusSeconds(1)))
        assertEquals(at("21:48"), AccountCheck.nextAfterAiring(plan, at("13:43")))
        assertNull(AccountCheck.nextAfterAiring(plan, at("23:00")))

        AccountCheck.afterAiring(app, plan, now)
        assertTrue("no widget", work(AccountCheck.AFTER_AIRING).isEmpty())
        place()
        AccountCheck.afterAiring(app, plan, now)
        AccountCheck.afterAiring(app, plan, now)
        assertEquals(TimeUnit.MINUTES.toMillis(43), work(AccountCheck.AFTER_AIRING).single().initialDelayMillis)
    }

    @Test
    fun withKeptSearchesItChecksWithoutTheWidgetAndTellsOfEachNewFindOnce() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val kept = FernseherData.get(app).keptSearches
        offMain { kept.check() }
        AccountCheck.arrange(app)
        assertTrue("no kept searches", work(AccountCheck.PERIODIC).isEmpty())
        searches = """{"searches":[{"id":4,"query":"Tatort","mode":"suggest"}],
            "suggestions":[{"id":21,"search":4,"query":"Tatort","state":"suggested","new":true,"in_plan":false,
              "event":{"id":9,"channel":"zdf","start":"2026-12-14T19:15:00Z","end":"2026-12-14T20:45:00Z","title":"Tatort"}}],"new":1}"""
        offMain { kept.check() }
        AccountCheck.arrange(app)
        assertEquals(1, work(AccountCheck.PERIODIC).size)
        val notifications = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        check()
        assertTrue(calls.contains("GET /api/v1/me/searches"))
        val shown = notifications.allNotifications.single()
        assertEquals("New from your kept searches: 1", shown.extras.getString(android.app.Notification.EXTRA_TITLE))
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        check()
        assertTrue("told once", notifications.allNotifications.isEmpty())
        // The last "my picks" widget going doesn't stop what kept searches need.
        place()
        AccountCheck.widgetGone(app)
        assertEquals(1, work(AccountCheck.PERIODIC).size)
    }

    @Test
    fun aSignOutDropsTheWidgetsRemovalsStillToSendAndTheNoticeOfNewFinds() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        PickRemoval.remove(app, 7)
        val removals = { WorkManager.getInstance(app).getWorkInfosByTag(PickRemoval.TAG).get().filter { !it.state.isFinished } }
        assertEquals(1, removals().size)
        val offer = de.networkxxiii.fernseher.core.api.ApiOffer(
            21, 4, "Tatort", de.networkxxiii.fernseher.core.api.ApiOffer.SUGGESTED, new = true,
            event = de.networkxxiii.fernseher.core.api.ApiEvent(9, "zdf", at("20:15"), at("21:45"), "Tatort"),
        )
        de.networkxxiii.fernseher.planner.KeptSearchNotifications.show(app, listOf(offer), now)
        val notifications = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        assertEquals(1, notifications.allNotifications.size)
        FernseherData.get(app).account.forget()
        assertTrue("sent with another sign-in's token otherwise", removals().isEmpty())
        assertTrue(notifications.allNotifications.isEmpty())
    }
}
