package de.networkxxiii.fernseher.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationCheckbox
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi

object WidgetSetupTags {
    const val SCREEN = "widget_setup"
    const val DONE = "widget_setup_done"
    fun channel(key: String) = "widget_setup_channel_$key"
}

/**
 * Which channels a "now and next" widget shows: chosen from the line-up, in its order, up to
 * [NowWidgetModel.MAX_ROWS]. Opened when the widget is placed (before Android 12) or from the
 * widget's settings. Nothing chosen: the first channels of the line-up.
 */
class NowWidgetSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Leaving without "Done" doesn't place a new widget (before Android 12).
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        // Only for this app's own widgets: the activity is open to the launcher, so to other apps too.
        val ours = ComponentName(this, NowWidgetProvider::class.java)
        if (AppWidgetManager.getInstance(this)?.getAppWidgetInfo(id)?.provider != ours) {
            finish()
            return
        }
        val data = FernseherData.get(this)
        val initial = Widgets.chosen(this, id)
        enableEdgeToEdge()
        setContent {
            FernseherTheme {
                val lineup by data.lineup.collectAsStateWithLifecycle(null)
                WidgetSetupContent(lineup, initial) { keys ->
                    Widgets.choose(this, id, keys)
                    Widgets.update(this)
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            }
        }
    }
}

@Composable
fun WidgetSetupContent(lineup: List<LineupEntry>?, initial: List<String>, onDone: (List<String>) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(initial.toSet()) }
    val max = NowWidgetModel.MAX_ROWS
    Column(
        Modifier
            .fillMaxSize()
            .background(StationColors.Background)
            .safeDrawingPadding()
            .testTag(WidgetSetupTags.SCREEN),
    ) {
        Column(Modifier.padding(Spacing.L), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            Text(
                stringResource(R.string.widget_now_name).uppercaseForUi(),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.widget_setup_note, max), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
        }
        val entries = remember(lineup) { lineup.orEmpty() }
        // Channels since hidden in the line-up don't count against the limit.
        val keys = remember(entries) { entries.map { it.key }.toSet() }
        val counted = chosen.count { it in keys }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(entries, key = { it.key }) { e ->
                val on = e.key in chosen
                val enabled = on || counted < max
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.L),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Text(e.number.toString(), style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.widthIn(min = 24.dp))
                    Text(
                        e.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) StationColors.Text else StationColors.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    StationCheckbox(
                        checked = on,
                        onCheckedChange = { if (it && enabled) chosen = chosen + e.key else if (!it) chosen = chosen - e.key },
                        label = stringResource(R.string.widget_setup_channel, e.name),
                        modifier = Modifier.testTag(WidgetSetupTags.channel(e.key)),
                    )
                }
            }
        }
        StationButton(
            stringResource(R.string.widget_setup_done),
            // In the line-up's order, which is also the order the widget shows them in.
            { onDone(entries.map { it.key }.filter { it in chosen }) },
            Modifier.padding(Spacing.L).testTag(WidgetSetupTags.DONE),
            // Not before the line-up is read: "Done" on an empty list would forget the choice.
            enabled = lineup != null,
        )
    }
}
