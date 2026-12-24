package com.pixel.player.presentation.viewmodel

import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.RecapPreferencesRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.RecapPeriod
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.presentation.recap.RecapEntry
import com.pixel.player.presentation.recap.RecapSchedule
import com.pixel.player.utils.currentDayFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Decides which recaps the Stats screen and the seasonal Home card offer. Both flows only
 * compute while collected, so a screen that shows one of them never pays for the other.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecapEntryViewModel @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val recapPreferencesRepository: RecapPreferencesRepository,
    dispatchers: DispatcherProvider
) : ViewModel() {

    private val cadence = recapPreferencesRepository.settingsFlow.map { it.cadence }.distinctUntilChanged()

    /** Source of "now"; null follows the system clock and zone. Replaced in tests before collecting. */
    @VisibleForTesting
    internal var clock: Clock? = null

    private val today = currentDayFlow { clock ?: Clock.systemDefaultZone() }

    /**
     * Recaps of the chosen cadence offered on the Stats screen, most relevant first; empty when
     * none qualifies.
     */
    val statsEntries: StateFlow<ImmutableList<RecapEntry>> = combine(
        playbackStatsRepository.refreshFlow,
        cadence,
        today
    ) { _, cadence, today -> cadence to today.date }
        .mapLatest { (cadence, today) ->
            val totals = playbackStatsRepository.loadRecapTotals(cadence)
            RecapSchedule.statsEntries(cadence, today, totals).toImmutableList()
        }
        .distinctUntilChanged()
        .catch { throwable ->
            Timber.e(throwable, "Failed to load recap entries")
            emit(persistentListOf())
        }
        .flowOn(dispatchers.default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), persistentListOf())

    /**
     * The seasonal recap card on Home ([RecapSchedule.homeCardPeriod]), for a period with enough
     * listening, until the user dismisses it for that period. History is only read in season.
     */
    val homeCard: StateFlow<RecapEntry?> = combine(
        playbackStatsRepository.refreshFlow,
        recapPreferencesRepository.homeCardDismissedPeriodFlow,
        cadence,
        today
    ) { _, dismissed, cadence, today ->
        RecapSchedule.homeCardPeriod(cadence, today.date)?.takeIf { it.id != dismissed } to today.date
    }
        .mapLatest { (period, today) ->
            if (period == null) return@mapLatest null
            val totals = playbackStatsRepository.loadRecapTotals(period.cadence)
            if (!RecapSchedule.hasEnoughListening(period, totals)) return@mapLatest null
            RecapEntry(period = period, isSoFar = RecapSchedule.isSoFar(period, today))
        }
        .distinctUntilChanged()
        .catch { throwable ->
            Timber.e(throwable, "Failed to load the seasonal recap card")
            emit(null)
        }
        .flowOn(dispatchers.default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun dismissHomeCard(period: RecapPeriod) {
        viewModelScope.launch {
            recapPreferencesRepository.setHomeCardDismissed(period)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
