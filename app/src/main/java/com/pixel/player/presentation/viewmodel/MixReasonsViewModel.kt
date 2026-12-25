package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.playlist.nlp.MixReasons
import com.pixel.player.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** Why [song] is in the mix: null [reasons] are still being worked out, empty ones could not be. */
@Immutable
data class ExplainedSong(val song: Song, val reasons: List<MixReason>?)

/**
 * "Why this song?" for the Daily Mix screen. A Daily Mix made with Smart Mix kept its reasons.
 * Any other one ranks by listening habits, so its reasons are worked out from them when asked,
 * rather than stored with every mix.
 */
@HiltViewModel
class MixReasonsViewModel @Inject constructor(
    private val dailyMixStateHolder: DailyMixStateHolder,
    private val dailyMixManager: DailyMixManager,
    private val musicRepository: MusicRepository,
) : ViewModel() {

    private val _explained = MutableStateFlow<ExplainedSong?>(null)
    /** The song whose reasons are shown; null when none is. */
    val explained: StateFlow<ExplainedSong?> = _explained.asStateFlow()

    private var job: Job? = null

    fun explainDailyMixSong(song: Song) {
        job?.cancel()
        val smartMixReasons = dailyMixStateHolder.dailyMixReasons[song.id]
        _explained.value = ExplainedSong(song, smartMixReasons)
        if (smartMixReasons != null) return
        job = viewModelScope.launch {
            val reasons = try {
                listeningReasons(song)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag("MixReasons").w(error, "Could not explain a Daily Mix song")
                emptyList()
            }
            _explained.value = ExplainedSong(song, reasons)
        }
    }

    /** Reads the habits anew each time: songs are played, liked and edited while the screen is open. */
    private suspend fun listeningReasons(song: Song): List<MixReason> = withContext(Dispatchers.Default) {
        val playCounts = dailyMixManager.getAllEngagementStats()
            .mapValues { it.value.playCount }
            .filterValues { it > 0 }
        MixReasons.forListeningHabits(
            song = song,
            library = musicRepository.getSongsByIdsOnce(playCounts.keys),
            playCounts = playCounts,
            favoriteIds = musicRepository.getFavoriteSongIdsOnce(),
        )
    }

    fun dismiss() {
        job?.cancel()
        _explained.value = null
    }
}
