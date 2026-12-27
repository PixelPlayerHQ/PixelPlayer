package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.LyricsLineLook
import com.pixel.player.data.preferences.LyricsTypography
import com.pixel.player.data.preferences.LyricsTypographyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class LyricsTypographyViewModel @Inject constructor(
    private val repository: LyricsTypographyRepository
) : ViewModel() {

    val typography: StateFlow<LyricsTypography> = repository.typographyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LyricsTypography())

    fun updateUpcoming(transform: (LyricsLineLook) -> LyricsLineLook) =
        update { it.copy(upcoming = transform(it.upcoming)) }

    fun updateCurrent(transform: (LyricsLineLook) -> LyricsLineLook) =
        update { it.copy(current = transform(it.current)) }

    fun setCurrentExtraSize(extraSizeSp: Float) = update { it.copy(currentExtraSizeSp = extraSizeSp) }

    fun reset() = update { LyricsTypography() }

    private fun update(transform: (LyricsTypography) -> LyricsTypography) {
        viewModelScope.launch { repository.update(transform) }
    }
}
