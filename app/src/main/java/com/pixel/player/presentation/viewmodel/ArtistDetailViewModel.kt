package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.CustomArtistImageResult
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.foldedNameOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import com.pixel.player.di.DispatcherProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Holds the full UI state for ArtistDetailScreen.
 *
 * [effectiveImageUrl] is the image to display. The songs don't wait for it: an image the library
 * doesn't have yet follows when it is found.
 *
 * [isRemoved] is set when the artist left the library while the page was open.
 *
 * [albumsCollapsedByDefault] is the "start with albums collapsed" preference, read once per load
 * and set in the same update as [albumSections], so the first frame never shows them expanded.
 */
data class ArtistDetailUiState(
    val artist: Artist? = null,
    val songs: List<Song> = emptyList(),
    val albumSections: List<ArtistAlbumSection> = emptyList(),
    val albumsCollapsedByDefault: Boolean = false,
    val effectiveImageUrl: String? = null,
    val isLoading: Boolean = false,
    val isRemoved: Boolean = false,
    val error: String? = null
)

@Immutable
data class ArtistAlbumSection(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val albumArtUriString: String?,
    val songs: List<Song>,
    /** The genre most of the album's tracks share, or null when none is tagged. */
    val genre: String? = null
) {
    /** Whether any track is numbered. */
    val hasTrackNumbers: Boolean = songs.any { it.trackNumber > 0 }
}

