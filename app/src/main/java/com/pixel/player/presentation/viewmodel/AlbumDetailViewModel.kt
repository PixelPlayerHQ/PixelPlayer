package com.pixel.player.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

data class AlbumDetailUiState(
    val album: Album? = null,
    val songs: List<Song> = emptyList(),
    val isLoading: Boolean = false,
    /** The album left the library while the page was open. */
    val isRemoved: Boolean = false,
    val error: String? = null
)

private val albumTrackOrder = compareBy<Song> { it.discNumber ?: 1 }
    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
    .thenBy { it.title.lowercase() }

@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val cloudOfflineRepository: CloudOfflineRepository,
    private val mixPreferences: MixPreferences,
    private val themeStateHolder: ThemeStateHolder,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumDetailUiState())
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    /** The album's songs that are downloaded; an album without cloud songs watches nothing. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val completedOfflineUris: StateFlow<Set<String>> = uiState
        .map { state -> CloudOfflineRepository.downloadCandidates(state.songs).map(Song::contentUriString) }
        .distinctUntilChanged()
        .flatMapLatest(cloudOfflineRepository::observeDownloaded)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val excludedAlbumIds: StateFlow<Set<Long>> = mixPreferences.excludedAlbumIdsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleAlbumMixExclusion(albumId: Long) {
        viewModelScope.launch {
            mixPreferences.toggleAlbumExcludedFromMix(albumId)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val albumArtist: StateFlow<Artist?> = uiState
        .map { it.album?.id }
        .distinctUntilChanged()
        .flatMapLatest { albumId ->
            if (albumId == null) flowOf(null) else musicRepository.getAlbumArtist(albumId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var loadedAlbumId: Long? = null
    private var loadJob: Job? = null
    /** The songs the page showed last, to find the album again after a rename. */
    private var lastSongs: List<Song> = emptyList()

    init {
        val albumIdString: String? = savedStateHandle.get("albumId")
        if (albumIdString != null) {
            val albumId = albumIdString.toLongOrNull()
            if (albumId != null) {
                loadAlbumData(albumId)
            } else {
                _uiState.update { it.copy(error = context.getString(R.string.invalid_album_id), isLoading = false) }
            }
        } else {
            _uiState.update { it.copy(error = context.getString(R.string.album_id_not_found), isLoading = false) }
        }
    }

    private fun loadAlbumData(id: Long) {
        loadedAlbumId = id
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                combine(
                    musicRepository.getAlbumById(id),
                    musicRepository.getSongsForAlbum(id),
                    ::Pair
                ).collect { (album, songs) ->
                    if (album == null) {
                        onAlbumMissing(id)
                    } else {
                        if (songs.isNotEmpty()) lastSongs = songs
                        if (_uiState.value.album == null) awaitColors(album)
                        _uiState.value = AlbumDetailUiState(album = album, songs = songs.sortedWith(albumTrackOrder))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = context.getString(R.string.error_loading_album, e.localizedMessage ?: ""),
                        isLoading = false
                    )
                }
            }
        }
    }

    /**
     * Gives the colors of the cover a moment to be made, so that the page opens in them instead of
     * changing all of its colors at once. A cover that takes longer still gets them.
     */
    private suspend fun awaitColors(album: Album) {
        val artworkUri = album.albumArtUriString?.takeIf { it.isNotBlank() } ?: return
        val colors = viewModelScope.launch { themeStateHolder.loadAlbumColorScheme(artworkUri) }
        withTimeoutOrNull(COLORS_WAIT_MS) { colors.join() }
    }

    /** Follows a renamed album to its new id. Without one an open page has nothing left to show. */
    private suspend fun onAlbumMissing(id: Long) {
        if (_uiState.value.album == null) {
            _uiState.update { it.copy(error = context.getString(R.string.album_not_found), isLoading = false) }
            return
        }
        val newId = musicRepository.findRenamedId(id, lastSongs) { it.albumId }
        if (newId == null) {
            _uiState.update { it.copy(isLoading = false, isRemoved = true) }
        } else {
            // A page restored after process death loads the new album too.
            savedStateHandle["albumId"] = newId.toString()
            loadAlbumData(newId)
        }
    }

    /** Re-attempts loading the album after a failure (wired to the error-state retry button). */
    fun retry() {
        loadedAlbumId?.let { loadAlbumData(it) }
    }

    fun update(songs: List<Song>) {
        _uiState.update {
            it.copy(
                isLoading = false,
                songs = songs
            )
        }
    }

    fun downloadAlbum(songs: List<Song>) {
        viewModelScope.launch { cloudOfflineRepository.enqueueAll(songs) }
    }

    fun removeAlbumDownloads(songs: List<Song>) {
        val sourceUris = songs.filter(CloudOfflineRepository::isCloudSong).mapTo(HashSet()) { it.contentUriString }
        viewModelScope.launch { cloudOfflineRepository.removeAll(sourceUris::contains) }
    }

    private companion object {
        const val COLORS_WAIT_MS = 250L
    }
}
