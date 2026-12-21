package com.lostf1sh.pixelplayeross.presentation.components.player.seekbar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.preferences.SeekbarStyle
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.waveform.WaveformRepository
import com.lostf1sh.pixelplayeross.data.waveform.WaveformState
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaybackStateHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SeekbarStyleViewModel @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    playbackStateHolder: PlaybackStateHolder,
    waveformRepository: WaveformRepository
) : ViewModel() {

    /** Null until the preference is read, so the player never flashes the wrong style. */
    val seekbarStyle: StateFlow<SeekbarStyle?> = userPreferencesRepository.seekbarStyleFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The current song's waveform while the waveform style is selected. Only runs while collected,
     * and a song change cancels the previous song's decode.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val waveform: StateFlow<WaveformState> = combine(
        seekbarStyle.map { it == SeekbarStyle.WAVEFORM }.distinctUntilChanged(),
        playbackStateHolder.stablePlayerState
            .map { it.currentSong }
            .distinctUntilChanged { old, new ->
                old?.id == new?.id && old?.contentUriString == new?.contentUriString
            }
    ) { waveformSelected, song -> song.takeIf { waveformSelected } }
        .flatMapLatest { song ->
            if (song == null) flowOf(WaveformState.Unavailable) else waveformRepository.waveform(song)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WaveformState.Loading)

    fun setSeekbarStyle(style: SeekbarStyle) {
        viewModelScope.launch { userPreferencesRepository.setSeekbarStyle(style) }
    }
}
