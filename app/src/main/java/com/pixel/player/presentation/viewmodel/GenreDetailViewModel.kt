package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.GenreParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.foldedNameOrder
import javax.inject.Inject

enum class SortOption { ARTIST, ALBUM, TITLE }

/** Matches the name MusicRepository gives its Unknown bucket. */
private const val UNKNOWN_GENRE_NAME = "Unknown"

data class AlbumData(
    val id: Long,
    val name: String,
    val artist: String,
    val artUri: String?,
    val songs: List<Song>
)

sealed class SectionData {
    abstract val id: String

    data class ArtistSection(
        override val id: String,
        val artistName: String,
        val albums: List<AlbumData>
    ) : SectionData()

    data class AlbumSection(
        override val id: String,
        val album: AlbumData
    ) : SectionData()

    data class FlatList(
        val songs: List<Song>
    ) : SectionData() {
        override val id = "flat_list"
    }
}

/**
 * Represents a visual element in the flattened list to improve LazyColumn performance.
 */
sealed class GenreDetailListItem {
    abstract val key: String

    /** [artistIds] are the credited artists, the primary one first; the first image among theirs shows. */
    data class ArtistHeader(
        override val key: String,
        val artistName: String,
        val artistIds: List<Long>
    ) : GenreDetailListItem()

    data class AlbumHeader(
        override val key: String,
        val album: AlbumData,
        val useArtistStyle: Boolean
    ) : GenreDetailListItem()

    data class SongItem(
        override val key: String,
        val song: Song,
        val isFirstInAlbum: Boolean,
        val isLastInAlbum: Boolean,
        val isLastAlbumInSection: Boolean,
        val useArtistStyle: Boolean
    ) : GenreDetailListItem()

    data class Spacer(
        override val key: String,
        val heightDp: Int,
        val useSurfaceBackground: Boolean = false
    ) : GenreDetailListItem()

    data class Divider(
        override val key: String
    ) : GenreDetailListItem()
}

data class GenreDetailUiState(
    val genre: Genre? = null,
    val songs: List<Song> = emptyList(),
    /** The songs in the order of the rows on screen. */
    val sortedSongs: List<Song> = emptyList(),
    val displaySections: List<SectionData> = emptyList(),
    val flattenedItems: List<GenreDetailListItem> = emptyList(),
    /** Images for the artist headers by artist id. They follow after the songs. */
    val artistImages: Map<Long, String> = emptyMap(),
    val sortOption: SortOption = SortOption.ARTIST,
    val isLoadingGenreName: Boolean = false,
    val isLoadingSongs: Boolean = false,
    val loadFailed: Boolean = false
)

