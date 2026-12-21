package de.networkxxiii.fernseher.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.toColorInt
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.shell.OpenRequest
import de.networkxxiii.fernseher.shell.Tab
import kotlin.math.max

/**
 * The widgets' views for one size (dp): as many rows as fit, in the station's look (its panel,
 * fonts, the red lamp only for what is on air now, genre colours on the edge as in the app).
 */
object WidgetViews {
    private const val FRAME_DP = 42f
    private const val NOW_ROW_DP = 62f
    private const val PICK_ROW_DP = 49f // the ✕ is a 48 dp target, plus the line
    private const val FOOTER_DP = 19f

    /** The app's language ("de" or "en"), as the screens' `uiLanguage()`. */
    fun lang(context: Context): String = context.getString(de.networkxxiii.fernseher.core.ui.R.string.ui_locale)

    /** How many rows of [rowDp] fit into [heightDp] (text grows with the font size); at least one. */
    private fun fit(context: Context, heightDp: Float, rowDp: Float, reserved: Float = 0f): Int {
        val scale = max(1f, context.resources.configuration.fontScale)
        return max(1, ((heightDp - FRAME_DP * scale - reserved) / (rowDp * scale)).toInt())
    }

    /** Upper case in the strings' language, never the system's (as `uppercaseForUi` on the screens). */
    private fun String.upper(context: Context) = uppercase(java.util.Locale.forLanguageTag(lang(context)))

