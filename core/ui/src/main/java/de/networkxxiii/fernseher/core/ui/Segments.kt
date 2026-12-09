package de.networkxxiii.fernseher.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One button of a [SegmentedControl]. [description] is what TalkBack reads when the label is a symbol. */
data class Segment(
    val label: String,
    val onClick: () -> Unit,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val description: String? = null,
    val tag: String? = null,
)

/**
 * The website's `.seg`: buttons in one line-edged strip. With [choice] the segments are a choice
 * (one selected, steel); without, they are plain buttons, such as "previous day" and "next day".
 * [stacked] puts them one above the other, full width, for labels too long to sit side by side.
 */
@Composable
fun SegmentedControl(segments: List<Segment>, modifier: Modifier = Modifier, choice: Boolean = false, stacked: Boolean = false) {
    val group = if (choice) Modifier.selectableGroup() else Modifier
    if (stacked) {
        Column(modifier.width(IntrinsicSize.Max).border(1.dp, StationColors.Line).then(group)) {
            segments.forEachIndexed { i, s ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(StationColors.Line))
                SegmentButton(s, choice, Modifier.fillMaxWidth(), Alignment.CenterStart)
            }
        }
        return
    }
    Row(
        modifier
            .height(IntrinsicSize.Min)
            .border(1.dp, StationColors.Line)
            .then(group),
    ) {
        segments.forEachIndexed { i, s ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(StationColors.Line))
            SegmentButton(s, choice, Modifier, Alignment.Center)
        }
    }
}

@Composable
private fun SegmentButton(s: Segment, choice: Boolean, modifier: Modifier, align: Alignment) {
    val action = if (choice) {
        Modifier.selectable(s.selected, enabled = s.enabled, role = Role.Tab, onClick = s.onClick)
    } else {
        Modifier.clickable(enabled = s.enabled, role = Role.Button, onClick = s.onClick)
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .then(if (s.selected) Modifier.background(StationColors.Steel) else Modifier)
            .then(action)
            .then(if (s.description != null) Modifier.semantics { contentDescription = s.description } else Modifier)
            .then(if (s.tag != null) Modifier.testTag(s.tag) else Modifier)
            .alpha(if (s.enabled) 1f else 0.5f)
            .padding(horizontal = 12.dp),
        contentAlignment = align,
    ) {
        Text(
            s.label.uppercaseForUi(),
            style = ControlLabel,
            color = if (s.selected) StationColors.OnSteel else StationColors.TextMuted,
            maxLines = 1,
        )
    }
}
