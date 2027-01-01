package com.pixel.player.presentation.youtube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeAlbumFinder
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Looks up the page on YouTube Music for an album of the library. Asks for nothing before [search]. */
@HiltViewModel
class CompleteAlbumViewModel @Inject constructor(
    private val finder: dagger.Lazy<YouTubeAlbumFinder>,
    private val preferences: YouTubeMusicPreferences,
) : ViewModel() {

    val isYouTubeOn: StateFlow<Boolean> = preferences.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _results = Channel<YouTubeLoad<String?>>(Channel.CONFLATED)

    /** The browse id of the page that was found, or null for none. */
    val results: Flow<YouTubeLoad<String?>> = _results.receiveAsFlow()
    private var searchJob: Job? = null

    fun search(album: Album, songs: List<Song>) {
        if (_isSearching.value) return
        _isSearching.value = true
        searchJob = viewModelScope.launch {
            val result = loadFromYouTube { preferences.whileEnabled { finder.get().find(album, songs) } }
            _isSearching.value = false
            _results.trySend(result)
        }
    }

    /** Gives up, also a result nobody took yet, so that no page opens after the album's was left. */
    fun cancel() {
        searchJob?.cancel()
        _isSearching.value = false
        while (_results.tryReceive().isSuccess) Unit
    }
}
