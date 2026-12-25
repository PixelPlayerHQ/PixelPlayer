package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.library.DuplicateFinder
import com.pixel.player.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class DuplicateSongsUiState(
    val isLoading: Boolean = true,
    val groups: List<DuplicateFinder.DuplicateGroup> = emptyList(),
) {
    val totalDuplicates: Int get() = groups.sumOf { it.songs.size }
}

@HiltViewModel
class DuplicateSongsViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DuplicateSongsUiState())
    val uiState: StateFlow<DuplicateSongsUiState> = _uiState.asStateFlow()

    init {
        scan()
    }

    fun scan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val groups = withContext(Dispatchers.IO) {
                DuplicateFinder.findDuplicates(
                    songs = musicRepository.getAllSongsOnce(),
                    fileSize = { song -> File(song.path).length() }
                )
            }
            _uiState.update { it.copy(isLoading = false, groups = groups) }
        }
    }
}
