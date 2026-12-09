package de.networkxxiii.fernseher.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LampShape = RoundedCornerShape(2.dp)

/**
 * Upper case in the language the strings come from (German or English), never in the system's: a
 * phone set to Turkish shows the German strings and must not turn "Teilen" into "TEİLEN".
 */
@Composable
fun String.uppercaseForUi(): String =
    uppercase(java.util.Locale.forLanguageTag(stringResource(R.string.ui_locale)))

/** Draws a vertical edge bar on the start side (left, or right in right-to-left layouts). */
private fun Modifier.startEdge(color: Color?, width: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    if (color != null) {
        val w = width.toPx()
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
        drawRect(color, topLeft = Offset(x, 0f), size = Size(w, size.height))
    }
}
/** The station panel gradient (`--panel-grad`). */
val PanelGradient = Brush.verticalGradient(listOf(Color(0xFF17171B), Color(0xFF111114)))

/**
 * The red lamp: the one place where the station's red appears. Shown only on a programme that is on
 * air now. TalkBack reads the plain word, not the upper-case letters.
 */
@Composable
fun OnAirLamp(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.lamp_on_now)
    Box(
        modifier
            .clearAndSetSemantics { contentDescription = label }
            .drawBehind {
                // The glow of the lit lamp (`box-shadow: 0 0 12px` on the website): fading halo rings.
                for ((spreadDp, alpha) in listOf(6 to 0.06f, 4 to 0.10f, 2 to 0.18f)) {
                    val spread = spreadDp.dp.toPx()
                    drawRoundRect(
                        color = StationColors.OnAirLit.copy(alpha = alpha),
                        topLeft = Offset(-spread, -spread),
                        size = Size(size.width + 2 * spread, size.height + 2 * spread),
                        cornerRadius = CornerRadius(spread + 2.dp.toPx()),
                    )
                }
            }
            .background(StationColors.OnAir, LampShape)
            .border(1.dp, StationColors.OnAirLit, LampShape)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    ) {
        Text(label.uppercaseForUi(), style = LampLabel, color = Color.White)
    }
}

/** The small square next to a genre name: filled for the five coloured genres, outlined otherwise. */
@Composable
fun GenreSwatch(color: Color?, modifier: Modifier = Modifier) {
    val base = modifier.size(Spacing.Swatch)
    Box(if (color != null) base.background(color) else base.border(1.dp, StationColors.TextMuted))
}

/**
 * Which of the genre filters a chip belongs to; a genre is chosen or left out, never both. [Hide] is
 * the setting that hides a genre everywhere.
 */
enum class GenreFilter { Choose, LeaveOut, Hide }

/** A genre filter chip, as on the website's genre rows (`.gchip`). */
@Composable
fun GenreChip(
    label: String,
    color: Color?,
    on: Boolean,
    filter: GenreFilter,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val onState = stringResource(
        when (filter) {
            GenreFilter.Choose -> R.string.genre_chosen
            GenreFilter.LeaveOut -> R.string.genre_left_out
            GenreFilter.Hide -> R.string.genre_hidden
        },
    )
    // Drawn 36 dp tall like the website's chips; the touch target around it is still 48 dp.
    Box(
        modifier
            .toggleable(value = on, role = Role.Checkbox, onValueChange = onToggle)
            .semantics { if (on) stateDescription = onState }
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 36.dp)
                .background(if (on) StationColors.Panel else StationColors.BackgroundRaised)
                .border(1.dp, if (on) StationColors.Steel else StationColors.Line)
                .drawBehind {
                    if (on) {
                        val h = 2.dp.toPx()
                        drawRect(StationColors.Steel, topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
                    }
                }
                .padding(horizontal = 11.dp, vertical = Spacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            GenreSwatch(color, Modifier.alpha(if (filter != GenreFilter.Choose && on) 0.45f else 1f))
            Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp))
        }
    }
}

/** The tone of an info chip. Each tone keeps the station meaning of its colour. */
enum class ChipTone { Plain, Muted, Steel, Warning, Reading }

/** A small mono label with an edge (`.chip`): flags such as UT or AD, plan reasons, states. */
@Composable
fun InfoChip(text: String, modifier: Modifier = Modifier, tone: ChipTone = ChipTone.Plain) {
    val (edge, ink) = when (tone) {
        ChipTone.Plain -> StationColors.Line to StationColors.Text
        ChipTone.Muted -> StationColors.Line to StationColors.TextMuted
        ChipTone.Steel -> StationColors.Steel.copy(alpha = 0.6f) to StationColors.Steel
        ChipTone.Warning -> StationColors.Amber to StationColors.Amber
        ChipTone.Reading -> StationColors.Line to StationColors.Reading
    }
    Text(
        text,
        style = MonoSmall,
        color = ink,
        modifier = modifier
            .background(StationColors.BackgroundRaised)
            .border(1.dp, edge)
            .padding(horizontal = Spacing.S, vertical = Spacing.Xxs),
    )
}

