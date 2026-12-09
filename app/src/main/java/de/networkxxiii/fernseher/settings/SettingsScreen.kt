package de.networkxxiii.fernseher.settings

import android.app.Application
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Channel
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Lineup
import de.networkxxiii.fernseher.core.data.LineupRow
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.GenreChip
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.GenreFilter
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationCheckbox
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.hairlineBelow
import de.networkxxiii.fernseher.shell.DataSection
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object SettingsTags {
    val SCREEN = Tab.Settings.screenTag
    const val SHOW_ALL_GENRES = "settings_show_all_genres"
    const val RESET_LINEUP = "settings_reset_lineup"
    fun hide(code: String) = "settings_hide_$code"
    fun channel(key: String) = "settings_channel_$key"
    fun show(key: String) = "settings_show_$key"
    fun up(key: String) = "settings_up_$key"
    fun down(key: String) = "settings_down_$key"
    fun variant(slug: String) = "settings_variant_$slug"
}

/** The line-up and hidden genres; every change is stored at once and shows in all views. */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val settings = data.settings

    val rows: StateFlow<List<LineupRow>?> = data.lineupRows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val channels: StateFlow<List<Channel>> = data.guide.channels.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hidden: StateFlow<Set<String>> = settings.hiddenGenres

    /** Whether the line-up differs from the default (the empty spec). */
    val custom: StateFlow<Boolean> = settings.lineupSpec.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.lineupSpec.value.isNotEmpty())

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun update(rows: List<LineupRow>) = settings.setLineup(Lineup.specOf(channels.value, rows))

    fun resetLineup() = settings.setLineup("")

    fun hide(code: String, on: Boolean) = settings.setHiddenGenres(if (on) hidden.value + code else hidden.value - code)

    fun showAllGenres() = settings.setHiddenGenres(emptySet())
}

@Composable
fun SettingsScreen(status: DataStatus?, now: Instant, onSync: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    SettingsContent(
        rows, channels, genres, hidden, custom, status, now,
        onRows = vm::update, onResetLineup = vm::resetLineup, onHide = vm::hide, onShowAllGenres = vm::showAllGenres, onSync = onSync,
    )
}

