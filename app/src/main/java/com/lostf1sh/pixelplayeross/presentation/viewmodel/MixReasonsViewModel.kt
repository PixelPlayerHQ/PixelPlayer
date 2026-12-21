package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.DailyMixManager
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.playlist.nlp.MixReason
import com.lostf1sh.pixelplayeross.data.playlist.nlp.MixReasons
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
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

/**
 * "Why this song?" for the Daily Mix screen. The Daily Mix ranks by listening habits, so its
 * reasons are worked out from them when asked, rather than stored with every mix.
 */
@HiltViewModel
class MixReasonsViewModel @Inject constructor(
    private val dailyMixManager: DailyMixManager,
    private val musicRepository: MusicRepository,
) : ViewModel() {

    private val _explained = MutableStateFlow<Pair<Song, List<MixReason>>?>(null)
    /** The song whose reasons are shown, with them; null when none is. */
    val explained: StateFlow<Pair<Song, List<MixReason>>?> = _explained.asStateFlow()

    private var job: Job? = null

    fun explainDailyMixSong(song: Song) {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val reasons = withContext(Dispatchers.Default) {
                    val playCounts = dailyMixManager.getAllEngagementStats().mapValues { it.value.playCount }
                    MixReasons.forListeningHabits(
                        song = song,
                        library = musicRepository.getAllSongsOnce(),
                        playCounts = playCounts,
                        favoriteIds = musicRepository.getFavoriteSongIdsOnce(),
                    )
                }
                _explained.value = song to reasons
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag("MixReasons").w(error, "Could not explain a Daily Mix song")
            }
        }
    }

    fun dismiss() {
        job?.cancel()
        _explained.value = null
    }
}
