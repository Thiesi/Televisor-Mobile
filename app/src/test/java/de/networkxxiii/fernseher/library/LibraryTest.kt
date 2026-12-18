package de.networkxxiii.fernseher.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.account.AccountTags
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.programme.ProgrammeTags
import de.networkxxiii.fernseher.shell.Tab
import java.util.Collections
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Downloads to Televisor and clips (M8.5), signed in, against a fake of the account's library endpoints. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class LibraryTest {
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var downloads = DOWNLOADS
    @Volatile private var mediaDownloads = """{"downloads":[],"used":0,"quota":0}"""
    @Volatile private var down = false
    @Volatile private var noGrant = false
    @Volatile private var cutAnswer: MockResponse = MockResponse(code = 201, body = """{"id":40,"status":"queued"}""")

    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, token = "tok") {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val query = request.url.query?.let { "?$it" }.orEmpty()
                val body = request.body?.utf8().orEmpty()
                calls += "${request.method} $path$query" + if (body.isNotEmpty() && body != "{}") " $body" else ""
                fun ok(json: String, code: Int = 200) = MockResponse(code = code, body = json)
                return when {
                    path == "/api/v1/events/3" -> ok(EVENT)
                    // The grant taken away on the station's side: refused, and the account says so.
                    path == "/api/v1/me" -> ok("""{"user":{"name":"Ada","email":"ada@example.org"},"downloads":${!noGrant}}""")
                    noGrant && (path.startsWith("/api/v1/me/downloads") || path.startsWith("/api/v1/me/clips")) -> MockResponse(
                        code = 403,
                        body = """{"error":{"status":403,"message":"Downloads and clips need an extra grant, which the station gives by hand.","code":"no_downloads"}}""",
                    )
                    down && path == "/api/v1/me/downloads" -> MockResponse(code = 503, body = "<html>Service Unavailable</html>")
                    path == "/api/v1/me/downloads" && request.method == "GET" ->
                        ok(if (request.url.queryParameter("media") != null) mediaDownloads else downloads)
                    path == "/api/v1/me/downloads" && request.method == "POST" -> {
                        mediaDownloads = """{"downloads":[{"id":9,"media":77,"title":"Ein Fernsehfilm","quality":"normal","status":"queued"}],"used":0,"quota":0}"""
                        ok("""{"id":9,"media":77,"status":"queued","quality":"normal"}""", 201)
                    }
                    path.endsWith("/link") -> ok("""{"url":"https://televisor.networkxxiii.de/api/v1/files/d/7?t=1&e=2&s=x","expires":"2026-12-10T00:00:00Z"}""")
                    path == "/api/v1/me/downloads/8" && request.method == "DELETE" -> MockResponse(code = 204)
                    path == "/api/v1/me/downloads/7/clips" -> cutAnswer
                    path == "/api/v1/me/clips" -> ok(CLIPS)
                    path == "/api/v1/me/clips/30/send" -> ok("""{"id":30,"status":"done","send_status":"queued"}""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() = server.close()

    private fun waitFor(timeout: Long = 15_000, check: () -> Boolean) = compose.waitUntil(timeout) {
        shadowOf(Looper.getMainLooper()).idle()
        check()
    }

    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForTag(tag: String) = waitFor { shown(tag) }

    private fun click(tag: String) {
        waitForTag(tag)
        val node = compose.onNodeWithTag(tag)
        // Inside a list or a scrolling page it scrolls into view first; the navigation doesn't scroll.
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun toDownloads() {
        click(Tab.Settings.navTag)
        click(AccountTags.DOWNLOADS)
        waitForTag(LibraryTags.download(7))
    }

    @Test
    fun theDownloadsPageListsTheFilmsAndHandsThemToAPlayer() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            // The storage as a reading, the failed download with its reason.
            compose.onNodeWithTag(LibraryTags.STORAGE).assertExists()
            assertTrue(compose.onAllNodes(hasText("Speicher: 1,4 GB / 50,0 GB", substring = true)).fetchSemanticsNodes().isNotEmpty())
            assertTrue(compose.onAllNodes(hasText("Die Mediathek hat abgelehnt.")).fetchSemanticsNodes().isNotEmpty())
            assertTrue(calls.toString(), calls.contains("GET /api/v1/me/downloads?lang=de"))

            click(LibraryTags.play(7))
            waitFor { calls.contains("POST /api/v1/me/downloads/7/link?lang=de") }
            val played = waitForActivity()
            assertEquals(Intent.ACTION_VIEW, played.action)
            assertEquals("video/mp4", played.type)
            assertEquals("/api/v1/files/d/7", played.data?.path)

            click(LibraryTags.delete(8))
            waitFor { calls.contains("DELETE /api/v1/me/downloads/8?lang=de") }
        }
    }

    @Test
    fun savingAFilmGoesToTheDownloadManager() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            click(LibraryTags.save(7))
            waitFor { calls.contains("POST /api/v1/me/downloads/7/link?lang=de&save=1") }
            waitFor { ShadowToast.getTextOfLatestToast()?.contains("Benachrichtigungen") == true }
        }
    }

    @Test
    fun aFilmIsDownloadedToTelevisorFromTheProgrammePage() {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de/event/3")).setClass(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(link).use {
            waitForTag(ProgrammeTags.download(77))
            // The button may come from an earlier answer: wait for the page's own question about its media.
            waitFor { calls.any { it.startsWith("GET /api/v1/me/downloads?lang=de&media=76%2C77") || it.startsWith("GET /api/v1/me/downloads?lang=de&media=76,77") } }
            // Only a stream: nothing to download for 76.
            assertTrue(!shown(ProgrammeTags.download(76)))
            click(ProgrammeTags.quality(77, "normal"))
            click(ProgrammeTags.download(77))
            waitFor { calls.any { it == """POST /api/v1/me/downloads?lang=de {"media":77,"quality":"normal","event":3}""" } }
            // The list looks again at once: the download is under way.
            waitForTag(ProgrammeTags.downloading(77))
            click(ProgrammeTags.downloading(77))
            waitForTag(LibraryTags.DOWNLOADS)
        }
    }

    @Test
    fun clipsAreSentToCatbirdAndPlayed() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            click(LibraryTags.TO_CLIPS)
            waitForTag(LibraryTags.clip(30))
            // Sound only is never offered to Catbird; a sent clip opens there.
            assertTrue(!shown(LibraryTags.clipSend(31)))
            waitForTag(LibraryTags.catbird(32))
            click(LibraryTags.clipSend(30))
            waitFor { calls.contains("POST /api/v1/me/clips/30/send?lang=de") }
            click(LibraryTags.clipPlay(31, 1))
            waitFor { calls.contains("POST /api/v1/me/clips/31/files/1/link?lang=de") }
            assertEquals("audio/mp4", waitForActivity().type)
        }
    }

    @Test
    fun theEditorCutsTheTypedPartsInOrder() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            click(LibraryTags.cut(7))
            waitForTag(EditorTags.start(0))
            compose.onNodeWithTag(EditorTags.start(0)).performTextReplacement("1:00")
            compose.onNodeWithTag(EditorTags.end(0)).performTextReplacement("2:00")
            click(EditorTags.ADD)
            compose.onNodeWithTag(EditorTags.start(1)).performTextReplacement("0:10,5")
            compose.onNodeWithTag(EditorTags.end(1)).performTextReplacement("20")
            click(EditorTags.JOINED)
            click(EditorTags.AUDIO)
            click(EditorTags.CUT)
            waitFor {
                calls.contains("""POST /api/v1/me/downloads/7/clips?lang=de {"segments":[[10.5,20.0],[60.0,120.0]],"joined":true,"kind":"audio"}""")
            }
            // On to the clips, where the new one is being cut.
            waitForTag(LibraryTags.CLIPS)
            // Back to the downloads from there, and Back again: Settings, not the downloads twice.
            click(LibraryTags.TO_DOWNLOADS)
            waitForTag(LibraryTags.DOWNLOADS)
            it.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }
            waitForTag(AccountTags.DOWNLOADS)
            assertTrue(!shown(LibraryTags.DOWNLOADS))
        }
    }

    @Test
    fun aListThatCouldNotLoadOffersToTryAgain() {
        down = true
        ActivityScenario.launch(MainActivity::class.java).use {
            click(Tab.Settings.navTag)
            click(AccountTags.DOWNLOADS)
            waitForTag(LibraryTags.RELOAD)
            // The proxy's page says nothing to the person: the app's own sentence instead.
            assertTrue(compose.onAllNodes(hasText("Service Unavailable", substring = true)).fetchSemanticsNodes().isEmpty())
            down = false
            click(LibraryTags.RELOAD)
            waitForTag(LibraryTags.download(7))
        }
    }

    @Test
    fun theEditorSaysWhatIsWrongWithTheParts() {
        cutAnswer = MockResponse(
            code = 422,
            body = """{"error":{"status":422,"message":"Die Teile 1:00–2:00 und 1:30–3:00 überschneiden sich.","code":"overlap"}}""",
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            click(LibraryTags.cut(7))
            waitForTag(EditorTags.start(0))
            // Nothing marked yet.
            click(EditorTags.CUT)
            waitFor { compose.onAllNodes(hasText("Markiere mindestens einen Teil, der bleiben soll.")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag(EditorTags.start(0)).performTextReplacement("45:60")
            compose.onNodeWithTag(EditorTags.end(0)).performTextReplacement("46:00")
            click(EditorTags.CUT)
            waitFor { compose.onAllNodes(hasText("„45:60“ ist keine Zeit.", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag(EditorTags.start(0)).performTextReplacement("1:00")
            compose.onNodeWithTag(EditorTags.end(0)).performTextReplacement("")
            click(EditorTags.CUT)
            waitFor { compose.onAllNodes(hasText("Jeder Teil braucht einen Anfang und ein Ende.")).fetchSemanticsNodes().isNotEmpty() }
            // What only the server can tell, in its own words.
            compose.onNodeWithTag(EditorTags.end(0)).performTextReplacement("2:00")
            click(EditorTags.CUT)
            waitFor { compose.onAllNodes(hasText("Die Teile 1:00–2:00 und 1:30–3:00 überschneiden sich.")).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(shown(EditorTags.SCREEN))
        }
    }

    @Test
    fun aDownloadThatIsNotDoneHasNoEditor() {
        downloads = DOWNLOADS.replace(""""id":7,"media":77,"event":3,"title":"Ein Fernsehfilm","sender":"ZDF","quality":"hd","duration_s":5400,"status":"done"""",
            """"id":7,"media":77,"event":3,"title":"Ein Fernsehfilm","sender":"ZDF","quality":"hd","duration_s":5400,"status":"running"""")
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            // Running: no play, cut or save, but a stop; and the page says it looks again.
            assertTrue(!shown(LibraryTags.cut(7)) && !shown(LibraryTags.play(7)))
            waitForTag(LibraryTags.REFRESH)
        }
    }

    @Test
    fun withoutTheGrantNothingOfDownloadsIsOfferedOrAsked() {
        noGrant = true
        FernseherData.get(app).accountSync.setDownloads(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            click(Tab.Settings.navTag)
            waitForTag(AccountTags.SIGN_OUT)
            assertTrue(!shown(AccountTags.DOWNLOADS) && !shown(AccountTags.CLIPS))
        }
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de/event/3")).setClass(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(link).use {
            waitForTag(ProgrammeTags.MEDIA)
            shadowOf(Looper.getMainLooper()).idle()
            // Neither the download nor the sign-in note (signed in already).
            assertTrue(!shown(ProgrammeTags.download(77)) && !shown(ProgrammeTags.SIGN_IN_FOR_DOWNLOADS))
        }
        assertTrue(calls.toString(), calls.none { it.contains("/me/downloads") || it.contains("/me/clips") })
    }

    @Test
    fun theGrantTakenAwayWhileThePageIsOpenTakesItQuietly() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            noGrant = true
            click(LibraryTags.delete(8))
            // No warning: the page says the account hasn't got them, and the account is read again.
            waitForTag(LibraryTags.NOT_ALLOWED)
            assertTrue(!shown(LibraryTags.PROBLEM) && !shown(LibraryTags.download(7)))
            waitFor { calls.contains("GET /api/v1/me") }
            Assert.assertFalse(FernseherData.get(app).library.allowed.value)
            // Back in the settings, the way there is gone.
            it.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }
            waitForTag(AccountTags.SIGN_OUT)
            assertTrue(!shown(AccountTags.DOWNLOADS))
        }
    }

    @Test
    fun theGrantTakenAwayWhileTheEditorIsOpenStopsTheFilm() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toDownloads()
            click(LibraryTags.cut(7))
            waitForTag(EditorTags.start(0))
            noGrant = true
            compose.onNodeWithTag(EditorTags.start(0)).performTextReplacement("1:00")
            compose.onNodeWithTag(EditorTags.end(0)).performTextReplacement("2:00")
            click(EditorTags.CUT)
            waitForTag(LibraryTags.NOT_ALLOWED)
            assertTrue(!shown(EditorTags.PLAYER))
        }
    }

    private fun waitForActivity(): Intent {
        var started: Intent? = null
        waitFor {
            started = shadowOf(app).nextStartedActivity
            started != null
        }
        return started!!
    }

    companion object {
        const val GB = 1024L * 1024 * 1024

        val DOWNLOADS = """
            {"downloads":[
              {"id":7,"media":77,"event":3,"title":"Ein Fernsehfilm","sender":"ZDF","quality":"hd","duration_s":5400,"status":"done",
               "bytes_done":${(1.4 * GB).toLong()},"bytes_total":${(1.4 * GB).toLong()},"created":"2026-12-09T08:15:00Z"},
              {"id":8,"media":78,"event":null,"title":"Ein anderer Film","sender":"ARD","quality":"normal","status":"failed",
               "error":"Die Mediathek hat abgelehnt.","created":"2026-12-08T19:00:00Z"}
            ],"used":${(1.4 * GB).toLong()},"quota":${50 * GB},"free":null}
        """.trimIndent()

        val CLIPS = """
            {"clips":[
              {"id":30,"download":7,"media":77,"event":3,"title":"Ein Fernsehfilm","sender":"ZDF","kind":"video","joined":false,
               "segments":[[60.0,120.0]],"status":"done","files":[{"position":1,"segments":[[60.0,120.0]],"bytes":52428800}],"send_status":""},
              {"id":31,"download":7,"title":"Ein Fernsehfilm","kind":"audio","joined":true,
               "segments":[[10.0,20.0],[60.0,70.0]],"status":"done","files":[{"position":1,"segments":[[10.0,20.0],[60.0,70.0]],"bytes":1048576}],"send_status":""},
              {"id":32,"download":7,"title":"Ein Fernsehfilm","kind":"video","segments":[[0.0,30.0]],"status":"done",
               "files":[{"position":1,"segments":[[0.0,30.0]],"bytes":2097152}],"send_status":"sent","catbird_url":"https://example.org/c/32"}
            ],"can_send":true,"catbird":true}
        """.trimIndent()

        val EVENT = """
            {"id":3,"channel":"zdf","start":"${TestFixtures.at("12:10")}","end":"${TestFixtures.at("13:40")}",
             "title":"Ein Fernsehfilm","subtitle":"",
             "media":[{"id":76,"kind":"other","sender":"ZDF","title":"Ein Fernsehfilm (Wiederholung)","streams":[{"quality":"hd","url":"https://example.org/a.m3u8"}],"downloads":[]},
                      {"id":77,"kind":"airing","sender":"ZDF","title":"Ein Fernsehfilm","streams":[{"quality":"hd","url":"https://example.org/film/hd.mp4"}],"downloads":["hd","normal"]}]}
        """.trimIndent()
    }
}
