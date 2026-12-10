package de.networkxxiii.fernseher.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.core.data.Reminder
import de.networkxxiii.fernseher.settings.SettingsTags
import de.networkxxiii.fernseher.shell.OpenRequest
import de.networkxxiii.fernseher.shell.Tab
import java.time.Instant
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Reminders: set as alarms from the plan, shown as notifications, set again when the system asks. */
@RunWith(AndroidJUnit4::class)
class ReminderTest {
    private val server = MockWebServer()

    @Volatile private var plan = PLAN
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath == "/api/v1/plan") MockResponse.Builder().code(200).body(plan).build()
                else MockResponse.Builder().code(404).build()
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val alarmManager get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val settings get() = FernseherData.get(app).settings

    @After
    fun tearDown() = server.close()

    private fun reminder(pick: Long, at: String, end: String = "23:00") = Reminder(
        pick, pick, "Programm $pick", "", "ZDF", TestFixtures.at(at).plusSeconds(600), TestFixtures.at(end), TestFixtures.at(at),
    )

    private fun runWorker(): ListenableWorker.Result = runBlocking { TestListenableWorkerBuilder<ReminderWorker>(app).build().doWork() }

    @Test
    @Config(sdk = [34])
    fun exactAlarmsWhenAllowedAndAWindowOtherwise() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val alarms = ReminderAlarms(app)
        alarms.replace(listOf(reminder(1, "20:05")), TestFixtures.at("19:00"))
        val exact = alarmManager.scheduledAlarms.single()
        assertEquals(TestFixtures.at("20:05").toEpochMilli(), exact.triggerAtTime)

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        alarms.replace(listOf(reminder(2, "21:00")), TestFixtures.at("19:00"))
        // The first is cancelled; the second comes in the ten minutes before its time, never later.
        val window = alarmManager.scheduledAlarms.single()
        assertEquals(TestFixtures.at("21:00").toEpochMilli() - ReminderAlarms.WINDOW_MS, window.triggerAtTime)
        assertEquals(listOf(2L), alarms.scheduled().map { it.pick })
    }

    @Test
    @Config(sdk = [34])
    fun insideItsWindowAReminderComesAtOnceNotLate() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val alarms = ReminderAlarms(app)
        val r = reminder(1, "20:05")
        // Set again three minutes before its time (an app start, a sync): a window starting now could end
        // seven minutes late; it is due anyway, so it comes now.
        val now = TestFixtures.at("20:02")
        alarms.replace(listOf(r), now)
        assertTrue(alarmManager.scheduledAlarms.isEmpty())
        val sent = shadowOf(app).broadcastIntents.filter { it.action == ReminderAlarms.ACTION }
        assertEquals(1, sent.size)
        assertEquals(r, Reminder.fromJson(sent.single().getStringExtra(ReminderAlarms.EXTRA)!!))
        // Set again a minute later: not a second time.
        alarms.replace(listOf(r), now.plusSeconds(60))
        assertEquals(1, shadowOf(app).broadcastIntents.count { it.action == ReminderAlarms.ACTION })
        assertTrue(alarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun theWorkerSetsRemindersForThePlansAiringsOnTv() {
        settings.setPicks(listOf(Pick(3), Pick(5)))
        settings.setReminderMinutes(10)
        assertEquals(ListenableWorker.Result.success(), runWorker())
        val set = ReminderAlarms(app).scheduled()
        // Only the airing on TV, with the channel's name, ten minutes before.
        assertEquals(listOf(3L), set.map { it.pick })
        assertEquals("ZDF", set.single().channel)
        assertEquals(TestFixtures.at("13:50"), set.single().at)

        settings.setReminderMinutes(0)
        runWorker()
        assertTrue(ReminderAlarms(app).scheduled().isEmpty())
        assertTrue(alarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun aPickExpectedInTheMediathekIsRemindedAfterItsAiring() {
        plan = PLAN.replace(""""kind":"mediathek","start":null,"end":null,"event":null,"channels":[],"media":null,"certainty":1.0""", """"kind":"mediathek","start":null,"end":null,"event":null,"channels":[],"media":null,"certainty":0.6""")
        check(plan != PLAN)
        settings.setPicks(listOf(Pick(3), Pick(5)))
        settings.setReminderMinutes(10)
        runWorker()
        val online = ReminderAlarms(app).scheduled().single { it.pick == 5L }
        // Programme 5 runs 12:30–13:25 on arte: due when it ends.
        assertEquals(Reminder.Kind.Mediathek, online.kind)
        assertEquals(TestFixtures.at("13:25"), online.at)
        assertEquals("arte", online.channel)
    }

    @Test
    fun aReminderThatCameEarlyIsNotSetAgain() {
        settings.setPicks(listOf(Pick(3)))
        settings.setReminderMinutes(10)
        runWorker()
        val set = ReminderAlarms(app).scheduled().single()
        // Without exact alarms it may come up to ten minutes early, while its time is still ahead.
        ReminderReceiver().onReceive(app, ReminderAlarms.intent(app, set))
        runWorker()
        assertTrue(ReminderAlarms(app).scheduled().isEmpty())
    }

    @Test
    fun remindMeLaterFollowsThePicks() {
        settings.setPicks(listOf(Pick(3)))
        settings.setReminderMinutes(10)
        val alarms = ReminderAlarms(app)
        alarms.snooze(reminder(3, "13:50"), Instant.now())
        runWorker()
        assertEquals(listOf(3L), alarms.snoozed().map { it.pick })

        settings.setPicks(emptyList())
        runWorker()
        assertTrue(alarms.snoozed().isEmpty())
        assertTrue(alarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    @Config(qualifiers = "de")
    fun aTvReminderOpensTheAiringAndCanComeAgainLater() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val r = reminder(3, "13:50", end = "15:00").copy(event = 33)
        ReminderNotifications.show(app, r, TestFixtures.at("13:50"))
        val shown = notifications.allNotifications.single()
        assertEquals(listOf("Öffnen", "Später erinnern"), shown.actions.map { it.title.toString() })
        assertEquals(OpenRequest.Programme(33), OpenRequest.from(app, shadowOf(shown.contentIntent).savedIntent))

        // "Remind me later": the notification goes, and comes again in ten minutes.
        val later = shadowOf(shown.actions[1].actionIntent).savedIntent
        val before = System.currentTimeMillis()
        ReminderReceiver().onReceive(app, later)
        assertTrue(notifications.allNotifications.isEmpty())
        val again = alarmManager.scheduledAlarms.single()
        assertTrue(again.triggerAtTime - before in ReminderAlarms.SNOOZE_MS - 1_000..ReminderAlarms.SNOOZE_MS + 5_000)
        assertTrue(ReminderAlarms(app).scheduled().isEmpty())
    }

    @Test
    @Config(qualifiers = "de")
    fun aMediathekReminderOffersToPlayIt() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val r = reminder(5, "13:25").copy(kind = Reminder.Kind.Mediathek)
        ReminderNotifications.show(app, r, TestFixtures.at("13:25"))
        val shown = notifications.allNotifications.single()
        assertEquals("Jetzt wohl in der Mediathek", shown.extras.getCharSequence("android.text").toString())
        assertEquals(listOf("In der Mediathek abspielen", "Öffnen"), shown.actions.map { it.title.toString() })
        assertEquals(OpenRequest.Programme(5, play = true), OpenRequest.from(app, shadowOf(shown.actions[0].actionIntent).savedIntent))
    }

    @Test
    fun withoutAConnectionOrStoredPlanTheWorkerTriesAgainLater() {
        server.close()
        settings.setPicks(listOf(Pick(3)))
        settings.setReminderMinutes(10)
        assertEquals(ListenableWorker.Result.retry(), runWorker())
    }

    @Test
    @Config(qualifiers = "de")
    fun aDueReminderIsShownUnlessTheProgrammeHasEnded() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val r = reminder(3, "13:50", end = "15:00")
        ReminderNotifications.show(app, r, TestFixtures.at("13:50"))
        val shown = notifications.allNotifications.single()
        assertEquals("Programm 3", shown.extras.getString("android.title"))
        assertEquals("14:00–15:00 auf ZDF", shown.extras.getCharSequence("android.text").toString())
        assertEquals(ReminderNotifications.CHANNEL, shown.channelId)

        app.getSystemService(NotificationManager::class.java).cancelAll()
        ReminderNotifications.show(app, r, TestFixtures.at("15:00"))
        assertTrue(notifications.allNotifications.isEmpty())
    }

    @Test
    fun withoutTheNotificationPermissionNothingIsShown() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ReminderNotifications.show(app, reminder(3, "13:50"), TestFixtures.at("13:50"))
        assertTrue(notifications.allNotifications.isEmpty())
    }

    @Test
    fun theAlarmCarriesTheReminderToTheNotification() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // Due now: the receiver checks the real clock, so the programme ends in the future.
        val now = Instant.now()
        val r = Reminder(9, 9, "Tatort", "", "Das Erste", now.plusSeconds(600), now.plusSeconds(6000), now)
        ReminderReceiver().onReceive(app, ReminderAlarms.intent(app, r))
        assertEquals("Tatort", notifications.allNotifications.single().extras.getString("android.title"))
    }

    @Test
    fun afterARestartTheRemindersAreSetAgain() {
        ReminderSystemReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        val work = WorkManager.getInstance(app).getWorkInfosForUniqueWork("reminders").get()
        assertTrue(work.isNotEmpty())
    }

    @Test
    @Config(qualifiers = "de", sdk = [34])
    fun turningRemindersOnAsksForWhatIsMissing() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        compose.onNodeWithTag(SettingsTags.SCREEN).performScrollToNode(hasTestTag(ReminderTags.minutes(10)))
        compose.onNodeWithTag(ReminderTags.minutes(10)).performClick()
        assertEquals(10, settings.reminderMinutes.value)
        // Notifications are not allowed yet (the system's question stays unanswered here).
        compose.onNodeWithTag(SettingsTags.SCREEN).performScrollToNode(hasTestTag(ReminderTags.NOTIFICATIONS_OFF))

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.onNodeWithTag(SettingsTags.SCREEN).performScrollToNode(hasTestTag(ReminderTags.NOT_EXACT))
        compose.onNodeWithTag(ReminderTags.ALLOW_EXACT).assertExists()
        assertNull(compose.onAllNodes(hasTestTag(ReminderTags.NOTIFICATIONS_OFF)).fetchSemanticsNodes().firstOrNull())
    }

    companion object {
        private fun at(hhmm: String) = TestFixtures.at(hhmm).toString()

        /** Programme 3 on TV at 14:00 (ZDF), programme 5 in the Mediathek. */
        val PLAN = """
            {"assignments":[
             {"event":3,"title":"Ein Fernsehfilm","subtitle":"","important":false,"reason":"rerun",
              "option":{"kind":"live","start":"${at("14:00")}","end":"${at("15:30")}","event":33,"channels":["zdf"],"media":null,"certainty":1.0,"available_from":null},
              "moved_by":[],"busy":false,"backups":[]},
             {"event":5,"title":"Vulkane der Welt","subtitle":"","important":false,"reason":"mediathek",
              "option":{"kind":"mediathek","start":null,"end":null,"event":null,"channels":[],"media":null,"certainty":1.0,"available_from":null},
              "moved_by":[],"busy":false,"backups":[]}
            ],"conflicts":[],"optimal":true}
        """.trimIndent()
    }
}
