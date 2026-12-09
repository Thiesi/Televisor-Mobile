package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi

private val MarkWidth = 2.dp
private const val MaxLabelScale = 1.3f

/** Where the current tab's steel mark sits: under the website's nav link, here on the item's outer edge. */
private enum class Mark { Top, Start }

/**
 * The phone's tab bar: the website's `nav.main` turned into a bottom bar. Display face in capitals, the
 * current tab marked by a steel line and steel icon, no Material pill.
 */
@Composable
fun StationNavigationBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(StationColors.BackgroundRaised)
            .hairline(top = true)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .selectableGroup(),
    ) {
        Tab.entries.forEach { tab ->
            NavItem(tab, tab == current, onSelect, Mark.Top, Modifier.weight(1f))
        }
    }
}

/** The same tabs as a rail on the start side, for wide screens (tablets, landscape). */
@Composable
fun StationNavigationRail(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(88.dp)
            .background(StationColors.BackgroundRaised)
            .hairline(top = false)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .padding(top = Spacing.L)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
    ) {
        Tab.entries.forEach { tab ->
            NavItem(tab, tab == current, onSelect, Mark.Start, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, onSelect: (Tab) -> Unit, mark: Mark, modifier: Modifier) {
    val tint = if (selected) StationColors.Steel else StationColors.TextMuted
    Column(
        modifier = modifier
            .heightIn(min = 64.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) })
            .currentMark(if (selected) mark else null)
            .padding(horizontal = Spacing.Xs, vertical = Spacing.S)
            .testTag(tab.navTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.Xs, Alignment.CenterVertically),
    ) {
        Icon(painterResource(tab.icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        // Five tabs leave 64 dp each at 320 dp, and German labels run long ("PROGRAMM"). The labels grow
        // with the font size up to 130 % (TalkBack reads them in full either way), then shrink a little
        // before anything is cut.
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MaxLabelScale)),
        ) {
            BasicText(
                text = stringResource(tab.label).uppercaseForUi(),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (selected) StationColors.Text else StationColors.TextMuted,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 11.sp),
            )
        }
    }
}

private fun Modifier.currentMark(mark: Mark?): Modifier = drawBehind {
    val w = MarkWidth.toPx()
    when (mark) {
        Mark.Top -> drawRect(StationColors.Steel, topLeft = Offset.Zero, size = Size(size.width, w))
        Mark.Start -> {
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
            drawRect(StationColors.Steel, topLeft = Offset(x, 0f), size = Size(w, size.height))
        }
        null -> Unit
    }
}

/** The 1 dp line between the navigation and the content: on top of a bar, on the end side of a rail. */
private fun Modifier.hairline(top: Boolean, width: Dp = 1.dp): Modifier = drawBehind {
    val w = width.toPx()
    if (top) {
        drawRect(StationColors.Line, topLeft = Offset.Zero, size = Size(size.width, w))
    } else {
        val x = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width - w
        drawRect(StationColors.Line, topLeft = Offset(x, 0f), size = Size(w, size.height))
    }
}