/**
 * The genre edge on a programme row or grid cell: 4 dp in the genre's colour, or transparent for an
 * uncoloured or unknown genre, so rows stay aligned. The colour is never the only signal: callers
 * also put the genre's name into the row's semantics.
 */
fun Modifier.genreEdge(color: Color?): Modifier = startEdge(color, Spacing.GenreEdge).padding(start = Spacing.GenreEdge)

/** A panel with the station's subtle gradient and a line edge. */
@Composable
fun StationCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .background(PanelGradient)
            .border(1.dp, StationColors.Line)
            .padding(Spacing.L),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
        content = content,
    )
}

/**
 * A checkbox as on the website (18 px, the steel accent when ticked), with a 48 dp touch target. Its
 * [label] is what TalkBack reads; the box itself shows no text.
 */
@Composable
fun StationCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .semantics { contentDescription = label }
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(18.dp)
                .then(if (checked) Modifier.background(StationColors.Steel) else Modifier.border(1.dp, StationColors.FieldEdge)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Text("✓", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = StationColors.OnSteel)
        }
    }
}

/** The three button kinds of the station frame (`.btn`, `.btn.secondary`, `.btn.ghost`). */
enum class ButtonKind { Primary, Secondary, Ghost }

@Composable
fun StationButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
) {
    // One line, like the website's buttons: a label never breaks inside a word. Rows of buttons wrap
    // as a whole (FlowRow) at large font sizes instead.
    val label: @Composable () -> Unit = {
        Text(text.uppercaseForUi(), style = ControlLabel, softWrap = false, maxLines = 1)
    }
    val padding = PaddingValues(horizontal = Spacing.L, vertical = 10.dp)
    val sized = modifier.heightIn(min = Spacing.Touch)
    when (kind) {
        ButtonKind.Primary -> Button(
            onClick = onClick,
            modifier = sized,
            enabled = enabled,
            shape = RectangleShape,
            contentPadding = padding,
            colors = ButtonDefaults.buttonColors(
                containerColor = StationColors.Steel,
                contentColor = StationColors.OnSteel,
                disabledContainerColor = StationColors.Steel.copy(alpha = 0.5f),
                disabledContentColor = StationColors.OnSteel.copy(alpha = 0.7f),
            ),
        ) { label() }
        ButtonKind.Secondary -> OutlinedButton(
            onClick = onClick,
            modifier = sized,
            enabled = enabled,
            shape = RectangleShape,
            contentPadding = padding,
            border = androidx.compose.foundation.BorderStroke(1.dp, StationColors.Line),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = StationColors.Panel,
                contentColor = StationColors.Text,
            ),
        ) { label() }
        ButtonKind.Ghost -> TextButton(
            onClick = onClick,
            modifier = sized,
            enabled = enabled,
            shape = RectangleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = StationColors.Steel),
        ) { label() }
    }
}

/** A notice bar (`.notice`): steel edge for information, amber edge for warnings. */
@Composable
fun Notice(text: String, modifier: Modifier = Modifier, warning: Boolean = false) {
    val edge = if (warning) StationColors.Amber else StationColors.Steel
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
        color = StationColors.Text,
        modifier = modifier
            .background(StationColors.BackgroundRaised)
            .startEdge(edge, 3.dp)
            .padding(start = 3.dp)
            .padding(horizontal = Spacing.L, vertical = Spacing.M),
    )
}

/** The website's test card bars (fernseher.css `.testcard .bars`): decoration, never data. */
private val TestCardBars = listOf(
    Color(0xFF8D8D93), Color(0xFF8E8A4C), Color(0xFF4C8A8E), Color(0xFF4F8752),
    Color(0xFF85508A), Color(0xFF8A4D4F), Color(0xFF4D5490),
)

/**
 * What a view shows when it has nothing to show (DESIGN.md: a test card with its note, never an empty
 * panel): seven colour bars and the note, with an optional action below.
 */
@Composable
fun TestCard(note: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier
            .semantics(mergeDescendants = true) { }
            .border(1.dp, StationColors.Line)
            .background(StationColors.BackgroundRaised)
            .padding(bottom = Spacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clearAndSetSemantics { },
        ) {
            TestCardBars.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(it)) }
        }
        Text(
            note,
            style = MaterialTheme.typography.bodyLarge,
            color = StationColors.Text,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = Spacing.L),
        )
        action?.invoke()
    }
}
