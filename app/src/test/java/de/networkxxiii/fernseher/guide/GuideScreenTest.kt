package de.networkxxiii.fernseher.guide

import androidx.compose.ui.test.assert
import de.networkxxiii.fernseher.programme.ProgrammeTags
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.shell.Tab
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideScreenTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun tag(t: String) = compose.onNodeWithTag(t)

    @Before
    fun openGuide() {
        tag(Tab.Guide.navTag).performClick()
    }

    @Test
    @Config(qualifiers = "de")
    fun theGridShowsTodayAroundNow() {
        tag(GuideTags.GRID).assertIsDisplayed()
        tag(GuideTags.VIEW_GRID).assertIsSelected()
        tag(GuideTags.DAY).assertTextContains("09.12.", substring = true)
        tag(GuideTags.channel("das-erste")).assertTextContains("01", substring = true)
        tag(programmeTag(1)).assert(
            hasContentDescription("12:00 bis 13:15, hat früher begonnen, Mittagsmagazin, Mit Wetter und Börse, Läuft, Nachrichten"),
        )
        // Too short to show text, but TalkBack still hears it.
        tag(programmeTag(12)).assert(hasContentDescription("14:00 bis 14:05, Kurz, Nachrichten"))
    }

    @Test
    @Config(qualifiers = "de")
    fun aProgrammeThatBeganLeftOfTheViewIsMarked() {
        // The grid opens at 12:30: the Mittagsmagazin (12:00) began left of it, the 13:15 programme didn't.
        tag(programmeTag(1)).assert(hasContentDescription("hat früher begonnen", substring = true))
        tag(programmeTag(2)).assert(hasContentDescription("13:15 bis 14:00, Nachrichten am Mittag", substring = true))
        compose.onNode(hasTestTag(programmeTag(2)) and hasContentDescription("hat früher begonnen", substring = true)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun shortProgrammesOpenFromTheChannelCell() {
        // At 12:30 the five-minute "Kurz" (14:00) is out of view: no "+n" yet.
        tag(GuideTags.shorts("zdf")).assertDoesNotExist()
        scrollGridBy(minutes = 75)
        tag(GuideTags.shorts("zdf"))
            .assert(hasContentDescription("ZDF: 1 kurze Sendung zeigen"))
            .performClick()
        tag(GuideTags.SHORT_SHEET).assertIsDisplayed()
        compose.onNode(hasTestTag(programmeTag(12)) and hasAnyAncestor(hasTestTag(GuideTags.SHORT_SHEET)))
            .assertTextContains("Kurz")
            .performClick()
        tag(GuideTags.SHORT_SHEET).assertDoesNotExist()
        tag(ProgrammeTags.TITLE).assertTextContains("Kurz")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp")
    fun theShortProgrammesStayOpenWhenTheScreenTurns() {
        scrollGridBy(minutes = 75)
        tag(GuideTags.shorts("zdf")).performClick()
        compose.activityRule.scenario.recreate()
        tag(GuideTags.SHORT_SHEET).assertIsDisplayed()
        compose.onNode(hasTestTag(programmeTag(12)) and hasAnyAncestor(hasTestTag(GuideTags.SHORT_SHEET))).assertTextContains("Kurz")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun aNarrowCellOpensTheShortProgrammes() {
        scrollGridBy(minutes = 75)
        tag(programmeTag(12)).performClick()
        tag(GuideTags.SHORT_SHEET).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/guide-short-sheet.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun aHiddenGenreLeavesNoShortProgramme() {
        FernseherData.get(compose.activity.application).settings.setHiddenGenres(setOf("news"))
        compose.waitForIdle()
        scrollGridBy(minutes = 75)
        // "Kurz" is news: a gap, and nothing to count.
        tag(GuideTags.shorts("zdf")).assertDoesNotExist()
    }

    private fun scrollGridBy(minutes: Int) {
        val px = with(compose.density) { (MinuteWidth * minutes).toPx() }
        tag(GuideTags.GRID).performSemanticsAction(SemanticsActions.ScrollBy) { it(px, 0f) }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "de")
    fun theListLeavesOutWhatHasEndedToday() {
        tag(GuideTags.VIEW_LIST).performClick()
        tag(GuideTags.LIST).assertIsDisplayed()
        tag(programmeTag(1)).assertTextContains("Mittagsmagazin").assertTextContains("UT")
        compose.onNodeWithTag(programmeTag(11)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de")
    fun daysBackAndForward() {
        tag(GuideTags.DAY_AFTER).performClick()
        tag(GuideTags.DAY).assertTextContains("10.12.", substring = true)
        tag(GuideTags.EMPTY).assertTextContains("Für diesen Tag gibt es keine Programmdaten.")
        tag(GuideTags.DAY_BEFORE).performClick()
        tag(GuideTags.DAY_BEFORE).performClick()
        tag(GuideTags.DAY).assertTextContains("08.12.", substring = true)
        tag(GuideTags.DAY_BEFORE).assertIsNotEnabled()
        tag(GuideTags.TODAY).performClick()
        tag(GuideTags.DAY).assertTextContains("09.12.", substring = true)
        tag(GuideTags.DAY_BEFORE).assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshotGrid() = compose.onRoot().captureRoboImage("src/test/screenshots/guide-grid.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotGridSmallestWidth() =
        compose.onRoot().captureRoboImage("src/test/screenshots/guide-grid-320dp.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi", fontScale = 2.0f)
    fun screenshotGridLargestFont() =
        compose.onRoot().captureRoboImage("src/test/screenshots/guide-grid-font-200.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "en-w411dp-h891dp-xhdpi")
    fun screenshotList() {
        tag(GuideTags.VIEW_LIST).performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/guide-list.png", roborazziOptions = options)
    }
}