/** The website's "Channels and genres" page, then what the device holds and where the app comes from. */
@Composable
fun SettingsContent(
    rows: List<LineupRow>?,
    channels: List<Channel>,
    genres: List<Genre>,
    hidden: Set<String>,
    custom: Boolean,
    status: DataStatus?,
    now: Instant,
    onRows: (List<LineupRow>) -> Unit,
    onResetLineup: () -> Unit,
    onHide: (String, Boolean) -> Unit,
    onShowAllGenres: () -> Unit,
    onSync: () -> Unit,
) {
    val names = remember(channels) { channels.associate { it.key to it.name } }
    val shownNumbers = remember(rows) {
        var n = 0
        rows.orEmpty().associate { r -> r.entry.key to if (r.hidden) null else ++n }
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .testTag(SettingsTags.SCREEN),
    ) {
        item(key = "head") {
            Column(
                Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.M),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                Text(stringResource(R.string.app_name).uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted)
                Text(
                    stringResource(R.string.tab_settings).uppercaseForUi(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.settings_lead), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            }
        }
        item(key = "genres") {
            Column(
                Modifier.padding(horizontal = Spacing.L, vertical = Spacing.M),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                SectionHeading(stringResource(R.string.settings_hide_genres))
                Text(stringResource(R.string.settings_hide_genres_note), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    genres.filter { it.filter }.forEach { g ->
                        GenreChip(
                            g.label, GenreColors.colorFromHex(g.colour), g.code in hidden, GenreFilter.Hide,
                            onToggle = { onHide(g.code, it) },
                            modifier = Modifier.testTag(SettingsTags.hide(g.code)),
                        )
                    }
                }
                if (hidden.isNotEmpty()) {
                    StationButton(
                        stringResource(R.string.settings_show_all_genres), onShowAllGenres,
                        Modifier.testTag(SettingsTags.SHOW_ALL_GENRES), kind = ButtonKind.Ghost,
                    )
                }
            }
        }
        item(key = "channels-head") {
            Column(Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.L, bottom = Spacing.S)) {
                SectionHeading(stringResource(R.string.settings_channels))
            }
        }
        val list = rows.orEmpty()
        items(list, key = { it.entry.key }) { row ->
            val i = list.indexOf(row)
            ChannelRow(
                row, names[row.entry.key] ?: row.entry.name, shownNumbers[row.entry.key],
                first = i == 0, last = i == list.lastIndex,
                onShow = { onRows(Lineup.show(list, row.entry.key, it)) },
                onMove = { up -> onRows(Lineup.move(list, row.entry.key, up)) },
                onVariant = { slug -> onRows(Lineup.useVariant(list, row.entry.key, slug)) },
            )
        }
        if (custom) {
            item(key = "reset") {
                StationButton(
                    stringResource(R.string.settings_reset_lineup), onResetLineup,
                    Modifier
                        .padding(horizontal = Spacing.L, vertical = Spacing.S)
                        .testTag(SettingsTags.RESET_LINEUP),
                    kind = ButtonKind.Ghost,
                )
            }
        }
        item(key = "data") {
            Column(
                Modifier.padding(horizontal = Spacing.L, vertical = Spacing.Xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.M),
            ) {
                DataSection(status, now, onSync = onSync)
                Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Spacing.L))
                Text(stringResource(R.string.network_name), style = MonoSmall, color = StationColors.TextMuted)
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(text.uppercaseForUi(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** One channel (the website's `.channel-table` row): number, name, regional variants, shown, order. */
@Composable
private fun ChannelRow(
    row: LineupRow,
    name: String,
    number: Int?,
    first: Boolean,
    last: Boolean,
    onShow: (Boolean) -> Unit,
    onMove: (Boolean) -> Unit,
    onVariant: (String) -> Unit,
) {
    val e = row.entry
    Row(
        Modifier
            .fillMaxWidth()
            .hairlineBelow()
            .testTag(SettingsTags.channel(e.key))
            .padding(start = Spacing.L, end = Spacing.S, top = Spacing.Xs, bottom = Spacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Text(
            number?.let { String.format(java.util.Locale.ROOT, "%02d", it) } ?: "–",
            style = MonoSmall,
            color = StationColors.TextMuted,
            modifier = Modifier.widthIn(min = 22.dp),
        )
        Column(
            Modifier
                .weight(1f)
                .alpha(if (row.hidden) 0.6f else 1f),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (e.variants.size > 1) {
                val label = stringResource(R.string.settings_variant, name)
                val chosen = stringResource(R.string.settings_variant_chosen)
                FlowRow(
                    Modifier.semantics { contentDescription = label },
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                ) {
                    // A stable order (the website sorts them by slug), whichever is in use.
                    e.variants.sortedBy { it.slug }.forEach { v ->
                        val on = v.slug == e.slug
                        InfoChip(
                            v.name,
                            Modifier
                                .clickable(enabled = !on, role = Role.RadioButton) { onVariant(v.slug) }
                                .semantics { if (on) stateDescription = chosen }
                                .testTag(SettingsTags.variant(v.slug)),
                            tone = if (on) ChipTone.Steel else ChipTone.Plain,
                        )
                    }
                }
            }
        }
        StationCheckbox(
            checked = !row.hidden,
            onCheckedChange = onShow,
            label = stringResource(R.string.settings_show, name),
            modifier = Modifier.testTag(SettingsTags.show(e.key)),
        )
        OrderButton("▲", stringResource(R.string.settings_up, name), enabled = !first, Modifier.testTag(SettingsTags.up(e.key))) { onMove(true) }
        OrderButton("▼", stringResource(R.string.settings_down, name), enabled = !last, Modifier.testTag(SettingsTags.down(e.key))) { onMove(false) }
    }
}

/** A small square button (`.btn.sm.secondary`) with a 48 dp touch target. */
@Composable
private fun OrderButton(symbol: String, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(Spacing.Touch)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .border(1.dp, StationColors.Line)
                .alpha(if (enabled) 1f else 0.35f),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, style = MaterialTheme.typography.bodySmall, color = if (enabled) StationColors.Steel else StationColors.TextMuted)
        }
    }
}
