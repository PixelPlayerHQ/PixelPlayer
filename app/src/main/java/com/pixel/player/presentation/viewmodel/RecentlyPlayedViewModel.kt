package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.data.stats.startMillis
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.presentation.model.RecentlyPlayedGroup
import com.pixel.player.presentation.model.groupRecentlyPlayed
import com.pixel.player.presentation.model.mapRecentlyPlayedSongs
import com.pixel.player.utils.currentDayFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Immutable
data class RecentlyPlayedUiState(
    /** The range [groups] cover: still the previous one while a newly selected range loads. */
    val range: StatsTimeRange,
    val today: LocalDate,
    val groups: ImmutableList<RecentlyPlayedGroup>,
    /** The songs of [groups], in the order shown. */
    val songs: ImmutableList<Song>
)

/** Every song played in a time range, by its last play, read from the whole listening history. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecentlyPlayedViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val musicRepository: MusicRepository,
    dispatchers: DispatcherProvider
) : ViewModel() {

    val selectedRange: StateFlow<StatsTimeRange> =
        savedStateHandle.getStateFlow(SELECTED_RANGE_KEY, StatsTimeRange.WEEK)

    /** Null until the first range is loaded. */
    val uiState: StateFlow<RecentlyPlayedUiState?> = combine(selectedRange, currentDayFlow(), ::Pair)
        .flatMapLatest { (range, today) ->
            playbackStatsRepository.observeLastPlays(range.startMillis(System.currentTimeMillis(), today.zone))
                .flatMapLatest { plays ->
                    musicRepository.getSongsByIds(plays.map { it.songId }).map { songs ->
                        val played = mapRecentlyPlayedSongs(plays, songs)
                        RecentlyPlayedUiState(
                            range = range,
                            today = today.date,
                            groups = groupRecentlyPlayed(played, range, today.zone).toImmutableList(),
                            songs = played.map { it.song }.toImmutableList()
                        )
                    }
                }
        }
        .flowOn(dispatchers.default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun selectRange(range: StatsTimeRange) {
        savedStateHandle[SELECTED_RANGE_KEY] = range
    }

    private companion object {
        const val SELECTED_RANGE_KEY = "selectedRange"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
