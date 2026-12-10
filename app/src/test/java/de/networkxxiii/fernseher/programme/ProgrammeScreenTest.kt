package de.networkxxiii.fernseher.programme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.api.ApiAiring
import de.networkxxiii.fernseher.core.api.ApiEventDetail
import de.networkxxiii.fernseher.core.api.ApiMedia
import de.networkxxiii.fernseher.core.api.ApiReview
import de.networkxxiii.fernseher.core.api.ApiStream
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.guide.GuideTags
import de.networkxxiii.fernseher.guide.programmeTag
import de.networkxxiii.fernseher.shell.Tab
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assert
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import androidx.test.core.app.ApplicationProvider
import android.content.Intent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

/** From the guide to a programme; without a connection the stored details show and a retry is offered. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProgrammeJourneyTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun offlineTheStoredProgrammeShows() {
        compose.onNodeWithTag(Tab.Guide.navTag).performClick()
        compose.onNodeWithTag(GuideTags.VIEW_LIST).performClick()
        compose.onNodeWithTag(programmeTag(1)).performClick()
        compose.onNodeWithTag(ProgrammeTags.TITLE).assertTextContains("Mittagsmagazin")
        compose.onNodeWithTag(Tab.Guide.navTag).assertIsDisplayed()
        // Share hands the line and link to the system's share sheet.
        compose.onNodeWithTag(ProgrammeTags.SHARE).performClick()
        val chooser = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertTrue(send.getStringExtra(Intent.EXTRA_TEXT)!!.endsWith("https://televisor.networkxxiii.de/event/1"))
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(ProgrammeTags.RETRY)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ohne Verbindung", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(ProgrammeTags.BACK).performClick()
        compose.onNodeWithTag(GuideTags.LIST).assertIsDisplayed()
    }
}

/** The page with the details loaded, as the API sends them. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProgrammeContentTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val detail = ApiEventDetail(
        id = 3, channel = "zdf", start = TestFixtures.at("12:10"), end = TestFixtures.at("13:40"),
        title = "Ein Fernsehfilm", subtitle = "Folge 3: Der Umweg",
        description = "Eine Kommissarin ermittelt in einem Fall, der weiter zurückreicht, als alle dachten.",
        genre = "film", flags = listOf("subtitles", "audio_description"), minAge = 12, mediathek = true,
        otherAirings = listOf(
            ApiAiring(TestFixtures.at("22:15"), TestFixtures.at("23:45"), listOf(77), listOf("zdf")),
            ApiAiring(TestFixtures.at("23:00").plusSeconds(86_400), TestFixtures.at("23:59").plusSeconds(86_400), listOf(78, 79), listOf("das-erste", "one")),
        ),
        lastConfirmed = TestFixtures.at("11:00"),
        parallel = listOf("one"),
        media = listOf(
            ApiMedia(
                501, "airing", listOf("audio_description"), "ZDF", "Ein Fernsehfilm", "Folge 3: Der Umweg", 5400,
                "https://www.zdf.de/filme/beispiel", listOf(ApiStream("hd", "https://example.invalid/a.mp4")),
            ),
            ApiMedia(502, "rerun", emptyList(), "ZDF", "Ein Fernsehfilm", "", 5340, "https://www.zdf.de/filme/beispiel-2"),
        ),
        reviews = listOf(ApiReview("Filmdienst", "https://www.filmdienst.de/film/details/1")),
    )
    private val names = mapOf("zdf" to "ZDF", "das-erste" to "Das Erste", "one" to "ONE")
    private val genres = mapOf("film" to Genre("film", "Film & Serie", "#e9609e", true))

    private var played: Long? = null
    private var opened: Long? = null
    private var shared: Pair<String, String>? = null

    private fun show(details: Details, share: Boolean = false) = compose.setContent {
        FernseherTheme {
            Box(Modifier.fillMaxSize().background(StationColors.Background)) {
                ProgrammeContent(
                    cached = null, details = details, names = names, genres = genres, now = TestDataRule.NOW,
                    playState = emptyMap(), onBack = {}, onRetry = {}, onProgramme = { opened = it },
                    onChannel = { _, _ -> }, onOpen = {}, onPlay = { played = it },
                    onShare = if (share) { text, subject -> shared = text to subject } else null,
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun theProgrammeIsSharedAsALineAndItsWebsiteLink() {
        show(Details.Loaded(detail), share = true)
        compose.onNodeWithTag(ProgrammeTags.SHARE)
            .assert(hasContentDescription("Ein Fernsehfilm teilen"))
            .performClick()
        val (text, subject) = shared!!
        assertEquals("Ein Fernsehfilm", subject)
        val (line, link) = text.lines()
        assertTrue(line, line.startsWith("Ein Fernsehfilm · ") && line.endsWith(" 12:10 · ZDF"))
        assertEquals("https://televisor.networkxxiii.de/event/3", link)
    }

    @Test
    @Config(qualifiers = "de")
    fun playAndOtherAirings() {
        show(Details.Loaded(detail))
        compose.onNodeWithTag(ProgrammeTags.SCREEN).performScrollToNode(hasTestTag(ProgrammeTags.play(501)))
        compose.onNodeWithTag(ProgrammeTags.play(501)).performClick()
        assertEquals(501L, played)
        // Without streams there is nothing to play, only the Mediathek page.
        compose.onNodeWithTag(ProgrammeTags.SCREEN).performScrollToNode(hasTestTag(ProgrammeTags.open(502)))
        compose.onAllNodes(hasTestTag(ProgrammeTags.play(502))).assertCountEquals(0)
        compose.onNodeWithText("Von einer anderen Ausstrahlung derselben Sendung.").assertExists()
        compose.onNodeWithTag(ProgrammeTags.SCREEN).performScrollToNode(hasTestTag(ProgrammeTags.airing(78)))
        compose.onNodeWithTag(ProgrammeTags.airing(78)).assertTextContains("+1").performClick()
        assertEquals(78L, opened)
    }

    @Test
    @Config(qualifiers = "de")
    fun afterMidnightTheDateIsTheCalendarDay() {
        // 00:30 on Thursday belongs to Wednesday's broadcast day; the website still writes Thursday.
        val night = TestFixtures.at("00:30").plusSeconds(86_400)
        show(Details.Loaded(detail.copy(start = night, end = night.plusSeconds(3600), removed = night.plusSeconds(6000))))
        compose.onNodeWithTag(ProgrammeTags.CHANNEL).assertTextContains("DO 10.12.", substring = true)
        compose.onNodeWithText("Do 10.12. 02:10", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "de")
    fun theNewestTenEarlierAiringsAsOnTheWebsite() {
        val earlier = (1..12).map { k ->
            val t = TestFixtures.at("20:15").minusSeconds(k * 86_400L)
            ApiAiring(t, t.plusSeconds(5400), listOf(900L + k), listOf("zdf"))
        }
        show(Details.Loaded(detail.copy(earlierAirings = earlier)))
        compose.onNodeWithTag(ProgrammeTags.SCREEN).performScrollToNode(hasTestTag(ProgrammeTags.EARLIER))
        compose.onAllNodes(hasTestTag(ProgrammeTags.airing(910))).assertCountEquals(1)
        compose.onAllNodes(hasTestTag(ProgrammeTags.airing(911))).assertCountEquals(0)
        compose.onNodeWithText("Die neuesten 10 von 12 sind aufgeführt.").assertExists()
    }

    @Test
    @Config(qualifiers = "de")
    fun aRemovedProgrammeSaysSo() {
        show(Details.Loaded(detail.copy(removed = TestFixtures.at("11:30"))))
        compose.onNodeWithText("aus den Programmdaten entfernt", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshot() {
        show(Details.Loaded(detail))
        compose.onRoot().captureRoboImage("src/test/screenshots/programme.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotMediathekSmallestWidth() {
        show(Details.Loaded(detail))
        compose.onNodeWithTag(ProgrammeTags.SCREEN).performScrollToNode(hasTestTag(ProgrammeTags.MEDIA))
        compose.onRoot().captureRoboImage("src/test/screenshots/programme-mediathek-320dp.png", roborazziOptions = options)
    }
}
