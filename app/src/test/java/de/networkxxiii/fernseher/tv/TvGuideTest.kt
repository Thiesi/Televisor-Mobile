package de.networkxxiii.fernseher.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.api.ApiEventDetail
import de.networkxxiii.fernseher.core.api.ApiMedia
import de.networkxxiii.fernseher.core.api.ApiStream
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.ui.StationColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.getBoundsInRoot
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))
private const val TV = "w960dp-h540dp-land-television-mdpi"

/** Programme ids in TestFixtures, in the order listed there. */
private const val MITTAGSMAGAZIN = 1L
private const val FERNSEHFILM = 3L
private const val KULTURMAGAZIN = 7L

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TvGuideTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<TvActivity>()

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun toGuide() {
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        node(TvTags.tab(TvTab.Guide)).assertIsFocused().assertIsSelected()
        // Down: the days, then the grid, on what runs now on the first channel.
        press(Key.DirectionDown)
        node(TvTags.day(TestDataRule.NOW.let(de.networkxxiii.fernseher.core.data.BroadcastDay::of))).assertIsFocused()
        press(Key.DirectionDown)
        node(TvTags.cell(MITTAGSMAGAZIN)).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun theGridFollowsTheRemoteAndOpensAProgramme() {
        toGuide()
        node(TvTags.day(TestDataRule.NOW.let(de.networkxxiii.fernseher.core.data.BroadcastDay::of))).assertIsSelected()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-guide.png", roborazziOptions = options)
        // Down: the programme on the next channel at the same time.
        press(Key.DirectionDown)
        node(TvTags.cell(FERNSEHFILM)).assertIsFocused()
        // OK opens its page; Back returns to the same cell.
        press(Key.DirectionCenter)
        node(TvTags.PROGRAMME).assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        node(TvTags.cell(FERNSEHFILM)).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun backFromALaterProgrammeKeepsItsCellInView() {
        toGuide()
        // Down to arte, right to the next programme, down to 3sat's 14:00 programme (beyond now's view).
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        node(TvTags.cell(KULTURMAGAZIN)).assertIsFocused()
        press(Key.DirectionCenter)
        node(TvTags.PROGRAMME).assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        // The grid stays at the programme (half an hour before it at the left edge) and isn't scrolled back
        // to now afterwards: then a cell far from now would be out of view while it has the focus.
        val cell = node(TvTags.cell(KULTURMAGAZIN)).assertIsFocused()
        assertEquals(cell.getUnclippedBoundsInRoot().right, cell.getBoundsInRoot().right)
        node(TvTags.cell(MITTAGSMAGAZIN)).assertIsNotDisplayed()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun pickingOnTheProgrammePageMarksTheCell() {
        toGuide()
        press(Key.DirectionCenter)
        // Offline (the test API refuses): no Mediathek, so the focus is on Pick.
        node(TvTags.PICK).assertIsFocused().assertTextContains("VORMERKEN")
        press(Key.DirectionCenter)
        node(TvTags.PICK).assertTextContains("VORGEMERKT ✓")
        val picked = runBlocking { FernseherData.get(compose.activity).planner.picked.first() }
        assertTrue(MITTAGSMAGAZIN in picked)
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-programme-offline.png", roborazziOptions = options)
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithTag(TvTags.picked(MITTAGSMAGAZIN), useUnmergedTree = true).assertIsDisplayed()
        node(TvTags.cell(MITTAGSMAGAZIN)).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun nowOpensTheProgrammeOfItsRow() {
        press(Key.DirectionDown)
        node(TvTags.nowRow("zdf")).assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Ein Fernsehfilm", substring = true).assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        node(TvTags.nowRow("zdf")).assertIsFocused()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvProgrammeContentTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val detail = ApiEventDetail(
        id = FERNSEHFILM, channel = "zdf", start = TestFixtures.at("12:10"), end = TestFixtures.at("13:40"),
        title = "Ein Fernsehfilm", subtitle = "Folge 3: Der Umweg",
        description = "Eine Kommissarin ermittelt in einem Fall, der weiter zurückreicht, als alle dachten. ".repeat(12),
        genre = "film", flags = listOf("subtitles"), minAge = 12, mediathek = true,
        media = listOf(
            ApiMedia(502, "rerun", emptyList(), "ZDF", "Ein Fernsehfilm (Wiederholung)", "", 5340, "https://www.zdf.de/b", listOf(ApiStream("hd", "https://example.invalid/b.mp4"))),
            ApiMedia(501, "airing", emptyList(), "ZDF", "Ein Fernsehfilm", "", 5400, "https://www.zdf.de/a", listOf(ApiStream("hd", "https://example.invalid/a.mp4"))),
            ApiMedia(503, "rerun", emptyList(), "ZDF", "Ohne Stream", "", 5400, "https://www.zdf.de/c"),
        ),
    )

    @Test
    @Config(qualifiers = "de-w960dp-h540dp-land-television-mdpi")
    fun playStartsWithThisAiringsEntry() {
        var played: Long? = null
        compose.setContent {
            TvTheme {
                Box(Modifier.fillMaxSize().background(StationColors.Background).padding(horizontal = 48.dp, vertical = 27.dp)) {
                    TvProgrammeContent(
                        FERNSEHFILM, null, TvDetails.Loaded(detail), mapOf("zdf" to "ZDF"), picked = false,
                        now = TestDataRule.NOW, message = null, onPlay = { played = it }, onPick = {},
                    )
                }
            }
        }
        // The airing's own entry is the first Play and has the focus; an entry without a stream has none.
        compose.onNodeWithTag(TvTags.play(501)).assertIsFocused().assertTextContains("ABSPIELEN")
        compose.onNodeWithTag(TvTags.play(502)).assertTextContains("WIEDERHOLUNG", substring = true)
        compose.onAllNodesWithTag(TvTags.play(503)).assertCountEquals(0)
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-programme.png", roborazziOptions = options)
        compose.onNodeWithTag(TvTags.play(501)).performKeyInputCenter()
        assertEquals(501L, played)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performKeyInputCenter() {
        performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }
}
