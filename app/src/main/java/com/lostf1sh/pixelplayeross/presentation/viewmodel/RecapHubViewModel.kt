package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.RecapChapter
import com.lostf1sh.pixelplayeross.data.preferences.RecapColorSource
import com.lostf1sh.pixelplayeross.data.preferences.RecapPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.RecapSettings
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapMixRepository
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.di.DispatcherProvider
import com.lostf1sh.pixelplayeross.presentation.recap.RecapEntry
import com.lostf1sh.pixelplayeross.presentation.recap.RecapSchedule
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@Immutable
data class RecapHubUiState(
    /** True until the recaps of the chosen cadence are listed. */
    val isLoading: Boolean = true,
    val settings: RecapSettings = RecapSettings(),
    /** Recaps of [RecapSettings.cadence] with enough listening: the featured one first. */
    val entries: ImmutableList<RecapEntry> = persistentListOf()
)

/** Something the hub screen acts on once: start a mix in the player, or announce a save. */
sealed interface RecapHubEvent {
    data class PlayMix(val period: RecapPeriod, val songs: List<Song>) : RecapHubEvent
    data class MixSaved(val result: RecapMixSaveResult) : RecapHubEvent

    /** The period's mix has no song left on the device. */
    data object MixUnavailable : RecapHubEvent
}

/** The recap hub: every recap of the chosen cadence, their mixes, and the recap settings. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecapHubViewModel @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val recapPreferencesRepository: RecapPreferencesRepository,
    private val recapMixRepository: RecapMixRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    /** Source of "now"; null follows the system clock and zone. Replaced in tests before collecting. */
    @VisibleForTesting
    internal var clock: Clock? = null

    private class Listed(val cadence: RecapCadence, val entries: ImmutableList<RecapEntry>)

    private val listed = combine(
        recapPreferencesRepository.settingsFlow.map { it.cadence }.distinctUntilChanged(),
        playbackStatsRepository.refreshFlow
    ) { cadence, _ -> cadence }
        .mapLatest { cadence ->
            val entries = try {
                val totals = playbackStatsRepository.loadRecapTotals(cadence)
                val today = LocalDate.now(clock ?: Clock.systemDefaultZone())
                RecapSchedule.hubEntries(cadence, today, totals).toImmutableList()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Exception) {
                Timber.e(throwable, "Failed to list %s recaps", cadence)
                persistentListOf()
            }
            Listed(cadence, entries)
        }
        .flowOn(dispatchers.default)

    val uiState: StateFlow<RecapHubUiState> = combine(
        recapPreferencesRepository.settingsFlow,
        listed.map<Listed, Listed?> { it }.onStart { emit(null) }
    ) { settings, listed ->
        val current = listed?.takeIf { it.cadence == settings.cadence }
        RecapHubUiState(
            isLoading = current == null,
            settings = settings,
            entries = current?.entries ?: persistentListOf()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RecapHubUiState())

    private val _events = MutableSharedFlow<RecapHubEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<RecapHubEvent> = _events.asSharedFlow()

    private var mixActionInProgress = false

    fun playMix(period: RecapPeriod) = mixAction(period) { songs ->
        RecapHubEvent.PlayMix(period, songs)
    }

    /** Saves [period]'s mix as a playlist called [name] (numbered when taken). */
    fun saveMix(period: RecapPeriod, name: String) = mixAction(period) { songs ->
        RecapHubEvent.MixSaved(saveRecapMix(recapMixRepository, period, name, songs))
    }

    private fun mixAction(period: RecapPeriod, onSongs: suspend (List<Song>) -> RecapHubEvent) {
        if (mixActionInProgress) return
        mixActionInProgress = true
        viewModelScope.launch {
            try {
                val songs = try {
                    withContext(dispatchers.default) { recapMixRepository.mixFor(period) }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Exception) {
                    Timber.e(throwable, "Failed to make the %s recap mix", period.id)
                    emptyList()
                }
                _events.emit(if (songs.isEmpty()) RecapHubEvent.MixUnavailable else onSongs(songs))
            } finally {
                mixActionInProgress = false
            }
        }
    }

    fun setCadence(cadence: RecapCadence) {
        viewModelScope.launch { recapPreferencesRepository.setCadence(cadence) }
    }

    fun setAutoAdvance(enabled: Boolean) {
        viewModelScope.launch { recapPreferencesRepository.setAutoAdvance(enabled) }
    }

    fun setColorSource(source: RecapColorSource) {
        viewModelScope.launch { recapPreferencesRepository.setColorSource(source) }
    }

    fun setChapterVisible(chapter: RecapChapter, visible: Boolean) {
        viewModelScope.launch { recapPreferencesRepository.setChapterVisible(chapter, visible) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
