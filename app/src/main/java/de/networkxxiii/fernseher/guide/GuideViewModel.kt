package de.networkxxiii.fernseher.guide

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DayLoad
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.Programme
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

    /** Today's broadcast day, moved on by the screen's clock ([follow]). */
    private val today = MutableStateFlow(today())

    /**
     * The broadcast day shown. Only a day the user chose is kept (as an epoch day); otherwise the guide
     * follows today, also when it is restored on a later day.
     */
    val day: StateFlow<LocalDate> = combine(handle.getStateFlow<Long?>(DAY, null), today) { chosen, t ->
        chosen?.let(LocalDate::ofEpochDay) ?: t
    }.stateIn(viewModelScope, SharingStarted.Eagerly, today())

    val view: StateFlow<GuideView> = handle.getStateFlow(VIEW, GuideView.Grid.name)
        .map(GuideView::valueOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, GuideView.Grid)

    private val lineup = data.lineup

    /** Genres the person hid: left out of the list, a gap in the grid. */
    val hidden: StateFlow<Set<String>> = data.settings.hiddenGenres

    private val attempt = MutableStateFlow(0)

    /** The day's programmes: from the cache, or for an archive day loading or failed. Null at first. */
    val load: StateFlow<DayLoad?> = combine(day, attempt, ::Pair)
        .flatMapLatest { (d, _) -> data.guide.day(d) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null until the day's programmes are there. */
    val channels: StateFlow<List<ChannelDay>?> = combine(lineup, load) { entries, l ->
        (l as? DayLoad.Ready)?.programmes?.let { list ->
            val byChannel = list.groupBy { it.channel }
            entries.map { ChannelDay(it, byChannel[it.slug].orEmpty().sortedBy(Programme::start)) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Tries a failed archive day again. */
    fun retry() {
        attempt.value++
    }

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun show(day: LocalDate) {
        handle[DAY] = if (day == today.value) null else day.toEpochDay()
    }

    fun follow(today: LocalDate) {
        this.today.value = today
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
