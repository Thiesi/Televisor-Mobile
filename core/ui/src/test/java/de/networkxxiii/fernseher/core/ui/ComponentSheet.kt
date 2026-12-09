package de.networkxxiii.fernseher.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Every station component in its states, for the screenshot test and for review. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComponentSheet() {
    Column(
        Modifier
            .testTag("sheet")
            .background(StationColors.Background)
            .padding(Spacing.L),
        verticalArrangement = Arrangement.spacedBy(Spacing.L),
    ) {
        Heading("Typografie · Type")
        Text("Televisor", style = MaterialTheme.typography.headlineLarge)
        Text("Heute Abend · Tonight", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ein Satz in Outfit, wie Beschreibungen und Hinweise. Äöü ß – „Anführung“.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.M)) {
            Text("20:15–21:45", style = TimeText)
            Text("Mo 07.12.", style = TimeText)
            Text("90 min", style = TimeText, color = StationColors.TextMuted)
        }

        Heading("Lampe · Lamp")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.M)) {
            OnAirLamp()
            Text("20:15", style = TimeText)
        }

        Heading("Genres")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GenreChip("Film", GenreColors.Film, on = true, filter = GenreFilter.Choose, onToggle = {})
            GenreChip("Sport", GenreColors.Sports, on = false, filter = GenreFilter.Choose, onToggle = {})
            GenreChip("Nachrichten", GenreColors.News, on = false, filter = GenreFilter.Choose, onToggle = {})
            GenreChip("Doku", GenreColors.Docu, on = false, filter = GenreFilter.Choose, onToggle = {})
            GenreChip("Kinder", GenreColors.Children, on = false, filter = GenreFilter.Choose, onToggle = {})
            GenreChip("Kultur", null, on = false, filter = GenreFilter.Choose, onToggle = {})
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GenreChip("Sport", GenreColors.Sports, on = true, filter = GenreFilter.LeaveOut, onToggle = {})
            GenreChip("Musik", null, on = true, filter = GenreFilter.LeaveOut, onToggle = {})
            GenreChip("Unterhaltung", null, on = false, filter = GenreFilter.LeaveOut, onToggle = {})
        }

        Heading("Sendungen · Programmes")
        ProgrammeRowSample("20:15", "Tatort", "Das Erste · Krimi", GenreColors.Film, onAir = true)
        ProgrammeRowSample("21:45", "Tagesthemen", "Das Erste", GenreColors.News, onAir = false)
        ProgrammeRowSample("22:15", "Unbekanntes Genre", "Kein Genre bekannt", null, onAir = false)

        Heading("Chips")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InfoChip("UT")
            InfoChip("AD", tone = ChipTone.Muted)
            InfoChip("Mediathek", tone = ChipTone.Steel)
            InfoChip("Konflikt", tone = ChipTone.Warning)
            InfoChip("−42 dBm", tone = ChipTone.Reading)
        }

        Heading("Karte · Card")
        StationCard(Modifier.fillMaxWidth()) {
            Text("Planer", style = MaterialTheme.typography.titleMedium)
            Text("Drei Sendungen überschneiden sich.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                StationButton("Planen", onClick = {})
                StationButton("Teilen", onClick = {}, kind = ButtonKind.Secondary)
                StationButton("Mehr", onClick = {}, kind = ButtonKind.Ghost)
            }
            StationButton("Deaktiviert", onClick = {}, enabled = false)
        }

        Heading("Hinweise · Notices")
        Notice("Programmdaten von heute, 06:00.", Modifier.fillMaxWidth())
        Notice("Keine Verbindung: die Daten sind zwei Tage alt.", Modifier.fillMaxWidth(), warning = true)
    }
}


@Composable
private fun Heading(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = StationColors.TextMuted)
}

@Composable
private fun ProgrammeRowSample(time: String, title: String, sub: String, genre: Color?, onAir: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(StationColors.BackgroundRaised)
            .genreEdge(genre)
            .padding(Spacing.M),
        horizontalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        Text(time, style = TimeText)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xxs)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
        }
        if (onAir) OnAirLamp()
    }
}
