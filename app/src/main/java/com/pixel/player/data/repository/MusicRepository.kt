package com.pixel.player.data.repository

import android.net.Uri
import androidx.paging.PagingData
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchHistoryItem
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import kotlinx.coroutines.flow.Flow

interface MusicRepository {
    /**
     * Returns the list of audio files (songs) filtered by allowed directories.
     * @return Flow that emits a complete list of Song objects.
     */
    fun getAudioFiles(): Flow<List<Song>>

    /** True when the filtered library has no songs; does not load the library. */
    fun isLibraryEmpty(): Flow<Boolean>

    /**
     * Returns paginated songs for efficient display of large libraries.
     * @return Flow of PagingData<Song> for use with LazyPagingItems.
     */
    fun getPaginatedSongs(sortOption: com.pixel.player.data.model.SortOption, storageFilter: com.pixel.player.data.model.StorageFilter): Flow<PagingData<Song>>

    /**
     * Returns paginated albums for efficient display in library tabs.
     */
    fun getPaginatedAlbums(
        sortOption: com.pixel.player.data.model.SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL,
        minTracks: Int = 1
    ): Flow<PagingData<Album>>

    /**
     * Returns paginated artists for efficient display in library tabs.
     */
    fun getPaginatedArtists(
        sortOption: com.pixel.player.data.model.SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): Flow<PagingData<Artist>>

    /**
     * Returns paginated favorite songs for efficient display.
     * @return Flow of PagingData<Song> for use with LazyPagingItems.
     */
    fun getPaginatedFavoriteSongs(
        sortOption: com.pixel.player.data.model.SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): Flow<PagingData<Song>>

    /**
     * Returns a bounded favorites page without materializing the full favorites list.
     */
    suspend fun getFavoriteSongsPage(
        limit: Int,
        offset: Int,
        sortOption: com.pixel.player.data.model.SortOption = com.pixel.player.data.model.SortOption.LikedSongTitleAZ,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): List<Song>

    /**
     * Returns the count of favorite songs (reactive).
     */
    fun getFavoriteSongCountFlow(
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): Flow<Int>

    /**
     * Returns the count of songs in the library.
     * @return Flow emitting the current song count.
     */
    fun getSongCountFlow(): Flow<Int>

    /**
     * Returns the count of cloud songs in the library.
     */
    fun getCloudSongCountFlow(): Flow<Int>

    /**
     * Up to [limit] different library songs, picked at random and in library order: that is the
     * order shuffle off goes back to, so whoever plays them has to mix them.
     */
    suspend fun getRandomSongs(limit: Int): List<Song>

    /**
     * Returns a bounded song page without materializing the full library.
     */
    suspend fun getSongsPage(
        limit: Int,
        offset: Int,
        sortOption: com.pixel.player.data.model.SortOption = com.pixel.player.data.model.SortOption.SongDefaultOrder,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): List<Song>

    /**
     * Returns a bounded album page without materializing the full albums list.
     */
    suspend fun getAlbumsPage(
        limit: Int,
        offset: Int,
        sortOption: com.pixel.player.data.model.SortOption = com.pixel.player.data.model.SortOption.AlbumTitleAZ,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL,
        minTracks: Int = 1
    ): List<Album>

    /**
     * Returns a bounded artist page without materializing the full artists list.
     */
    suspend fun getArtistsPage(
        limit: Int,
        offset: Int,
        sortOption: com.pixel.player.data.model.SortOption = com.pixel.player.data.model.SortOption.ArtistNameAZ,
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): List<Artist>

    /**
     * Returns a single playable song without materializing the entire library.
     * Useful for startup and fallback playback paths.
     */
    suspend fun getFirstPlayableSong(): Song?

    /**
     * Returns the complete list of songs once.
     * @return List of Song objects.
     */
    suspend fun getAllSongsOnce(): List<Song>

    /**
     * A number that changes whenever the library's songs or its excluded folders change, for
     * callers that keep songs they read. The current one is emitted first.
     */
    val libraryVersion: Flow<Int>

    /**
     * The folders whose songs are hidden until a sync takes them out of the library. Emits the
     * current ones first, and new ones once every read of the library leaves out their songs.
     */
    val hiddenFolders: Flow<List<String>>

    /**
     * The local songs the user hid from the library, the last hidden first. Emits new ones once
     * every read of the library leaves them out.
     */
    val hiddenSongs: Flow<List<Song>>

    /**
     * Takes the local songs among [songIds] out of the library, whatever later scans find. Their
     * likes, playlist entries, plays and lyrics are kept.
     */
    suspend fun hideSongs(songIds: Collection<String>)

    /** Undoes [hideSongs]. The songs are in the library again after the next scan. */
    suspend fun showHiddenSongs(songIds: Collection<String>)

    /**
     * The songs among [songIds] that [getAllSongsOnce] would return, under the same directory
     * filter, in no particular order. Ids that are not library songs are skipped.
     */
    suspend fun getSongsByIdsOnce(songIds: Collection<String>): List<Song>

