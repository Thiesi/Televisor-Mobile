package de.networkxxiii.fernseher.guide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Filters
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.GenreChip
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.GenreFilter
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.StationTextField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The website's genre and text filters for one view. A genre is chosen or left out, never both. */
data class Filter(val chosen: Set<String> = emptySet(), val leftOut: Set<String> = emptySet(), val text: String = "") {
    val words: List<String> get() = Filters.words(text)
    val active: Boolean get() = chosen.isNotEmpty() || leftOut.isNotEmpty() || words.isNotEmpty()

    fun choose(code: String, on: Boolean) = copy(chosen = if (on) chosen + code else chosen - code, leftOut = leftOut - code)
    fun leaveOut(code: String, on: Boolean) = copy(leftOut = if (on) leftOut + code else leftOut - code, chosen = chosen - code)

    /** Without hidden genres: those can be neither chosen nor left out. */
    fun withoutHidden(hidden: Set<String>) = if (hidden.isEmpty()) this else copy(chosen = chosen - hidden, leftOut = leftOut - hidden)
}

/** The test tags of one view's filter panel. */
class FilterTags(private val prefix: String) {
    val text = "${prefix}_filter_text"
    val leaveOut = "${prefix}_leave_out"
    val allGenres = "${prefix}_all_genres"
    fun choose(code: String) = "${prefix}_choose_$code"
    fun leaveOut(code: String) = "${prefix}_leave_out_$code"
}

/** A view's filter, kept in its saved state under the website's parameter names (g, x, q). */
fun SavedStateHandle.filterFlow(): Flow<Filter> = combine(
    getStateFlow(CHOSEN, ""),
    getStateFlow(LEFT_OUT, ""),
    getStateFlow(TEXT, ""),
) { g, x, q -> Filter(g.toCodes(), x.toCodes(), q) }

fun SavedStateHandle.setFilter(f: Filter) {
    this[CHOSEN] = f.chosen.joinToString(",")
    this[LEFT_OUT] = f.leftOut.joinToString(",")
    this[TEXT] = f.text
}

private fun String.toCodes(): Set<String> = split(',').filter { it.isNotEmpty() }.toSet()

private const val CHOSEN = "g"
private const val LEFT_OUT = "x"
private const val TEXT = "q"

/** The text field, the genre chips and, folded away until used, the genres to leave out. */
@Composable
fun FilterPanel(filter: Filter, genres: List<Genre>, onFilter: (Filter) -> Unit, tags: FilterTags) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        StationTextField(
            value = filter.text,
            onValueChange = { onFilter(filter.copy(text = it)) },
            placeholder = stringResource(R.string.filter_text),
            label = stringResource(R.string.filter_text_label),
            modifier = Modifier.testTag(tags.text),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            genres.forEach { g ->
                GenreChip(
                    g.label, GenreColors.colorFromHex(g.colour), g.code in filter.chosen, GenreFilter.Choose,
                    onToggle = { onFilter(filter.choose(g.code, it)) },
                    modifier = Modifier.testTag(tags.choose(g.code)),
                )
            }
            if (filter.chosen.isNotEmpty()) {
                StationButton(
                    stringResource(R.string.filter_all_genres),
                    onClick = { onFilter(filter.copy(chosen = emptySet())) },
                    Modifier.testTag(tags.allGenres),
                    kind = ButtonKind.Ghost,
                )
            }
        }
        if (filter.chosen.isNotEmpty()) {
            Text(stringResource(R.string.filter_unknown_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        }
        var open by rememberSaveable { mutableStateOf(filter.leftOut.isNotEmpty()) }
        val names = genres.filter { it.code in filter.leftOut }.joinToString(", ") { it.label }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .semantics {
                    // TalkBack announces "expanded" or "collapsed".
                    if (open) collapse { open = false; true } else expand { open = true; true }
                }
                .testTag(tags.leaveOut)
                .padding(vertical = Spacing.M),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        ) {
            Text(if (open) "▾" else "▸", style = MaterialTheme.typography.bodyMedium, color = StationColors.Steel)
            Text(
                stringResource(R.string.filter_leave_out) + if (names.isNotEmpty()) ": $names" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = StationColors.Text,
            )
        }
        if (open) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                genres.forEach { g ->
                    GenreChip(
                        g.label, GenreColors.colorFromHex(g.colour), g.code in filter.leftOut, GenreFilter.LeaveOut,
                        onToggle = { onFilter(filter.leaveOut(g.code, it)) },
                        modifier = Modifier.testTag(tags.leaveOut(g.code)),
                    )
                }
            }
        }
    }
}

/** The hidden note's "change" button (one note per screen). */
const val HIDDEN_CHANGE = "hidden_change"

/** The website's note under the filters: how many programmes hidden genres left out, and where to change that. */
@Composable
fun HiddenNote(count: Int, hidden: Set<String>, genres: List<Genre>, onChange: () -> Unit, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val names = genres.filter { it.code in hidden }.joinToString(", ") { it.label }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        Text(
            pluralStringResource(R.plurals.hidden_note, count, count, names),
            style = MaterialTheme.typography.bodySmall,
            color = StationColors.TextMuted,
        )
        StationButton(stringResource(R.string.hidden_change), onClick = onChange, Modifier.testTag(HIDDEN_CHANGE), kind = ButtonKind.Ghost)
    }
}
