package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Backs the audio output picker; the routing choice itself lives in [AudioOutputStateHolder]. */
@HiltViewModel
class AudioOutputViewModel @Inject constructor(
    private val audioOutputStateHolder: AudioOutputStateHolder,
) : ViewModel() {

    val outputs: StateFlow<List<AudioOutputDevice>> = audioOutputStateHolder.outputs

    // The player's output chip and the picker sheet can both watch at once; the holder is told
    // to stop only once neither does.
    private var activeWatchers = 0

    /** Call while the picker (or the output chip) is visible, so the list follows devices connecting or leaving. */
    fun setPickerActive(active: Boolean) {
        if (active) {
            activeWatchers++
            if (activeWatchers == 1) audioOutputStateHolder.start()
        } else if (activeWatchers > 0) {
            activeWatchers--
            if (activeWatchers == 0) audioOutputStateHolder.stop()
        }
    }

    fun selectOutput(deviceId: Int) {
        audioOutputStateHolder.select(deviceId)
    }

    override fun onCleared() {
        if (activeWatchers > 0) {
            activeWatchers = 0
            audioOutputStateHolder.stop()
        }
    }
}
