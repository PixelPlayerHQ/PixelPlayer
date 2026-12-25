package com.pixel.player.presentation.viewmodel

import androidx.annotation.VisibleForTesting
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.pixel.player.data.stats.PlayedSongsCache
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.presentation.stats.resolveStatsArtistImages
import com.pixel.player.utils.CurrentDay
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.currentDayFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Listening summaries for the Stats screen ([uiState]) and the Home card ([homeOverviewState]).
 * Each is only computed while collected, so Home and Stats do not pay for each other, and nothing
 * is computed for plays recorded in the background.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class StatsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val playedSongsCache: PlayedSongsCache,
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    data class StatsUiState(
        val selectedRange: StatsTimeRange = StatsTimeRange.WEEK,
        /** No summary of [selectedRange] is there yet. */
        val isLoading: Boolean = true,
        /** [summary] is being replaced by a newer one of the same range. */
        val isRefreshing: Boolean = false,
        /** Still covers the previously selected range (see its own `range`) while [isLoading]. */
        val summary: PlaybackStatsSummary? = null,
        /** Whether anything was ever played, in [selectedRange] or outside it. */
        val hasListeningHistory: Boolean = false,
        val availableRanges: ImmutableList<StatsTimeRange> = StatsTimeRange.entries.toImmutableList()
    )

    /** What a summary is made from, besides its range; the same inputs give the same summary. */
    private data class SummaryInputs(val historyVersion: Long, val libraryVersion: Int, val today: CurrentDay)

    private class LoadedSummary(
        val inputs: SummaryInputs,
        val summary: PlaybackStatsSummary,
        val hasListeningHistory: Boolean
    )

    private class LoadedHomeOverview(val inputs: SummaryInputs, val state: HomeStatsOverviewState)

    /** Source of "today"; null follows the system clock and zone. Replaced in tests before collecting. */
    @VisibleForTesting
    internal var clock: Clock? = null

    private val inputs: Flow<SummaryInputs> = combine(
        playbackStatsRepository.refreshFlow,
        // A library sync changes songs many times in a row; one reload once it settles is enough.
        musicRepository.libraryVersion
            .withIndex()
            .debounce { (index, _) -> if (index == 0) 0L else LIBRARY_SETTLE_MS }
            .map { it.value },
        currentDayFlow { clock ?: Clock.systemDefaultZone() },
        ::SummaryInputs
    )

    private val selectedRange = MutableStateFlow(
        savedStateHandle.get<String>(RANGE_ARG)
            ?.let { name -> StatsTimeRange.entries.find { it.name == name } }
            ?: StatsTimeRange.WEEK
    )

    /** Only touched on the main thread, by [loadStats] and [loadHomeOverview]. */
    private var loadedSummary: LoadedSummary? = null
    private var loadedHomeOverview: LoadedHomeOverview? = null

    val uiState: StateFlow<StatsUiState> = combine(selectedRange, inputs, ::Pair)
        .transformLatest<_, StatsUiState> { (range, inputs) -> loadStats(range, inputs) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            StatsUiState(selectedRange = selectedRange.value)
        )

    val homeOverviewState: StateFlow<HomeStatsOverviewState> = inputs
        .transformLatest<_, HomeStatsOverviewState> { inputs -> loadHomeOverview(inputs) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            HomeStatsOverviewState.Loading
        )

    private suspend fun FlowCollector<StatsUiState>.loadStats(range: StatsTimeRange, inputs: SummaryInputs) {
        val previous = loadedSummary?.takeIf { it.summary.range == range }
        if (previous?.inputs != inputs) {
            emit(statsState(range, isBusy = true))
            loadedSummary = try {
                withContext(dispatchers.io) {
                    val summary = playbackStatsRepository.loadSummary(
                        range = range,
                        songsOf = playedSongsCache::songs,
                        zoneId = inputs.today.zone
                    )
                    val hasListeningHistory = summary.hasListeningActivity() ||
                        playbackStatsRepository.loadPlayedSongIds().isNotEmpty()
                    if (!hasListeningHistory) playedSongsCache.clear()
                    LoadedSummary(inputs, summary, hasListeningHistory)
                }
            } catch (cancellation: CancellationException) {
                // A newer range or newer data replaced this load; that one publishes instead.
                throw cancellation
            } catch (throwable: Exception) {
                Timber.e(throwable, "Failed to load stats for range %s", range)
                previous
            }
        }
        emit(statsState(range, isBusy = false))
    }

    private fun statsState(range: StatsTimeRange, isBusy: Boolean): StatsUiState {
        val isRangeLoaded = loadedSummary?.summary?.range == range
        return StatsUiState(
            selectedRange = range,
            isLoading = isBusy && !isRangeLoaded,
            isRefreshing = isBusy && isRangeLoaded,
            summary = loadedSummary?.summary,
            hasListeningHistory = loadedSummary?.hasListeningHistory == true
        )
    }

    private suspend fun FlowCollector<HomeStatsOverviewState>.loadHomeOverview(inputs: SummaryInputs) {
        loadedHomeOverview?.takeIf { it.inputs == inputs }?.let { loaded ->
            emit(loaded.state)
            return
        }
        val summary = try {
            withContext(dispatchers.io) {
                firstSummaryWithActivity(HomeOverviewRanges) { range ->
                    playbackStatsRepository.loadSummary(range, playedSongsCache::songs, zoneId = inputs.today.zone)
                }.also { if (it == null) playedSongsCache.clear() }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Exception) {
            Timber.e(throwable, "Failed to load home stats overview")
            // Keep showing the last good summary rather than flashing the empty state.
            if (homeOverviewState.value !is HomeStatsOverviewState.Ready) emit(HomeStatsOverviewState.Empty)
            return
        }
        val state = if (summary == null) HomeStatsOverviewState.Empty else HomeStatsOverviewState.Ready(summary)
        loadedHomeOverview = LoadedHomeOverview(inputs, state)
        emit(state)
    }

    fun onRangeSelected(range: StatsTimeRange) {
        selectedRange.value = range
    }

    fun requestStatsRefresh() {
        playbackStatsRepository.requestRefresh()
    }

    fun forceRegenerateStats() {
        playedSongsCache.clear()
        playbackStatsRepository.requestRefresh()
    }

    /** Library songs for [songIds], in the given order; ids no longer in the library are dropped. */
    suspend fun resolveSongs(songIds: List<String>): List<Song> = withContext(dispatchers.io) {
        val byId = musicRepository.getSongsByIdsOnce(songIds).associateBy { it.id }
        songIds.mapNotNull { byId[it] }
    }

    /**
     * Stats group artists by display name, so the id has to be looked up. Falls back to the
     * played songs for names the artists table does not know (e.g. multi-artist display names);
     * every artist in a summary comes from one of them.
     */
    suspend fun resolveArtistId(name: String): Long? = withContext(dispatchers.io) {
        musicRepository.getArtistIdByName(name)
            ?: playedSongsCache.allSongs().firstOrNull { it.displayArtist == name || it.artist == name }?.artistId
    }

    /**
     * The artist pictures the rest of the app shows: the user's custom image or a local folder
     * portrait, otherwise the Deezer picture when external artist images are enabled.
     * Names with no picture are absent.
     */
    suspend fun resolveArtistImages(names: Collection<String>): Map<String, String> =
        withContext(dispatchers.io) {
            resolveStatsArtistImages(names, musicRepository, artistImageRepository)
        }

    /** False for the synthetic "unknown" bucket stats create for songs without a genre tag. */
    suspend fun isLibraryGenre(name: String): Boolean = withContext(dispatchers.io) {
        playedSongsCache.allSongs().any { GenreParser.matches(it.genre, name) }
    }

    companion object {
        /** Optional navigation argument: the [StatsTimeRange.name] to open on instead of the week. */
        const val RANGE_ARG = "range"

        private const val STOP_TIMEOUT_MS = 5_000L
        private const val LIBRARY_SETTLE_MS = 1_000L

        private val HomeOverviewRanges = listOf(
            StatsTimeRange.WEEK,
            StatsTimeRange.MONTH,
            StatsTimeRange.YEAR,
            StatsTimeRange.ALL
        )
    }
}

/**
 * Loads [ranges] in order and returns the first summary with listening activity, or null when
 * none has any. Ranges after the first match are never loaded.
 */
internal suspend fun firstSummaryWithActivity(
    ranges: List<StatsTimeRange>,
    load: suspend (StatsTimeRange) -> PlaybackStatsSummary
): PlaybackStatsSummary? {
    for (range in ranges) {
        val summary = load(range)
        if (summary.hasListeningActivity()) return summary
    }
    return null
}