@HiltViewModel
class ArtistDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val cloudOfflineRepository: CloudOfflineRepository,
    val themeStateHolder: ThemeStateHolder,
    private val dispatchers: DispatcherProvider,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(ArtistDetailUiState())
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    /** The artist's songs that are downloaded; an artist without server songs watches nothing. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val completedOfflineUris: StateFlow<Set<String>> = uiState
        .map { it.songs }
        .distinctUntilChanged()
        .map { songs -> CloudOfflineRepository.downloadCandidates(songs).map(Song::contentUriString) }
        .distinctUntilChanged()
        .flatMapLatest(cloudOfflineRepository::observeDownloaded)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * Color scheme for the current artist image. If it was made before, it is set before [uiState]
     * marks [ArtistDetailUiState.isLoading] = false, so the screen has the correct palette
     * on its very first composition — no flash from system colors.
     *
     * Consumers should read this directly instead of calling [ThemeStateHolder.getAlbumColorSchemeFlow]
     * in order to avoid the initial-null-emission that causes the flash.
     */
    private val _artistColorScheme = MutableStateFlow<ColorSchemePair?>(null)
    val artistColorScheme: StateFlow<ColorSchemePair?> = _artistColorScheme.asStateFlow()

    /**
     * Album sections the user expanded or collapsed on this visit, by [collapseKey]. Sections not
     * listed follow [ArtistDetailUiState.albumsCollapsedByDefault] (see [isAlbumSectionExpanded]).
     * Held here rather than in the screen so the choice survives configuration changes and
     * coming back from another destination.
     */
    private val _albumExpansionOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val albumExpansionOverrides: StateFlow<Map<String, Boolean>> = _albumExpansionOverrides.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** Texts to show as a toast. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var currentLoadJob: Job? = null
    private var loadedArtistId: Long? = null
    /** The songs the page showed last, to find the artist again after a rename. */
    private var lastSongs: List<Song> = emptyList()

    init {
        savedStateHandle.getStateFlow<String?>("artistId", null)
            .onEach { idString ->
                if (idString != null) {
                    val artistId = idString.toLongOrNull()
                    if (artistId != null) {
                        loadArtistData(artistId)
                    } else {
                        _uiState.update { it.copy(error = context.getString(R.string.invalid_artist_id), isLoading = false) }
                    }
                } else {
                    _uiState.update { it.copy(error = context.getString(R.string.artist_id_not_found), isLoading = false) }
                }
            }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            _uiState.map { it.artist }.distinctUntilChanged().collectLatest { artist ->
                if (artist != null) completeImage(artist)
            }
        }
    }

    private fun loadArtistData(id: Long) {
        loadedArtistId = id
        currentLoadJob?.cancel()
        currentLoadJob = viewModelScope.launch {
            Timber.tag("ArtistDebug").d("loadArtistData: id=$id")
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                // "Start with": a page that is already open keeps its layout if the setting changes.
                val albumsCollapsedByDefault =
                    userPreferencesRepository.artistAlbumsCollapsedByDefaultFlow.first()

                combine(
                    musicRepository.getArtistById(id),
                    // A sync writes the songs table many times without changing these.
                    combine(
                        musicRepository.getSongsForArtist(id).distinctUntilChanged(),
                        userPreferencesRepository.groupLocalAlbumsByTitleFlow
                    ) { songs, groupLocalAlbumsByTitle ->
                        songs to buildAlbumSections(songs, groupLocalAlbumsByTitle)
                    }.flowOn(dispatchers.default),
                    ::Pair
                ).collect { (artist, songsWithSections) ->
                    val (songs, albumSections) = songsWithSections
                    // The library keeps the row of an artist with a custom photo, also without songs.
                    if (artist == null || (songs.isEmpty() && lastSongs.isNotEmpty())) {
                        onArtistMissing(id)
                        return@collect
                    }
                    if (songs.isNotEmpty()) lastSongs = songs

                    val orderedSongs = albumSections.flatMap { it.songs }
                    showCachedColors(artist)
                    pruneAlbumExpansionOverrides(albumSections)
                    _uiState.update { state ->
                        ArtistDetailUiState(
                            artist = artist,
                            songs = orderedSongs,
                            albumSections = albumSections,
                            albumsCollapsedByDefault = albumsCollapsedByDefault,
                            effectiveImageUrl = artist.effectiveImageUrl
                                // Found meanwhile and not stored with the artist yet.
                                ?: state.effectiveImageUrl.takeIf { state.artist == artist }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = context.getString(R.string.error_loading_artist, e.localizedMessage ?: ""),
                        isLoading = false
                    )
                }
            }
        }
    }

    /** Follows a renamed artist to its new id. Without one an open page has nothing left to show. */
    private suspend fun onArtistMissing(id: Long) {
        if (_uiState.value.artist == null) {
            _uiState.update {
                it.copy(error = context.getString(R.string.could_not_find_artist), isLoading = false)
            }
            return
        }
        // On an artist's page there are also songs by others that it is only a guest on.
        val newId = musicRepository.findRenamedId(id, lastSongs.filter { it.artistId == id }) { it.artistId }
        if (newId == null) {
            _uiState.update { it.copy(isLoading = false, isRemoved = true) }
        } else {
            // Loads the new artist, also when the page is restored after process death.
            savedStateHandle["artistId"] = newId.toString()
        }
    }

    /** The shown colors stay until those of a new image are ready, see [completeImage]. */
    private suspend fun showCachedColors(artist: Artist) {
        val imageUrl = artist.effectiveImageUrl
        if (imageUrl == _uiState.value.effectiveImageUrl) return
        if (imageUrl == null) {
            if (artist != _uiState.value.artist) _artistColorScheme.value = null
        } else {
            themeStateHolder.getCachedColorScheme(imageUrl)?.let { _artistColorScheme.value = it }
        }
    }

    /** Finds the image and the colors the library doesn't have yet. */
    private suspend fun completeImage(artist: Artist) {
        try {
            val imageUrl = artist.effectiveImageUrl
                ?: artistImageRepository.getEffectiveArtistImageUrl(artist.id, artist.name)
                ?: return
            _uiState.update { if (it.artist == artist) it.copy(effectiveImageUrl = imageUrl) else it }
            val colorScheme = themeStateHolder.getOrGenerateColorScheme(imageUrl)
            if (_uiState.value.artist == artist) _artistColorScheme.value = colorScheme
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to load the image of artist %d", artist.id)
        }
    }

    /** Re-attempts loading the artist after a failure (wired to the error-state retry button). */
    fun retry() {
        loadedArtistId?.let { loadArtistData(it) }
    }

    /**
     * Stores the picture the user chose for the artist. The page then gets it from the library.
     */
    fun setCustomImage(sourceUri: Uri) {
        // The artist may not be loaded yet when Android closed the app behind the photo picker.
        val artistId = loadedArtistId ?: return
        viewModelScope.launch {
            val message = when (artistImageRepository.setCustomArtistImage(artistId, sourceUri)) {
                CustomArtistImageResult.SAVED -> return@launch
                CustomArtistImageResult.TOO_LARGE -> R.string.artist_page_photo_too_large
                CustomArtistImageResult.UNREADABLE -> R.string.artist_page_photo_unreadable
            }
            _messages.send(context.getString(message))
        }
    }

    /** Goes back to the image from the artist's folder or Deezer. */
    fun clearCustomImage() {
        val artistId = _uiState.value.artist?.id ?: return
        viewModelScope.launch { artistImageRepository.clearCustomArtistImage(artistId) }
    }

    /** Downloads those of [songs] that aren't yet. While the queue is paused, they wait in it. */
    fun downloadSongs(songs: List<Song>) {
        viewModelScope.launch {
            val count = cloudOfflineRepository.enqueueAll(songs)
            if (count > 0 && cloudOfflineRepository.isPaused.first()) {
                _messages.send(
                    context.resources.getQuantityString(R.plurals.download_queued_while_paused, count, count)
                )
            }
        }
    }

    fun removeDownloads(songs: List<Song>) {
        val sourceUris = songs.filter(CloudOfflineRepository::isCloudSong).mapTo(HashSet()) { it.contentUriString }
        viewModelScope.launch { cloudOfflineRepository.removeAll(sourceUris::contains) }
    }

    fun removeSongFromAlbumSection(songId: String) {
        val updatedState = _uiState.updateAndGet { currentState ->
            val updatedAlbumSections = currentState.albumSections.map { section ->
                val updatedSongs = section.songs.filterNot { it.id == songId }
                section.copy(songs = updatedSongs)
            }.filter { it.songs.isNotEmpty() }

            currentState.copy(
                albumSections = updatedAlbumSections,
                songs = currentState.songs.filterNot { it.id == songId }
            )
        }
        pruneAlbumExpansionOverrides(updatedState.albumSections)
    }

    /** Expands or collapses one album section, keyed by [collapseKey], for the rest of this visit. */
    fun setAlbumSectionExpanded(sectionKey: String, expanded: Boolean) {
        _albumExpansionOverrides.update { it + (sectionKey to expanded) }
    }

    /** Expands or collapses every album section of the artist ("Expand all" / "Collapse all"). */
    fun setAllAlbumSectionsExpanded(expanded: Boolean) {
        _albumExpansionOverrides.value = _uiState.value.albumSections
            .filter { it.songs.isNotEmpty() }
            .associate { it.collapseKey() to expanded }
    }

    /** Drops the choices made for albums the artist no longer has. */
    private fun pruneAlbumExpansionOverrides(sections: List<ArtistAlbumSection>) {
        val currentKeys = sections.mapTo(HashSet()) { it.collapseKey() }
        _albumExpansionOverrides.update { overrides -> overrides.filterKeys { it in currentKeys } }
    }
}

