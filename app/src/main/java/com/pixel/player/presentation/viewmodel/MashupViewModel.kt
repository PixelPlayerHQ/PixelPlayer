package com.pixel.player.presentation.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.SurroundDownmixPreferences
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.viewmodel.exts.DeckController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeckState(
    val song: Song? = null,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val stemWaveforms: Map<String, List<Int>> = emptyMap()
)

data class MashupUiState(
    val deck1: DeckState = DeckState(),
    val deck2: DeckState = DeckState(),
    val crossfaderValue: Float = 0f,
    val allSongs: List<Song> = emptyList(),
    val showSongPickerForDeck: Int? = null
)

@HiltViewModel
class MashupViewModel @Inject constructor(
    private val application: Application,
    private val musicRepository: MusicRepository,
    private val surroundDownmix: SurroundDownmixPreferences
) : ViewModel() {

    private val _uiState = MutableStateFlow(MashupUiState())
    val uiState = _uiState.asStateFlow()

    private lateinit var deck1Controller: DeckController
    private lateinit var deck2Controller: DeckController
    private var deck1Listener: Player.Listener? = null
    private var deck2Listener: Player.Listener? = null

    private var progressJob: Job? = null

    init {
        initializeDecks()
        loadAllSongs()
    }

    private fun initializeDecks() {
        deck1Controller = DeckController(application) { surroundDownmix.level.value }
        deck2Controller = DeckController(application) { surroundDownmix.level.value }
    }

    private fun loadAllSongs() {
        viewModelScope.launch {
            musicRepository.getAudioFiles().collect { songs ->
                _uiState.update { it.copy(allSongs = songs) }
            }
        }
    }

    fun loadSong(deck: Int, song: Song) {
        updateDeckState(deck) { it.copy(song = song, progress = 0f, isPlaying = false) }
        val songUri = Uri.parse(song.contentUriString)
        val controller = if (deck == 1) deck1Controller else deck2Controller
        val previousListener = if (deck == 1) deck1Listener else deck2Listener
        previousListener?.let { controller.player?.removeListener(it) }
        controller.loadSong(songUri)
        val newListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateDeckState(deck) { it.copy(isPlaying = isPlaying) }
                syncProgressUpdater()
            }
        }
        if (deck == 1) deck1Listener = newListener else deck2Listener = newListener
        controller.player?.addListener(newListener)
        syncProgressUpdater()
        closeSongPicker()
    }

    private fun updateDeckState(deck: Int, update: (DeckState) -> DeckState) {
        if (deck == 1) _uiState.update { it.copy(deck1 = update(it.deck1)) }
        else _uiState.update { it.copy(deck2 = update(it.deck2)) }
    }

    fun playPause(deck: Int) {
        if (deck == 1) deck1Controller.playPause() else deck2Controller.playPause()
        syncProgressUpdater()
    }
    fun seek(deck: Int, progress: Float) {
        if (deck == 1) deck1Controller.seek(progress) else deck2Controller.seek(progress)
        updateDeckState(deck) { it.copy(progress = progress.coerceIn(0f, 1f)) }
    }
    fun nudge(deck: Int, amountMs: Long) {
        if (deck == 1) deck1Controller.nudge(amountMs) else deck2Controller.nudge(amountMs)
        val controller = if (deck == 1) deck1Controller else deck2Controller
        updateDeckState(deck) { it.copy(progress = controller.getProgress()) }
    }

    fun setVolume(deck: Int, volume: Float) {
        updateDeckState(deck) { it.copy(volume = volume.coerceIn(0f, 1f)) }
        updateCrossfaderAndVolumes()
    }

    fun onCrossfaderChange(value: Float) {
        _uiState.update { it.copy(crossfaderValue = value) }
        updateCrossfaderAndVolumes()
    }

    fun setSpeed(deck: Int, speed: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        if (deck == 1) deck1Controller.setSpeed(safeSpeed) else deck2Controller.setSpeed(safeSpeed)
        updateDeckState(deck) { it.copy(speed = safeSpeed) }
    }

    private fun updateCrossfaderAndVolumes() {
        val state = _uiState.value
        val vol1Multiplier = (1f - ((state.crossfaderValue + 1f) / 2f)).coerceIn(0f, 1f)
        val vol2Multiplier = ((state.crossfaderValue + 1f) / 2f).coerceIn(0f, 1f)

        deck1Controller.setDeckVolume(state.deck1.volume * vol1Multiplier)
        deck2Controller.setDeckVolume(state.deck2.volume * vol2Multiplier)
    }

    private fun syncProgressUpdater() {
        val state = _uiState.value
        val anyPlaying = state.deck1.isPlaying || state.deck2.isPlaying
        if (!anyPlaying) {
            progressJob?.cancel()
            progressJob = null
            return
        }
        if (progressJob?.isActive == true) return
        progressJob = viewModelScope.launch {
            while (isActive) {
                val current = _uiState.value
                if (!current.deck1.isPlaying && !current.deck2.isPlaying) {
                    break
                }
                if (current.deck1.isPlaying) {
                    updateDeckState(1) { it.copy(progress = deck1Controller.getProgress()) }
                }
                if (current.deck2.isPlaying) {
                    updateDeckState(2) { it.copy(progress = deck2Controller.getProgress()) }
                }
                delay(100)
            }
            progressJob = null
        }
    }

    fun openSongPicker(deck: Int) { _uiState.update { it.copy(showSongPickerForDeck = deck) } }
    fun closeSongPicker() { _uiState.update { it.copy(showSongPickerForDeck = null) } }

    override fun onCleared() {
        super.onCleared()
        deck1Listener?.let { deck1Controller.player?.removeListener(it) }
        deck2Listener?.let { deck2Controller.player?.removeListener(it) }
        deck1Listener = null
        deck2Listener = null
        deck1Controller.release()
        deck2Controller.release()
        progressJob?.cancel()
    }
}