    private fun frame(context: Context, title: String, open: Tab): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_frame).apply {
            setTextViewText(R.id.widget_title, title.upper(context))
            setTextViewText(R.id.widget_brand, context.getString(R.string.app_name).upper(context))
            setOnClickPendingIntent(R.id.widget_head, tab(context, open))
            removeAllViews(R.id.widget_rows)
        }

    private fun RemoteViews.message(text: String) {
        setViewVisibility(R.id.widget_message, View.VISIBLE)
        setTextViewText(R.id.widget_message, text)
    }

    private fun tab(context: Context, tab: Tab): PendingIntent = PendingIntent.getActivity(
        context, tab.ordinal, OpenRequest.ToTab(tab).intent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun programme(context: Context, id: Long, tag: String): PendingIntent = PendingIntent.getActivity(
        context, (id xor (id ushr 32)).toInt(), OpenRequest.Programme(id).intent(context, tag),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** ✕ on a "my picks" row: takes [pick] out of the planner (here at once, the account after). */
    private fun remove(context: Context, pick: Long): PendingIntent = PendingIntent.getBroadcast(
        context, (pick xor (pick ushr 32)).toInt(),
        Intent(context, PicksWidgetProvider::class.java)
            .setAction(PicksWidgetProvider.ACTION_REMOVE)
            .setData(android.net.Uri.fromParts("pick", pick.toString(), null))
            .putExtra(PicksWidgetProvider.EXTRA_PICK, pick)
            .putExtra(PicksWidgetProvider.EXTRA_TOKEN, PickRemoval.token(context)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Televisor is off for this person: the frame, the break and the owner's [note]; a tap opens the app. */
    fun offAir(context: Context, title: String, open: Tab, note: String?): RemoteViews {
        val views = frame(context, title, open)
        val text = context.getString(de.networkxxiii.fernseher.core.ui.R.string.off_air_text)
        views.message(if (note != null) "$text\n$note" else text)
        views.setOnClickPendingIntent(android.R.id.background, tab(context, open))
        return views
    }

    /** How many channel rows "now and next" shows at [heightDp]. */
    fun nowRows(context: Context, heightDp: Float): Int = fit(context, heightDp, NOW_ROW_DP)

    /** "Now and next" at [widthDp] × [heightDp]. */
    fun now(context: Context, model: NowWidgetModel, widthDp: Float, heightDp: Float): RemoteViews {
        val views = frame(context, context.getString(R.string.tab_now), Tab.Now)
        if (model.rows.isEmpty() || model.rows.all { it.current == null && it.next == null && !it.hiddenNow }) {
            views.message(context.getString(R.string.widget_no_data))
            views.setOnClickPendingIntent(android.R.id.background, tab(context, Tab.Now))
            return views
        }
        for (row in model.rows.take(nowRows(context, heightDp))) {
            val r = RemoteViews(context.packageName, R.layout.widget_now_row)
            val current = row.current
            r.setTextViewText(R.id.row_number, row.channel.number.toString())
            r.setTextViewText(R.id.row_channel, row.channel.name)
            r.setViewVisibility(R.id.row_lamp, if (current != null) View.VISIBLE else View.GONE)
            val edge = current?.genre?.let { model.colours[it] }?.let { runCatching { it.toColorInt() }.getOrNull() }
            r.setInt(R.id.row_edge, "setBackgroundColor", edge ?: Color.TRANSPARENT)
            val described = StringBuilder(row.channel.name)
            if (current != null) {
                r.setTextViewText(R.id.row_title, current.title)
                r.setTextColor(R.id.row_title, TEXT)
                described.append(": ").append(context.getString(R.string.widget_row_now, current.title, Formats.hm(current.end)))
            } else {
                val text = context.getString(if (row.hiddenNow) R.string.now_hidden else R.string.now_gap)
                r.setTextViewText(R.id.row_title, text)
                r.setTextColor(R.id.row_title, MUTED)
                described.append(": ").append(text)
            }
            val next = row.next
            if (next != null) {
                r.setViewVisibility(R.id.row_next, View.VISIBLE)
                r.setTextViewText(R.id.row_next_time, Formats.hm(next.start))
                r.setTextViewText(R.id.row_next_title, next.title)
                described.append("; ").append(context.getString(R.string.widget_row_next, Formats.hm(next.start), next.title))
            } else {
                r.setViewVisibility(R.id.row_next, View.GONE)
            }
            r.setContentDescription(R.id.row, described.toString())
            (current ?: next)?.let { p -> r.setOnClickPendingIntent(R.id.row, programme(context, p.id, "widget-now-${p.id}")) }
            views.addView(R.id.widget_rows, r)
        }
        return views
    }

    /** "My picks" at [widthDp] × [heightDp]. */
    fun picks(context: Context, model: PicksWidgetModel, widthDp: Float, heightDp: Float): RemoteViews {
        val views = frame(context, context.getString(R.string.widget_picks_title), Tab.Planner)
        val toPlanner = tab(context, Tab.Planner)
        when (model.state) {
            PicksWidgetModel.State.NoPicks -> views.message(context.getString(R.string.widget_no_picks))
            PicksWidgetModel.State.Unknown -> views.message(context.getString(R.string.widget_no_plan))
            PicksWidgetModel.State.Ready -> if (model.items.isEmpty()) views.message(context.getString(R.string.widget_nothing_ahead))
        }
        if (model.state != PicksWidgetModel.State.Ready || model.items.isEmpty()) {
            views.setOnClickPendingIntent(android.R.id.background, toPlanner)
        }
        val footer = model.mediathek > 0
        if (footer) {
            views.setViewVisibility(R.id.widget_footer, View.VISIBLE)
            views.setTextViewText(R.id.widget_footer, context.resources.getQuantityString(R.plurals.widget_mediathek, model.mediathek, model.mediathek))
            views.setOnClickPendingIntent(R.id.widget_footer, toPlanner)
        }
        val lang = lang(context)
        val today = Formats.calendarDay(model.now)
        for (item in model.items.take(fit(context, heightDp, PICK_ROW_DP, if (footer) FOOTER_DP else 0f))) {
            val r = RemoteViews(context.packageName, R.layout.widget_pick_row)
            val onAir = item.onAir(model.now)
            val time = if (onAir) {
                context.getString(R.string.widget_on_air_until, Formats.hm(item.end))
            } else {
                val day = Formats.calendarDay(item.start)
                val label = when (day) {
                    today -> context.getString(R.string.widget_today)
                    today.plusDays(1) -> context.getString(R.string.widget_tomorrow)
                    else -> Formats.day(day, lang, today)
                }
                "$label ${Formats.hm(item.start)}"
            }
            val whenText = "$time · ${item.channel}"
            r.setViewVisibility(R.id.row_lamp, if (onAir) View.VISIBLE else View.GONE)
            r.setTextViewText(R.id.row_when, whenText)
            r.setTextViewText(R.id.row_title, item.title)
            r.setContentDescription(R.id.row_text, "$whenText: ${item.title}")
            r.setOnClickPendingIntent(R.id.row_text, programme(context, item.event, "widget-pick-${item.event}"))
            r.setContentDescription(R.id.row_remove, context.getString(R.string.widget_remove, item.title))
            r.setOnClickPendingIntent(R.id.row_remove, remove(context, item.pick))
            views.addView(R.id.widget_rows, r)
        }
        return views
    }

    private val TEXT = "#D4D4D8".toColorInt()
    private val MUTED = "#9696A2".toColorInt()
}