private val songDisplayComparator = compareBy<Song> { it.discNumber ?: 1 }
    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
    .thenBy { it.title.lowercase() }

internal fun buildAlbumSections(
    songs: List<Song>,
    groupLocalAlbumsByTitle: Boolean = false
): List<ArtistAlbumSection> {
    if (songs.isEmpty()) return emptyList()

    val sections = songs
        .groupBy { song ->
            val title = if (groupLocalAlbumsByTitle && LocalArtworkUri.isLikelyLocalMedia(song.contentUriString)) {
                song.album.trim().lowercase()
            } else {
                song.album
            }
            song.albumId to title
        }
        .map { (key, albumSongs) ->
            val sortedSongs = albumSongs.sortedWith(songDisplayComparator)
            val albumYear = albumSongs.mapNotNull { song -> song.year.takeIf { it > 0 } }.maxOrNull()
            val albumArtUri = albumSongs.firstNotNullOfOrNull { it.albumArtUriString }
            ArtistAlbumSection(
                albumId = key.first,
                title = albumSongs.first().album.ifBlank { "Unknown Album" },
                year = albumYear,
                albumArtUriString = albumArtUri,
                songs = sortedSongs,
                // Track order settles ties, so a two-genre album shows its first track's genre.
                genre = GenreParser.dominantGenre(sortedSongs.map { it.genre })
            )
        }

    val (withYear, withoutYear) = sections.partition { it.year != null }
    val byTitle = compareBy<ArtistAlbumSection, String>(foldedNameOrder()) { it.title }
    val withYearSorted = withYear.sortedWith(
        compareByDescending<ArtistAlbumSection> { it.year ?: Int.MIN_VALUE }.then(byTitle)
    )
    val withoutYearSorted = withoutYear.sortedWith(byTitle)

    return withYearSorted + withoutYearSorted
}
