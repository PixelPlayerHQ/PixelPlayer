package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HiddenSongsViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val syncManager: SyncManager,
    @AppScope private val appScope: CoroutineScope
) : ViewModel() {

    /** Null until they are read. */
    val songs: StateFlow<ImmutableList<Song>?> = musicRepository.hiddenSongs
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Goes on when the user leaves the page: only the scan brings the songs back. */
    fun showAgain(songs: List<Song>) {
        appScope.launch {
            musicRepository.showHiddenSongs(songs.map { it.id })
            syncManager.forceRefresh()
        }
    }
}