@HiltViewModel
class GenreDetailViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val savedStateHandle: SavedStateHandle,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(GenreDetailUiState())
    val uiState: StateFlow<GenreDetailUiState> = _uiState.asStateFlow()

    private val sortOption = MutableStateFlow(SortOption.ARTIST)

    private var loadJob: Job? = null

    init {
        loadGenreDetails()
        viewModelScope.launch {
            uiState.map { it.flattenedItems }
                .distinctUntilChanged()
                .map { items ->
                    items.filterIsInstance<GenreDetailListItem.ArtistHeader>().flatMap { it.artistIds }.distinct()
                }
                .flowOn(dispatchers.default)
                .distinctUntilChanged()
                .collectLatest(::loadArtistImages)
        }
    }

    private data class ArrangedSongs(
        val songs: List<Song>,
        val sortedSongs: List<Song>,
        val sections: List<SectionData>,
        val flattened: List<GenreDetailListItem>,
        val sortOption: SortOption
    )

    /** Loads the genre again after a failure. */
    fun retry() = loadGenreDetails()

    private fun loadGenreDetails() {
        val genreId = savedStateHandle.get<String>("genreId")
        if (genreId == null) {
            _uiState.update { it.copy(loadFailed = true) }
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingGenreName = true, isLoadingSongs = true, loadFailed = false) }

            try {
                val genre = withContext(dispatchers.default) {
                    findGenre(musicRepository.getGenres().first(), genreId) ?: fallbackGenre(genreId)
                }
                _uiState.update { it.copy(genre = genre, isLoadingGenreName = false) }

                // Kept up to date, so a song edited from this page shows its new tags right away.
                combine(
                    musicRepository.getMusicByGenre(genre.name).distinctUntilChanged(),
                    sortOption,
                    ::arrange
                ).flowOn(dispatchers.default).collect { arranged ->
                    _uiState.update {
                        it.copy(
                            songs = arranged.songs,
                            sortedSongs = arranged.sortedSongs,
                            displaySections = arranged.sections,
                            flattenedItems = arranged.flattened,
                            sortOption = arranged.sortOption,
                            isLoadingSongs = false
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.w(e, "Failed to load genre %s", genreId)
                _uiState.update {
                    it.copy(
                        loadFailed = true,
                        isLoadingGenreName = false,
                        isLoadingSongs = false
                    )
                }
            }
        }
    }

    /**
     * Shows the images of the header artists and looks up those they don't have yet. What the
     * lookup finds is stored with the artists, so it arrives through the same flow.
     */
    private suspend fun loadArtistImages(artistIds: List<Long>) {
        if (artistIds.isEmpty()) return
        try {
            coroutineScope {
                var lookup: Job? = null
                musicRepository.getArtistsByIds(artistIds).collect { artists ->
                    _uiState.update { it.copy(artistImages = artists.imagesById()) }
                    if (lookup == null) {
                        lookup = launch {
                            artistImageRepository.prefetchArtistImages(
                                artists.filter { it.effectiveImageUrl == null }.map { it.id to it.name }
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to load the artist images of a genre")
        }
    }

    private fun List<Artist>.imagesById(): Map<Long, String> = buildMap {
        this@imagesById.forEach { artist -> artist.effectiveImageUrl?.let { put(artist.id, it) } }
    }

    /**
     * Resolves the navigation argument to a library genre. Genre tiles pass an id, while song info
     * and stats pass a genre name or a song's whole genre value, such as "Alternative; Indie Rock",
     * which opens its first genre. A placeholder such as "<unknown>" holds no genre, so it opens
     * the Unknown bucket its songs are counted in.
     */
    private fun findGenre(genres: List<Genre>, genreId: String): Genre? {
        val requestedName = GenreParser.split(genreId).firstOrNull()
            ?: return genres.find { it.id == UNKNOWN_GENRE_ID }
        val requestedKey = GenreParser.key(requestedName)
        return genres.find { it.id.equals(genreId, ignoreCase = true) }
            ?: genres.find { it.id == requestedKey }
    }

    private fun fallbackGenre(genreId: String): Genre {
        val requestedName = GenreParser.split(genreId).firstOrNull()
        val name = when {
            // getMusicByGenre lists the untagged songs for the Unknown id.
            requestedName == null -> UNKNOWN_GENRE_NAME
            // A bare id such as "hip_hop" reads better with its spaces back.
            requestedName.none(Char::isWhitespace) && '_' in requestedName ->
                requestedName.replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            else -> requestedName
        }
        return Genre(
            id = if (requestedName == null) UNKNOWN_GENRE_ID else GenreParser.key(requestedName),
            name = name,
            lightColorHex = "#9E9E9E", onLightColorHex = "#000000",
            darkColorHex = "#616161", onDarkColorHex = "#FFFFFF"
        )
    }

    /**
     * Updates the sort option and re-groups the songs.
     */
    fun updateSortOption(newSort: SortOption) {
        if (sortOption.value == newSort) return
        if (loadJob?.isActive == true) _uiState.update { it.copy(isLoadingSongs = true) }
        sortOption.value = newSort
    }

    private fun arrange(songs: List<Song>, sort: SortOption): ArrangedSongs {
        val sections = buildDisplaySections(songs, sort)
        val flattened = flattenSections(sections)
        return ArrangedSongs(
            songs = songs,
            sortedSongs = flattened.mapNotNull { (it as? GenreDetailListItem.SongItem)?.song },
            sections = sections,
            flattened = flattened,
            sortOption = sort
        )
    }

    private fun List<Song>.sortedByName(name: (Song) -> String): List<Song> =
        sortedWith(compareBy(foldedNameOrder(), name))

    private fun creditedArtistIds(section: SectionData.ArtistSection): List<Long> {
        val song = section.albums.first().songs.first()
        return song.artists.sortedByDescending { it.isPrimary }.map { it.id }.ifEmpty { listOf(song.artistId) }
    }

    private fun flattenSections(sections: List<SectionData>): List<GenreDetailListItem> {
        val items = mutableListOf<GenreDetailListItem>()
        sections.forEach { section ->
            when (section) {
                is SectionData.ArtistSection -> {
                    items.add(GenreDetailListItem.ArtistHeader(
                        key = "header_${section.id}", 
                        artistName = section.artistName,
                        artistIds = creditedArtistIds(section)
                    ))
                    section.albums.forEachIndexed { albumIndex, album ->
                        if (albumIndex > 0) {
                            items.add(GenreDetailListItem.Divider("divider_${section.id}_$albumIndex"))
                        }
                        
                        items.add(GenreDetailListItem.AlbumHeader("${section.id}_album_header_${album.id}", album, true))
                        items.add(GenreDetailListItem.Spacer("${section.id}_album_spacer_${album.id}", 10, true))
                        
                        album.songs.forEachIndexed { songIndex, song ->
                            items.add(GenreDetailListItem.SongItem(
                                key = "${section.id}_${album.id}_${song.id}",
                                song = song,
                                isFirstInAlbum = songIndex == 0,
                                isLastInAlbum = songIndex == album.songs.lastIndex,
                                isLastAlbumInSection = albumIndex == section.albums.lastIndex,
                                useArtistStyle = true
                            ))
                        }
                    }
                }
                is SectionData.AlbumSection -> {
                    val album = section.album
                    items.add(GenreDetailListItem.AlbumHeader("${section.id}_album_header", album, false))
                    items.add(GenreDetailListItem.Spacer("${section.id}_album_spacer", 10, true))
                    
                    album.songs.forEachIndexed { songIndex, song ->
                        items.add(GenreDetailListItem.SongItem(
                            key = "${section.id}_${song.id}",
                            song = song,
                            isFirstInAlbum = songIndex == 0,
                            isLastInAlbum = songIndex == album.songs.lastIndex,
                            isLastAlbumInSection = true,
                            useArtistStyle = false
                        ))
                    }
                }
                is SectionData.FlatList -> {
                    section.songs.forEach { song ->
                        items.add(GenreDetailListItem.SongItem(
                            key = "flat_${song.id}",
                            song = song,
                            isFirstInAlbum = false,
                            isLastInAlbum = false,
                            isLastAlbumInSection = false,
                            useArtistStyle = false
                        ))
                    }
                }
            }
            items.add(GenreDetailListItem.Spacer("section_spacer_${section.id}", 16))
        }
        return items
    }

    private fun buildDisplaySections(songs: List<Song>, sort: SortOption): List<SectionData> {
        return when (sort) {
            SortOption.ARTIST -> {
                val sorted = songs.sortedByName { it.artist }
                val grouped = sorted.groupBy { it.artist }
                grouped.map { (artist, artistSongs) ->
                    SectionData.ArtistSection("artist_$artist", artist, groupByAlbum(artistSongs))
                }
            }
            SortOption.ALBUM -> {
                groupByAlbum(songs.sortedByName { it.album }).map { album ->
                    SectionData.AlbumSection("album_${album.id}", album)
                }
            }
            SortOption.TITLE -> {
                listOf(SectionData.FlatList(songs.sortedByName { it.title }))
            }
        }
    }

    /** By id, not by title: two artists' "Greatest Hits" are two albums. Albums keep the order of [songs]. */
    private fun groupByAlbum(songs: List<Song>): List<AlbumData> =
        songs.groupBy { it.albumId }.map { (albumId, albumSongs) ->
            val sortedAlbumSongs = albumSongs.sortedWith(
                compareBy<Song> { it.discNumber ?: 1 }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase() }
            )
            val firstSong = sortedAlbumSongs.first()
            AlbumData(
                id = albumId,
                name = firstSong.album,
                artist = firstSong.albumArtist?.takeIf { it.isNotBlank() } ?: firstSong.displayArtist,
                artUri = firstSong.albumArtUriString,
                songs = sortedAlbumSongs
            )
        }
}

