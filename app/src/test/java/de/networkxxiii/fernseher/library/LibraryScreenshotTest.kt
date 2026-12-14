package de.networkxxiii.fernseher.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.api.ApiClipList
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.api.ApiEventDetail
import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.programme.Details
import de.networkxxiii.fernseher.programme.MediaDownloads
import de.networkxxiii.fernseher.programme.ProgrammeContent
import de.networkxxiii.fernseher.programme.ProgrammeTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How the downloads, clips and the editor look (M8.5): the station's colours, readings in green, warnings in amber. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))
    private val now = TestDataRule.NOW

    private val downloads = ApiJson.decodeFromString(ApiDownloadList.serializer(), LibraryTest.DOWNLOADS).let { list ->
        list.copy(
            downloads = list.downloads + ApiDownload(
                id = 10, media = 79, event = 5, title = "Terra X: Die Alpen", sender = "ZDF", quality = "normal",
                status = ApiDownload.RUNNING, bytesDone = 400L * 1024 * 1024, bytesTotal = 1000L * 1024 * 1024,
                created = now.minusSeconds(600),
            ),
            free = 120 * LibraryTest.GB,
        )
    }
    private val clips = ApiJson.decodeFromString(ApiClipList.serializer(), LibraryTest.CLIPS).let { list ->
        list.copy(
            clips = list.clips.map { it.copy(created = now.minusSeconds(3600)) } + ApiClip(
                id = 33, title = "Terra X: Die Alpen", sender = "ZDF", segments = listOf(listOf(5.0, 65.0)),
                status = ApiDownload.DONE, sendStatus = "failed", sendProblem = "Catbird hat die Datei abgelehnt.",
                files = listOf(), created = now.minusSeconds(7200),
            ),
        )
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        FernseherTheme { Box(Modifier.fillMaxSize().background(StationColors.Background)) { content() } }
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)

    @Composable
    private fun Downloads() = DownloadsContent(
        Shelf.Ready(downloads), now, problem = null, busy = emptySet(),
        onBack = {}, onProgramme = {}, onCut = {}, onClips = {}, onPlay = {}, onSave = {}, onRetry = {}, onDelete = {},
    )

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun downloads() {
        show { Downloads() }
        capture("library-downloads")
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun downloadsAtTheSmallestWidth() {
        show { Downloads() }
        capture("library-downloads-320dp")
    }

    @Test
    @Config(qualifiers = "en-w411dp-h891dp-xhdpi")
    fun clips() {
        show {
            ClipsContent(
                Shelf.Ready(clips), now, problem = null, busy = emptySet(),
                onBack = {}, onProgramme = {}, onDownloads = {}, onPlay = { _, _ -> }, onSave = { _, _ -> }, onSend = {}, onRetry = {}, onDelete = {}, onCatbird = {},
            )
        }
        capture("library-clips")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun nothingYet() {
        show {
            DownloadsContent(
                Shelf.Ready(ApiDownloadList(quota = 50 * LibraryTest.GB)), now, problem = null, busy = emptySet(),
                onBack = {}, onProgramme = {}, onCut = {}, onClips = {}, onPlay = {}, onSave = {}, onRetry = {}, onDelete = {},
            )
        }
        capture("library-downloads-empty")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun notAllowed() {
        // The grant taken away while the page was open: a plain note, no warning.
        show {
            DownloadsContent(
                Shelf.NotAllowed, now, problem = null, busy = emptySet(),
                onBack = {}, onProgramme = {}, onCut = {}, onClips = {}, onPlay = {}, onSave = {}, onRetry = {}, onDelete = {},
            )
        }
        capture("library-downloads-not-allowed")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun editor() {
        show {
            EditorContent(
                film = Film.Ready(downloads.downloads.first(), "https://example.org/f.mp4"),
                player = null,
                rows = listOf(PartRow("45:10", "46:20"), PartRow("1:02:00", "")),
                joined = false, kind = ApiClip.VIDEO, canSend = true,
                problem = EditorProblem.Incomplete, cutting = false,
                onBack = {}, onRetry = {}, onRow = { _, _ -> }, onAdd = {}, onRemove = {}, onJoined = {}, onKind = {}, onCut = {},
            )
        }
        capture("library-editor")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1400dp-xhdpi")
    fun theProgrammePageOffersTheDownload() {
        val detail = ApiJson.decodeFromString(ApiEventDetail.serializer(), LibraryTest.EVENT)
        val done = downloads.downloads.first().copy(media = 76)
        show {
            ProgrammeContent(
                cached = null, details = Details.Loaded(detail), names = mapOf("zdf" to "ZDF"), genres = emptyMap(), now = now,
                playState = emptyMap(), onBack = {}, onRetry = {}, onProgramme = {}, onChannel = { _, _ -> }, onOpen = {}, onPlay = {},
                downloads = MediaDownloads(
                    signedIn = true, have = mapOf(76L to listOf(done)), busy = emptySet(), problem = null,
                    onStart = { _, _ -> }, onPlay = {}, onSave = {}, onList = {},
                ),
            )
        }
        compose.onNodeWithTag(ProgrammeTags.download(77)).performScrollTo()
        capture("library-programme")
    }
}