    /**
     * Returns one representative song per unique album art URI for maintenance tools that
     * operate on artwork-derived palettes.
     */
    suspend fun getDistinctAlbumArtSongs(): List<Song>

    /** How many songs [getDistinctAlbumArtSongs] returns, without reading them. */
    fun getDistinctAlbumArtCount(): Flow<Int>

    /**
     * Returns a bounded preview sample for Home without materializing the full library in UI.
     */
    fun getHomeMixPreviewSongs(limit: Int): Flow<List<Song>>

    /**
     * Returns the complete list of albums once.
     * @return List of Album objects.
     */
    suspend fun getAllAlbumsOnce(
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL,
        minTracks: Int = 1
    ): List<Album>

    /**
     * Returns the complete list of artists once.
     * @return List of Artist objects.
     */
    suspend fun getAllArtistsOnce(): List<Artist>

    /**
     * Returns a specific album by its ID.
     * @param id The album ID.
     * @return Flow that emits the Album object, or null if not found.
     */
    fun getAlbumById(id: Long): Flow<Album?>

    /**
     * The albums among [albumIds] that the library shows, in no particular order. An album whose
     * songs are all in hidden folders is not among them.
     */
    fun getAlbumsByIds(albumIds: Collection<Long>): Flow<List<Album>>

    /**
     * Returns the filtered list of artists.
     * @return Flow that emits a complete list of Artist objects.
     */

    /**
     * Returns the list of songs for a specific album (NOT paginated, for the playback queue).
     * @param albumId The album ID.
     * @return Flow that emits a list of Song objects belonging to the album.
     */
    fun getSongsForAlbum(albumId: Long): Flow<List<Song>>

    /**
     * Returns the list of songs for a specific artist (NOT paginated, for the playback queue):
     * every song where the artist is a track artist or the album artist, regardless of the
     * "Group by Album Artist" setting, which only affects the Artists tab.
     * @param artistId The artist ID.
     * @return Flow that emits a list of Song objects belonging to the artist.
     */
    fun getSongsForArtist(artistId: Long): Flow<List<Song>>

    /**
     * Returns a list of songs by their IDs.
     * @param songIds List of song IDs.
     * @return Flow that emits a list of Song objects matching the IDs, in the same order.
     */
    fun getSongsByIds(songIds: List<String>): Flow<List<Song>>

    /**
     * Returns a song by its file path.
     * @param path The file path.
     * @return The Song object, or null if not found.
     */
    suspend fun getSongByPath(path: String): Song?

    /**
     * Returns all unique directories that contain audio files.
     * This is mainly used for the initial directory setup.
     * It also handles the initial save of allowed directories on first run.
     * @return Set of unique directory paths.
     */
    suspend fun getAllUniqueAudioDirectories(): Set<String>

    fun getAllUniqueAlbumArtUris(): Flow<List<Uri>>

    /**
     * Songs matching [query], the best [limit] of those that pass the filters: the title [query]
     * first, then titles that start with it. Like every search here it ignores case and accents.
     */
    fun searchSongs(
        query: String,
        storageFilter: StorageFilter = StorageFilter.ALL,
        favoritesOnly: Boolean = false,
        limit: Int = SearchFilterType.ALL.songLimit
    ): Flow<List<Song>>
    fun searchAlbums(
        query: String,
        minTracks: Int = 1,
        storageFilter: StorageFilter = StorageFilter.ALL
    ): Flow<List<Album>>
    fun searchArtists(
        query: String,
        minTracks: Int = 1,
        storageFilter: StorageFilter = StorageFilter.ALL
    ): Flow<List<Artist>>
    suspend fun searchPlaylists(query: String): List<Playlist>
    fun searchAll(query: String, filterType: SearchFilterType): Flow<List<SearchResultItem>>

    suspend fun addSearchHistoryItem(query: String)
    suspend fun getRecentSearchHistory(limit: Int): List<SearchHistoryItem>
    suspend fun deleteSearchHistoryItemByQuery(query: String)
    suspend fun clearSearchHistory()

    /**
     * Returns the list of songs for a specific genre (placeholder implementation).
     * @param genreId The genre ID (e.g., "pop", "rock").
     * @return Flow that emits a list of Song objects (simulated for this genre).
     */
    fun getMusicByGenre(genreId: String): Flow<List<Song>>

    /**
     * Toggles the favorite status of a song.
     * @param songId The song ID.
     * @return The new favorite status (true if favorite, false otherwise).
     */
    suspend fun toggleFavoriteStatus(songId: String): Boolean

    /**
     * Explicitly sets the favorite status of a song.
     * @param songId The song ID.
     * @param isFavorite Target status.
     * @return False when the song can't be liked: nothing is known about it.
     */
    suspend fun setFavoriteStatus(songId: String, isFavorite: Boolean): Boolean

