package de.networkxxiii.fernseher.widgets

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.TestFixtures.at
import de.networkxxiii.fernseher.core.api.ApiAssignment
import de.networkxxiii.fernseher.core.api.ApiPlanOption
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.Programme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home-screen widgets: what they show, when they change, how they look at three sizes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest {
    @get:Rule
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val now = TestDataRule.NOW // 13:00 in Berlin
    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    private fun entry(slug: String, name: String, number: Int) = LineupEntry(slug, slug, name, number)

    private fun programme(id: Long, channel: String, from: String, to: String, title: String, genre: String? = null) =
        Programme(id, channel, at(from), at(to), title, "", "", genre, emptySet(), null, false, null)

    private val lineup = listOf(entry("das-erste", "Das Erste", 1), entry("zdf", "ZDF", 2), entry("arte", "arte", 3))
    private val programmes = listOf(
        programme(1, "das-erste", "12:00", "13:15", "Mittagsmagazin", "news"),
        programme(2, "das-erste", "13:15", "14:00", "Nachrichten am Mittag", "news"),
        programme(3, "zdf", "12:10", "13:40", "Ein Fernsehfilm", "film"),
        programme(4, "zdf", "13:40", "14:00", "Kurznachrichten", "news"),
        programme(5, "arte", "13:25", "14:20", "Die Reise der Wale", "docu"),
    )

    @Test
    fun theChosenChannelsInTheirOrderElseTheLineUp() {
        val chosen = NowWidgetModel.of(now, lineup, programmes, emptySet(), listOf("arte", "das-erste"))
        assertEquals(listOf("arte", "das-erste"), chosen.rows.map { it.channel.slug })
        // Channels no longer in the line-up are left out; with none left, the line-up's first ones.
        val gone = NowWidgetModel.of(now, lineup, programmes, emptySet(), listOf("vanished"))
        assertEquals(listOf("das-erste", "zdf", "arte"), gone.rows.map { it.channel.slug })
    }

    @Test
    fun theNextChangeIsTheNextEndOrStart() {
        val model = NowWidgetModel.of(now, lineup, programmes, emptySet(), emptyList())
        // Das Erste's Mittagsmagazin ends at 13:15; arte (a gap now) starts at 13:25; ZDF's film at 13:40.
        assertEquals(at("13:15"), model.nextChange())
        // A hidden genre leaves the row without "now", and the next programme that isn't hidden follows.
        val hidden = NowWidgetModel.of(now, lineup, programmes, setOf("news"), emptyList())
        assertTrue(hidden.rows[0].hiddenNow)
        assertNull(hidden.rows[0].next)
        // The hidden programme's end still changes the row (to a gap).
        assertEquals(at("13:15"), hidden.nextChange())
        // Only the rows the widget has room for count: ZDF and arte chosen, room for ZDF only.
        val oneRow = NowWidgetModel.of(now, lineup, programmes, emptySet(), listOf("zdf", "arte"))
        assertEquals(at("13:25"), oneRow.nextChange())
        assertEquals(at("13:40"), oneRow.nextChange(shown = 1))
    }

    @Test
    fun atMidnightTomorrowBecomesToday() {
        val late = at("23:00")
        val model = PicksWidgetModel.of(late, ApiPlanResult(listOf(live(11, "Spielfilm", "zdf", "20:15", "21:45").let { a ->
            a.copy(option = a.option!!.copy(start = at("20:15").plusSeconds(86_400), end = at("21:45").plusSeconds(86_400)))
        })), names)
        assertEquals(at("00:00").plusSeconds(86_400), model.nextChange())
    }

    private fun live(event: Long, title: String, channel: String, from: String, to: String, airing: Long = event) = ApiAssignment(
        event, title, reason = "as_selected",
        option = ApiPlanOption("live", at(from), at(to), airing, listOf(channel)),
    )

    private val plan = ApiPlanResult(
        listOf(
            live(7, "Die Reise der Wale", "arte", "13:25", "14:20", airing = 6),
            live(3, "Ein Fernsehfilm", "zdf", "12:10", "13:40"),
            live(9, "Vormittagsprogramm", "das-erste", "11:00", "12:00"), // over
            live(11, "Spielfilm am Abend", "zdf", "20:15", "21:45"),
            ApiAssignment(12, "Doku in der Mediathek", reason = "mediathek", option = ApiPlanOption("mediathek", media = 4)),
            ApiAssignment(13, "Geht nicht", reason = "unplanned"),
        ),
    )

    private val names = mapOf("arte" to "arte", "zdf" to "ZDF", "das-erste" to "Das Erste")

    @Test
    fun picksInTimeOrderWithoutTheEndedOnes() {
        val model = PicksWidgetModel.of(now, plan, names)
        assertEquals(listOf(3L, 6L, 11L), model.items.map { it.event })
        assertEquals("✕ takes out the pick, not the airing", listOf(3L, 7L, 11L), model.items.map { it.pick })
        assertTrue(model.items[0].onAir(now))
        assertEquals("ZDF", model.items[0].channel)
        assertEquals(1, model.mediathek)
        assertEquals(at("13:25"), model.nextChange())
    }

    /** Draws [views] at [widthDp] × [heightDp] on a dark home screen and saves it. */
    private fun shoot(name: String, widthDp: Int, heightDp: Int, views: (Float, Float) -> android.widget.RemoteViews) {
        val density = app.resources.displayMetrics.density
        val home = FrameLayout(app).apply { setBackgroundColor(0xFF2B2D33.toInt()); setPadding(24, 24, 24, 24) }
        val widget = views(widthDp.toFloat(), heightDp.toFloat()).apply(app, home)
        home.addView(widget, FrameLayout.LayoutParams((widthDp * density).toInt(), (heightDp * density).toInt()))
        val w = View.MeasureSpec.makeMeasureSpec((widthDp * density).toInt() + 48, View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec((heightDp * density).toInt() + 48, View.MeasureSpec.EXACTLY)
        home.measure(w, h)
        home.layout(0, 0, home.measuredWidth, home.measuredHeight)
        val bitmap = Bitmap.createBitmap(home.measuredWidth, home.measuredHeight, Bitmap.Config.ARGB_8888)
        home.draw(Canvas(bitmap))
        bitmap.captureRoboImage("src/test/screenshots/widget-$name.png", roborazziOptions = options)
    }

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    @Config(qualifiers = "de-xhdpi")
    fun nowAndNextAtThreeSizes() {
        val model = NowWidgetModel.of(
            now, lineup + entry("kika", "KiKA", 5), programmes + programme(6, "kika", "12:55", "13:20", "Trickfilmzeit", "children"),
            setOf("culture"), emptyList(), mapOf("film" to "#e9609e", "news" to "#918112", "docu" to "#8953ca", "children" to "#49e4fc"),
        )
        shoot("now-small", 300, 110) { w, h -> WidgetViews.now(app, model, w, h) }
        shoot("now-medium", 300, 200) { w, h -> WidgetViews.now(app, model, w, h) }
        shoot("now-tall", 250, 330) { w, h -> WidgetViews.now(app, model, w, h) }
    }

    @Test
    @Config(qualifiers = "de-xhdpi")
    fun myPicksAtThreeSizes() {
        val model = PicksWidgetModel.of(now, plan, names)
        shoot("picks-small", 300, 110) { w, h -> WidgetViews.picks(app, model, w, h) }
        shoot("picks-medium", 300, 200) { w, h -> WidgetViews.picks(app, model, w, h) }
        shoot("picks-tall", 250, 330) { w, h -> WidgetViews.picks(app, model, w, h) }
    }

    /** The pickers' previews in English (res/drawable-en-nodpi). */
    @Test
    @Config(qualifiers = "en-xhdpi")
    fun previewsInEnglish() {
        val model = NowWidgetModel.of(now, lineup, programmes, emptySet(), emptyList(), mapOf("film" to "#e9609e", "news" to "#918112", "docu" to "#8953ca"))
        shoot("now-medium-en", 300, 200) { w, h -> WidgetViews.now(app, model, w, h) }
        shoot("picks-medium-en", 300, 200) { w, h -> WidgetViews.picks(app, PicksWidgetModel.of(now, plan, names), w, h) }
    }

    @Test
    @Config(qualifiers = "en-xhdpi")
    fun emptyStatesSayWhatToDo() {
        val empty = WidgetViews.picks(app, PicksWidgetModel(now, PicksWidgetModel.State.NoPicks), 300f, 200f).apply(app, FrameLayout(app))
        assertTrue(texts(empty).contains(app.getString(R.string.widget_no_picks)))
        val noData = WidgetViews.now(app, NowWidgetModel(now, emptyList()), 300f, 200f).apply(app, FrameLayout(app))
        assertTrue(texts(noData).contains(app.getString(R.string.widget_no_data)))
        assertTrue(texts(noData).contains("NOW"))
    }

    @Test
    @Config(qualifiers = "de")
    fun whileTelevisorIsOffTheWidgetsSaySoAndShowNothingFromTheCache() = runBlocking {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val now = manager.createWidget(NowWidgetProvider::class.java, R.layout.widget_loading)
        val picks = manager.createWidget(PicksWidgetProvider::class.java, R.layout.widget_loading)
        de.networkxxiii.fernseher.core.data.FernseherData.get(app).onAir.seen(
            de.networkxxiii.fernseher.core.api.AirSignal.Refused(
                de.networkxxiii.fernseher.core.api.OffAirException("aus", null, "Gegen 18 Uhr wieder da"),
            ),
        )
        Widgets.draw(app, network = false)
        val off = app.getString(de.networkxxiii.fernseher.core.ui.R.string.off_air_text) + "\nGegen 18 Uhr wieder da"
        for (id in listOf(now, picks)) {
            val shown = texts(manager.getViewFor(id))
            assertTrue(shown.toString(), shown.contains(off))
            assertTrue(shown.toString(), "Ein Fernsehfilm mit einem recht langen Titel über zwei Zeilen" !in shown)
        }
        // No next drawing: the widgets are drawn again when Televisor answers.
        assertNull(shadowOf(app.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
        Unit
    }

    @Test
    @Config(qualifiers = "de")
    fun aPlacedWidgetIsDrawnFromTheCacheAndWaitsForTheNextBoundary() = runBlocking {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val id = manager.createWidget(NowWidgetProvider::class.java, R.layout.widget_loading)
        AppWidgetManager.getInstance(app).updateAppWidgetOptions(
            id,
            android.os.Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
            },
        )
        Widgets.choose(app, id, listOf("zdf", "arte"))
        Widgets.draw(app, network = false)
        val shown = texts(manager.getViewFor(id))
        assertTrue(shown.toString(), shown.contains("Ein Fernsehfilm mit einem recht langen Titel über zwei Zeilen"))
        assertTrue(shown.toString(), shown.contains("Vulkane der Welt"))
        assertTrue(shown.toString(), "Das Erste" !in shown)
        // The next drawing: just after ZDF's film or arte's programme ends (13:25), without waking the phone.
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).nextScheduledAlarm!!
        assertEquals(AlarmManager.RTC, alarm.type)
        assertEquals(at("13:25").toEpochMilli() + 1_000, alarm.triggerAtTime)
        Unit
    }

    @Test
    @Config(qualifiers = "de")
    fun onAndroid12TheLauncherGetsAViewForEachSize() = runBlocking {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val id = manager.createWidget(PicksWidgetProvider::class.java, R.layout.widget_loading)
        AppWidgetManager.getInstance(app).updateAppWidgetOptions(
            id,
            android.os.Bundle().apply {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(android.util.SizeF(300f, 110f), android.util.SizeF(400f, 90f)))
            },
        )
        Widgets.draw(app, network = false)
        // Nothing picked: the message, in whichever size the launcher shows.
        assertTrue(texts(manager.getViewFor(id)).contains(app.getString(R.string.widget_no_picks)))
        Unit
    }

    @Test
    fun aWidgetHeadingOpensItsTab() {
        val intent = de.networkxxiii.fernseher.shell.OpenRequest.ToTab(de.networkxxiii.fernseher.shell.Tab.Planner).intent(app)
        assertEquals(
            de.networkxxiii.fernseher.shell.OpenRequest.ToTab(de.networkxxiii.fernseher.shell.Tab.Planner),
            de.networkxxiii.fernseher.shell.OpenRequest.from(app, intent),
        )
    }

    @Test
    fun theCrossOnAPickTakesItOutOnlyWhenTheAppSentIt() {
        val settings = de.networkxxiii.fernseher.core.data.FernseherData.get(app).settings
        val planner = de.networkxxiii.fernseher.core.data.FernseherData.get(app).planner
        planner.setPicked(3, true)
        planner.setPicked(7, true)
        fun cross(pick: Long, token: String?) = android.content.Intent(app, PicksWidgetProvider::class.java)
            .setAction(PicksWidgetProvider.ACTION_REMOVE)
            .putExtra(PicksWidgetProvider.EXTRA_PICK, pick)
            .apply { token?.let { putExtra(PicksWidgetProvider.EXTRA_TOKEN, it) } }
        PicksWidgetProvider().onReceive(app, cross(7, null))
        PicksWidgetProvider().onReceive(app, cross(7, "guessed"))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(2, settings.picks.value.size)
        PicksWidgetProvider().onReceive(app, cross(7, PickRemoval.token(app)))
        val until = System.currentTimeMillis() + 5_000
        while (settings.picks.value.size > 1 && System.currentTimeMillis() < until) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(listOf(de.networkxxiii.fernseher.core.data.Pick(3)), settings.picks.value)
        assertEquals("the same secret each time", PickRemoval.token(app), PickRemoval.token(app))
    }

    @Test
    fun theChoiceIsForgottenWithTheWidget() {
        Widgets.choose(app, 42, listOf("zdf"))
        assertEquals(listOf("zdf"), Widgets.chosen(app, 42))
        Widgets.forget(app, intArrayOf(42))
        assertEquals(emptyList<String>(), Widgets.chosen(app, 42))
    }
}
