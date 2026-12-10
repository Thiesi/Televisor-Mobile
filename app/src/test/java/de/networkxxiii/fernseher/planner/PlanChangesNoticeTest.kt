package de.networkxxiii.fernseher.planner

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.core.data.PlanChange
import de.networkxxiii.fernseher.core.data.PlanMode
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.StationColors
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The planner tells what new programme data changed; a notification tells it once. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanChangesNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val names = mapOf("das-erste" to "Das Erste")
    private val moved = PlanChange(
        1, "Tatort", PlanChange.Kind.Moved, Instant.parse("2026-12-09T20:15:00Z"), Instant.parse("2026-12-09T20:30:00Z"), listOf("das-erste"),
    )
    private val gone = PlanChange(2, "Doku am Abend", PlanChange.Kind.Unplanned, Instant.parse("2026-12-09T22:00:00Z"))
    private val online = PlanChange(3, "Kulturzeit", PlanChange.Kind.Mediathek, Instant.parse("2026-12-10T18:30:00Z"))
    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun theNoticeListsTheChangesAndOpensTheirProgrammes() {
        val opened = mutableListOf<Long>()
        var seen = false
        compose.setContent {
            FernseherTheme {
                Box(Modifier.fillMaxSize().background(StationColors.Background)) {
                    PlannerContent(
                        listOf(Pick(1), Pick(2), Pick(3)), PlanMode.Balanced, null, names, now,
                        onProgramme = { opened += it },
                        changes = listOf(moved, gone, online),
                        onChangesSeen = { seen = true },
                    )
                }
            }
        }
        // Berlin time; the day as the planner writes it.
        compose.onNodeWithTag(PlannerTags.change(1)).assertTextEquals("Tatort: jetzt Mi 09.12. 21:30 auf Das Erste (bisher Mi 09.12. 21:15)")
        compose.onNodeWithTag(PlannerTags.change(2)).assertTextEquals("Doku am Abend (bisher Mi 09.12. 23:00): nicht mehr planbar")
        compose.onNodeWithTag(PlannerTags.change(3)).assertTextEquals("Kulturzeit (bisher Do 10.12. 19:30): jetzt nur noch in der Mediathek geplant")
        compose.onRoot().captureRoboImage("src/test/screenshots/planner-changes.png", roborazziOptions = options)
        compose.onNodeWithTag(PlannerTags.change(1)).performClick()
        assertEquals(listOf(1L), opened)
        compose.onNodeWithTag(PlannerTags.CHANGES_SEEN).performClick()
        assertEquals(true, seen)
    }

    @Test
    @Config(qualifiers = "en")
    fun aNotificationTellsOfNewChangesOnce() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        PlanChangeNotifications.showNew(app, listOf(moved), names, now)
        val shown = notifications.allNotifications.single()
        assertEquals("Your plan has changed", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Tatort: now Wed 9 Dec 21:30 on Das Erste (was Wed 9 Dec 21:15)", shown.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(PlanChangeNotifications.CHANNEL, shown.channelId)
        // The same change again: nothing new to tell.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        PlanChangeNotifications.showNew(app, listOf(moved), names, now)
        assertEquals(0, notifications.allNotifications.size)
        // Another one: the notification lists both.
        PlanChangeNotifications.showNew(app, listOf(moved, gone), names, now)
        val both = notifications.allNotifications.single()
        assertEquals(2, both.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.size)
        // None left (seen, or the airings are back): the notification goes.
        PlanChangeNotifications.showNew(app, emptyList(), names, now)
        assertEquals(0, notifications.allNotifications.size)
    }

    @Test
    @Config(qualifiers = "en")
    fun aTvTellsNothing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        PlanChangeNotifications.showNew(app, listOf(moved), names, now)
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
    }
}