    /**
     * Takes the songs of YouTube Music among [songs] into the library. Call it before liking them
     * or putting them in a playlist wherever more than their ids is at hand: an id alone only works
     * as long as the song is remembered.
     */
    suspend fun saveStreamedSongs(songs: Collection<Song>)

    /** [setFavoriteStatus] for many songs, with one write for all that are on the device. */
    suspend fun setFavoriteStatuses(songIds: Collection<String>, isFavorite: Boolean)

    /**
     * Returns favorite song IDs directly from Room (favorites table).
     */
    suspend fun getFavoriteSongIdsOnce(): Set<String>

    /**
     * Reactive stream of favorite song IDs from Room favorites table.
     */
    fun getFavoriteSongIdsFlow(): Flow<Set<String>>

    /** The liked songs in the user's own order, again whenever it or the songs change. */
    fun getFavoriteSongOrderFlow(): Flow<List<Long>>

    /** Puts the liked songs in the order of [shownSongIds]; the ones missing from it keep their place. */
    suspend fun reorderFavoriteSongs(shownSongIds: List<Long>)

    /**
     * Returns a specific song by its ID.
     * @param songId The song ID.
     * @return Flow that emits the Song object, or null if not found.
     */
    fun getSong(songId: String): Flow<Song?>
    fun getArtistById(artistId: Long): Flow<Artist?>

    /** The artists among [artistIds] that are in the library, in no particular order. */
    fun getArtistsByIds(artistIds: Collection<Long>): Flow<List<Artist>>

    /**
     * The artist an album is credited to: its album artist or, without that tag, its display artist.
     * Null when that is no artist of the library, as for an untagged compilation.
     */
    fun getAlbumArtist(albumId: Long): Flow<Artist?>
    suspend fun getArtistIdByName(name: String): Long?
    fun getArtistsForSong(songId: Long): Flow<List<Artist>>

    /**
     * Returns the list of genres, either mocked or read from metadata.
     * @return Flow that emits a list of Genre objects.
     */
    fun getGenres(): Flow<List<com.pixel.player.data.model.Genre>>

    suspend fun resolveLyrics(
        song: Song,
        sourcePreference: LyricsSourcePreference,
        embeddedFallback: com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
    ): com.pixel.player.data.model.LyricsResolution

    /** The lyrics [song] has without a request, from the sources ranked above an online search. */
    suspend fun findOfflineLyrics(song: Song, sourcePreference: LyricsSourcePreference): OfflineLyrics

    /** The lyrics [song] shows now under the user's source priority, as far as no request is needed. */
    suspend fun currentLyrics(song: Song): Lyrics?

    /** Fetches lyrics online and saves them as the user's choice in place of the [replaced] ones. */
    suspend fun getLyricsFromRemote(song: Song, replaced: Lyrics?): Result<Pair<Lyrics, String>>

    /**
     * Search for lyrics remotely, less specific than `getLyricsFromRemote` but more lenient
     * @param song The song to search lyrics for
     * @return The search query and the results
     */
    suspend fun searchRemoteLyrics(song: Song): Result<Pair<String, List<LyricsSearchResult>>>

    /** The composers in the file of [song] that lyrics can be searched for instead of its artist. */
    suspend fun composersOf(song: Song): List<String>

    /**
     * Search for lyrics remotely using query provided, and not use song metadata
     * @param query The query for searching, typically song title and artist name
     * @return The search query and the results
     */
    suspend fun searchRemoteLyricsByQuery(title: String, artist: String? = null): Result<Pair<String, List<LyricsSearchResult>>>

    /**
     * Saves lyrics the user imported or edited; no automatic source replaces them. The song's sync
     * offset stays only when they have the same times as the [replaced] lyrics the song showed.
     */
    suspend fun updateLyrics(songId: String, lyrics: String, replaced: Lyrics?)

    /** Like [updateLyrics], for lyrics the user picked from an online search. */
    suspend fun savePickedLyrics(songId: String, lyrics: String, replaced: Lyrics?)

    suspend fun resetLyrics(songId: String)

    suspend fun resetAllLyrics()

    fun getMusicFolders(
        storageFilter: com.pixel.player.data.model.StorageFilter = com.pixel.player.data.model.StorageFilter.ALL
    ): Flow<List<com.pixel.player.data.model.MusicFolder>>

    /** Whether [getMusicFolders] has the folder at [path], without reading the whole library. */
    suspend fun hasMusicFolder(path: String): Boolean

    /** Deletes songs whose files are gone, with their likes and lyrics. */
    suspend fun deleteSongs(songIds: List<Long>)

    suspend fun getSongIdsSorted(
        sortOption: com.pixel.player.data.model.SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Long>

    suspend fun getFavoriteSongIdsSorted(
        sortOption: com.pixel.player.data.model.SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Long>

    /**
     * Resolves the unified-table song id for a content URI. Returns null if no
     * matching row exists. Used by locate-current-song to recover from playback
     * sessions where `Song.id` is a non-numeric source-specific string.
     */
    suspend fun getSongIdByContentUri(contentUri: String): Long?
}
