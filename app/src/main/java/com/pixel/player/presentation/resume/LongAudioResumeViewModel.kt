package com.pixel.player.presentation.resume

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.LongAudioResumeMode
import com.pixel.player.data.preferences.LongAudioResumePreferences
import com.pixel.player.data.preferences.LongAudioResumeSettings
import com.pixel.player.data.resume.LongAudioPrompt
import com.pixel.player.data.resume.LongAudioResumeController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LongAudioResumeViewModel @Inject constructor(
    private val preferences: LongAudioResumePreferences,
    private val controller: LongAudioResumeController
) : ViewModel() {

    val settings: StateFlow<LongAudioResumeSettings> = preferences.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LongAudioResumeSettings())

    val prompt: StateFlow<LongAudioPrompt?> = controller.prompt

    fun continueFromPrompt() = controller.continueFromPrompt()

    fun startOver() = controller.startOver()

    fun setMode(mode: LongAudioResumeMode) {
        viewModelScope.launch { preferences.setMode(mode) }
    }

    fun setMinMinutes(minutes: Int) {
        viewModelScope.launch { preferences.setMinMinutes(minutes) }
    }

    fun setRewindSeconds(seconds: Int) {
        viewModelScope.launch { preferences.setRewindSeconds(seconds) }
    }
}
