package de.networkxxiii.fernseher.guide

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Lineup
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.Programme
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class GuideView { Grid, List }

/** One channel's programmes on the chosen day, sorted by start. */
data class ChannelDay(val channel: LineupEntry, val programmes: List<Programme>)

/** The guide's day and view (kept across process death) and the programmes of that day. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuideViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    val clock = data.clock

    /** The broadcast day shown, as an epoch day; today's when the guide first opens. */
    val day: StateFlow<LocalDate> = handle.getStateFlow(DAY, today().toEpochDay())
        .map(LocalDate::ofEpochDay)
        .stateIn(viewModelScope, SharingStarted.Eagerly, today())

    val view: StateFlow<GuideView> = handle.getStateFlow(VIEW, GuideView.Grid.name)
        .map(GuideView::valueOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, GuideView.Grid)

    private val lineup = data.guide.channels.map(Lineup::default)

    /** Null until the cache has been read. */
    val channels: StateFlow<List<ChannelDay>?> = day
        .flatMapLatest { d ->
            val programmes = data.guide.programmes(BroadcastDay.start(d), BroadcastDay.end(d))
            combine(lineup, programmes) { entries, list ->
                val byChannel = list.groupBy { it.channel }
                entries.map { ChannelDay(it, byChannel[it.slug].orEmpty().sortedBy(Programme::start)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun show(day: LocalDate) {
        handle[DAY] = day.toEpochDay()
    }

    fun show(view: GuideView) {
        handle[VIEW] = view.name
    }

    fun today(): LocalDate = BroadcastDay.of(clock.instant())

    private companion object {
        const val DAY = "day"
        const val VIEW = "view"
    }
}
