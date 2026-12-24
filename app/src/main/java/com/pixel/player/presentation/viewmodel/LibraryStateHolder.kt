package com.pixel.player.presentation.viewmodel

import android.content.ComponentCallbacks2
import android.os.Trace
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val ENABLE_FOLDERS_STORAGE_FILTER = false
/** [com.pixel.player.data.model.Genre.id] of the bucket for songs without a genre tag. */
internal const val UNKNOWN_GENRE_ID = "unknown"

/**
 * Orders genres for the Library's Genres tab. The Unknown bucket (songs without a genre tag)
 * always stays last, whatever the sort.
 */
internal fun sortGenresList(genres: List<Genre>, sortOption: SortOption): List<Genre> {
    val (unknown, known) = genres.partition { it.id == UNKNOWN_GENRE_ID }
    val byName = compareBy<Genre, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
    val sorted = when (sortOption) {
        SortOption.GenreNameZA -> known.sortedWith(
            compareByDescending<Genre, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
        )
        SortOption.GenreSongCountDesc -> known.sortedWith(
            compareByDescending<Genre> { it.songCount }.then(byName)
        )
        SortOption.GenreSongCountAsc -> known.sortedWith(
            compareBy<Genre> { it.songCount }.then(byName)
        )
        else -> known.sortedWith(byName)
    }
    return sorted + unknown
}

/** The Genres tab's list together with the sort it was ordered by. */
@Immutable
data class LibraryGenresState(
    val genres: ImmutableList<Genre>,
    val sortOption: SortOption
)

/**
 * Manages the data state of the music library: Songs, Albums, Artists, Folders.
 * Handles loading from Repository and applying SortOptions.
 */
@Singleton
class LibraryStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository
) {

    private val _allSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val allSongs = _allSongs.asStateFlow()

    private val _allSongsById = MutableStateFlow<Map<String, Song>>(emptyMap())
    val allSongsById = _allSongsById.asStateFlow()

    // Bounded LRU cache of recently resolved/played songs so playback, sleep timer, and folder
    // hydration avoid keeping an eager full-library Song map (25-45 MB on large libraries) in RAM.
    private val recentSongsCacheLock = Any()
    private val recentSongsCache = object : LinkedHashMap<String, Song>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>?): Boolean =
            size > MAX_RECENT_SONG_CACHE_SIZE
    }

    fun lookupCachedSong(id: String): Song? {
        _allSongsById.value[id]?.let { return it }
        return synchronized(recentSongsCacheLock) { recentSongsCache[id] }
    }

    fun cacheSongs(songs: Collection<Song>) {
        if (songs.isEmpty()) return
        synchronized(recentSongsCacheLock) {
            for (song in songs) {
                recentSongsCache[song.id] = song
            }
        }
    }

    /** Forgets the cached songs once a sync may have changed their tags, artwork or file name. */
    fun clearCachedSongs() {
        synchronized(recentSongsCacheLock) { recentSongsCache.clear() }
    }

    fun snapshotCachedSongsById(): Map<String, Song> {
        val fullMap = _allSongsById.value
        if (fullMap.isNotEmpty()) return fullMap
        return synchronized(recentSongsCacheLock) {
            if (recentSongsCache.isEmpty()) emptyMap() else HashMap(recentSongsCache)
        }
    }

    private val _albums = MutableStateFlow<ImmutableList<Album>>(persistentListOf())
    val albums = _albums.asStateFlow()

    private val _artists = MutableStateFlow<ImmutableList<Artist>>(persistentListOf())
    val artists = _artists.asStateFlow()

    private val _musicFolders = MutableStateFlow<ImmutableList<MusicFolder>>(persistentListOf())
    val musicFolders = _musicFolders.asStateFlow()

    private val _isLoadingLibrary = MutableStateFlow(false)
    val isLoadingLibrary = _isLoadingLibrary.asStateFlow()

    private val _isLoadingCategories = MutableStateFlow(false)
    val isLoadingCategories = _isLoadingCategories.asStateFlow()

    private val _currentSongSortOption = MutableStateFlow<SortOption>(SortOption.SongDefaultOrder)
    val currentSongSortOption = _currentSongSortOption.asStateFlow()

    private val _currentStorageFilter = MutableStateFlow(com.pixel.player.data.model.StorageFilter.ALL)
    val currentStorageFilter = _currentStorageFilter.asStateFlow()

    /**
     * Effective storage filter that accounts for the "hide local media" preference.
     * When hideLocalMedia is true, forces ONLINE filter (excludes source_type = 0).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val effectiveStorageFilter: kotlinx.coroutines.flow.Flow<com.pixel.player.data.model.StorageFilter> =
        kotlinx.coroutines.flow.combine(
            _currentStorageFilter,
            userPreferencesRepository.hideLocalMediaFlow
        ) { filter, hideLocal ->
            if (hideLocal) com.pixel.player.data.model.StorageFilter.ONLINE else filter
        }

    private fun effectiveFoldersStorageFilter(
        selectedFilter: com.pixel.player.data.model.StorageFilter
    ): com.pixel.player.data.model.StorageFilter {
        return if (ENABLE_FOLDERS_STORAGE_FILTER) {
            selectedFilter
        } else {
            com.pixel.player.data.model.StorageFilter.OFFLINE
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val songsPagingFlow: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Song>> =
        kotlinx.coroutines.flow.combine(_currentSongSortOption, effectiveStorageFilter) { sort, filter ->
            sort to filter
        }.flatMapLatest { (sortOption, filter) ->
            musicRepository.getPaginatedSongs(sortOption, filter)
        }
        .flowOn(Dispatchers.IO)

    private val _currentAlbumSortOption = MutableStateFlow<SortOption>(SortOption.AlbumTitleAZ)
    val currentAlbumSortOption = _currentAlbumSortOption.asStateFlow()

    private val _currentArtistSortOption = MutableStateFlow<SortOption>(SortOption.ArtistNameAZ)
    val currentArtistSortOption = _currentArtistSortOption.asStateFlow()

    private val _currentFolderSortOption = MutableStateFlow<SortOption>(SortOption.FolderNameAZ)
    val currentFolderSortOption = _currentFolderSortOption.asStateFlow()

    private val _currentFolderSongSortOption = MutableStateFlow<SortOption>(SortOption.FolderSongTitleAZ)
    val currentFolderSongSortOption = _currentFolderSongSortOption.asStateFlow()

    private val _currentFavoriteSortOption = MutableStateFlow<SortOption>(SortOption.LikedSongDateLiked)
    val currentFavoriteSortOption = _currentFavoriteSortOption.asStateFlow()

    private val _currentGenreSortOption = MutableStateFlow<SortOption>(SortOption.GenreNameAZ)
    val currentGenreSortOption = _currentGenreSortOption.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val albumsPagingFlow: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Album>> =
        kotlinx.coroutines.flow.combine(
            _currentAlbumSortOption,
            effectiveStorageFilter,
            userPreferencesRepository.minTracksPerAlbumFlow
        ) { sort, filter, minTracks ->
            Triple(sort, filter, minTracks)
        }.flatMapLatest { (sortOption, filter, minTracks) ->
            musicRepository.getPaginatedAlbums(sortOption, filter, minTracks)
        }
        .flowOn(Dispatchers.IO)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val artistsPagingFlow: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Artist>> =
        kotlinx.coroutines.flow.combine(_currentArtistSortOption, effectiveStorageFilter) { sort, filter ->
            sort to filter
        }.flatMapLatest { (sortOption, filter) ->
            musicRepository.getPaginatedArtists(sortOption, filter)
        }
        .flowOn(Dispatchers.IO)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val favoritesPagingFlow: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Song>> =
        kotlinx.coroutines.flow.combine(_currentFavoriteSortOption, effectiveStorageFilter) { sort, filter ->
            sort to filter
        }.flatMapLatest { (sortOption, storageFilter) ->
            musicRepository.getPaginatedFavoriteSongs(sortOption, storageFilter)
        }
        .flowOn(Dispatchers.IO)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val favoriteSongCountFlow: kotlinx.coroutines.flow.Flow<Int> = effectiveStorageFilter
        .flatMapLatest { filter -> musicRepository.getFavoriteSongCountFlow(filter) }
        .flowOn(Dispatchers.IO)

    // Genre already carries its colors and song count, so equal lists can be dropped here.
    val genres: kotlinx.coroutines.flow.Flow<ImmutableList<Genre>> =
        musicRepository.getGenres()
            .distinctUntilChanged()
            .map { genres -> genres.toImmutableList() }
            .flowOn(Dispatchers.Default)


    private var scope: CoroutineScope? = null
    private val owners = OwnerStack<CoroutineScope> { it }

    fun initialize(scope: CoroutineScope) {
        owners.push(scope)
        this.scope = scope
        scope.launch {
            loadSavedOptions()
            // Following the stored options all the time would race with the code that changes them.
            userPreferencesRepository.importedFromBackup.collect {
                loadSavedOptions()
                sortAlbums(_currentAlbumSortOption.value, persist = false)
                sortArtists(_currentArtistSortOption.value, persist = false)
                sortFolders(_currentFolderSortOption.value, persist = false)
            }
        }
    }

    private suspend fun loadSavedOptions() {
        val songSortKey = userPreferencesRepository.songsSortOptionFlow.first()
        _currentSongSortOption.value = SortOption.fromStorageKey(songSortKey, SortOption.SONGS, SortOption.SongTitleAZ)

        val albumSortKey = userPreferencesRepository.albumsSortOptionFlow.first()
        _currentAlbumSortOption.value = SortOption.fromStorageKey(albumSortKey, SortOption.ALBUMS, SortOption.AlbumTitleAZ)

        val artistSortKey = userPreferencesRepository.artistsSortOptionFlow.first()
        _currentArtistSortOption.value = SortOption.fromStorageKey(artistSortKey, SortOption.ARTISTS, SortOption.ArtistNameAZ)

        val folderSortKey = userPreferencesRepository.foldersSortOptionFlow.first()
        _currentFolderSortOption.value = SortOption.fromStorageKey(folderSortKey, SortOption.FOLDERS, SortOption.FolderNameAZ)

        val folderSongSortKey = userPreferencesRepository.folderSongsSortOptionFlow.first()
        _currentFolderSongSortOption.value = SortOption.fromStorageKey(folderSongSortKey, SortOption.FOLDER_SONGS, SortOption.FolderSongTitleAZ)

        val likedSortKey = userPreferencesRepository.likedSongsSortOptionFlow.first()
        _currentFavoriteSortOption.value = SortOption.fromStorageKey(likedSortKey, SortOption.LIKED, SortOption.LikedSongDateLiked)

        val genreSortKey = userPreferencesRepository.genresSortOptionFlow.first()
        _currentGenreSortOption.value = SortOption.fromStorageKey(genreSortKey, SortOption.GENRES, SortOption.GenreNameAZ)

        _currentStorageFilter.value = userPreferencesRepository.lastStorageFilterFlow.first()
    }

    fun onCleared(owner: CoroutineScope) {
        // A stale PlayerViewModel clearing leaves the newer binding alone; the current one
        // clearing hands the holder back to the previous live PlayerViewModel. Going scope-less
        // instead would make sorting and library loading silently no-op until process restart.
        owners.remove(owner) { next -> scope = next }
        // The library collectors die with the scope they were launched in, whichever binding
        // that was, so move them to the scope that is current now.
        if (observerScope === owner) {
            val restartFullLibrary = fullLibraryObserved
            val restartFolders = foldersObserved
            cancelLibraryObservers()
            if (scope != null) {
                if (restartFullLibrary) {
                    startObservingLibraryData()
                } else if (restartFolders) {
                    startObservingFolders()
                }
            }
        }
    }

    private var songsJob: Job? = null
    private var albumsJob: Job? = null
    private var artistsJob: Job? = null
    private var foldersJob: Job? = null
    private var fullLibraryObserved: Boolean = false
    private var foldersObserved: Boolean = false
    /** The scope the library collectors were launched in, or null while they are stopped. */
    private var observerScope: CoroutineScope? = null
    @Volatile
    private var needsReloadAfterTrim: Boolean = false
    @Volatile
    private var needsFoldersReloadAfterTrim: Boolean = false

    fun startObservingLibraryData() {
        if (
            songsJob?.isActive == true &&
            albumsJob?.isActive == true &&
            artistsJob?.isActive == true &&
            foldersJob?.isActive == true
        ) {
            return
        }

        Timber.tag("LibraryStateHolder").d("startObservingLibraryData called.")
        needsReloadAfterTrim = false
        fullLibraryObserved = true
        observerScope = scope

        songsJob = scope?.launch {
            _isLoadingLibrary.value = true
            musicRepository.getAudioFiles().conflate().collect { songs ->
                val (immutableSongs, songsMap) = withContext(Dispatchers.Default) {
                    val immutable = songs.toImmutableList()
                    val byId = HashMap<String, Song>((songs.size / 0.75f).toInt() + 1)
                    for (song in songs) {
                        byId[song.id] = song
                    }
                    immutable to byId
                }

                _allSongs.value = immutableSongs
                _allSongsById.value = songsMap
                _isLoadingLibrary.value = false
            }
        }

        albumsJob = scope?.launch {
            _isLoadingCategories.value = true
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            kotlinx.coroutines.flow.combine(
                effectiveStorageFilter,
                userPreferencesRepository.minTracksPerAlbumFlow
            ) { filter, minTracks ->
                filter to minTracks
            }.flatMapLatest { (filter, minTracks) ->
                musicRepository.getAlbums(filter, minTracks)
            }.conflate().collect { albums ->
                val sortedAlbums = withContext(Dispatchers.Default) {
                    sortAlbumsList(albums, _currentAlbumSortOption.value).toImmutableList()
                }
                _albums.value = sortedAlbums
                _isLoadingCategories.value = false
            }
        }

        artistsJob = scope?.launch {
            _isLoadingCategories.value = true
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            effectiveStorageFilter.flatMapLatest { filter ->
                musicRepository.getArtists(filter)
            }.conflate().collect { artists ->
                val sortedArtists = withContext(Dispatchers.Default) {
                    sortArtistsList(artists, _currentArtistSortOption.value).toImmutableList()
                }
                _artists.value = sortedArtists
                _isLoadingCategories.value = false
            }
        }

        startObservingFolders()
    }

    /**
     * Observes the folder tree lazily on demand without materializing full-library Song/Album/Artist
     * lists in memory (those tabs are backed directly by Room Paging 3).
     */
    fun startObservingFolders() {
        if (foldersJob?.isActive == true) return
        val activeScope = scope ?: return
        needsFoldersReloadAfterTrim = false
        foldersObserved = true
        if (observerScope == null) {
            observerScope = activeScope
        }
        foldersJob = activeScope.launch {
            if (_musicFolders.value.isEmpty()) {
                _isLoadingCategories.value = true
            }
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            effectiveStorageFilter.flatMapLatest { filter ->
                musicRepository.getMusicFolders(effectiveFoldersStorageFilter(filter))
            }.conflate().collect { folders ->
                val sortedFolders = withContext(Dispatchers.Default) {
                    sortFoldersList(folders, _currentFolderSortOption.value).toImmutableList()
                }
                _musicFolders.value = sortedFolders
                _isLoadingCategories.value = false
            }
        }
    }

    fun isObservingFolders(): Boolean = foldersObserved || foldersJob?.isActive == true

    // Songs, Albums, and Artists tabs are served directly by Paging 3 + Room invalidation;
    // avoid eagerly materializing full-library in-memory snapshots on cold start or tab switches.
    fun loadSongsFromRepository() {
        _isLoadingLibrary.value = false
    }

    fun loadAlbumsFromRepository() {
        _isLoadingCategories.value = false
    }

    fun loadArtistsFromRepository() {
        _isLoadingCategories.value = false
    }

    fun loadFoldersFromRepository() {
        startObservingFolders()
    }

    fun loadSongsIfNeeded() {
        _isLoadingLibrary.value = false
    }

    fun loadAlbumsIfNeeded() {
        _isLoadingCategories.value = false
    }

    fun loadArtistsIfNeeded() {
        _isLoadingCategories.value = false
    }

    fun sortSongs(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentSongSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setSongsSortOption(sortOption.storageKey)
            }
            _currentSongSortOption.value = sortOption
        }
    }

    fun sortAlbums(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentAlbumSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setAlbumsSortOption(sortOption.storageKey)
            }
            _currentAlbumSortOption.value = sortOption

            val sorted = withContext(Dispatchers.Default) {
                sortAlbumsList(_albums.value, sortOption).toImmutableList()
            }
            _albums.value = sorted
        }
    }

    fun sortArtists(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentArtistSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setArtistsSortOption(sortOption.storageKey)
            }
            _currentArtistSortOption.value = sortOption

            val sorted = withContext(Dispatchers.Default) {
                sortArtistsList(_artists.value, sortOption).toImmutableList()
            }
            _artists.value = sorted
        }
    }

    fun sortFolders(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentFolderSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setFoldersSortOption(sortOption.storageKey)
            }
            _currentFolderSortOption.value = sortOption

            val sorted = withContext(Dispatchers.Default) {
                sortFoldersList(_musicFolders.value, sortOption).toImmutableList()
            }
            _musicFolders.value = sorted
        }
    }

    /** The Folders tab orders the open folder's songs itself; this only stores the choice. */
    fun sortFolderSongs(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentFolderSongSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setFolderSongsSortOption(sortOption.storageKey)
            }
            _currentFolderSongSortOption.value = sortOption
        }
    }

    /** The Genres tab sorts the in-memory genre list itself, so only the option changes here. */
    fun sortGenres(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentGenreSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setGenresSortOption(sortOption.storageKey)
            }
            _currentGenreSortOption.value = sortOption
        }
    }

    private fun sortAlbumsList(albums: Iterable<Album>, sortOption: SortOption): List<Album> {
        return when (sortOption) {
            SortOption.AlbumTitleAZ -> albums.sortedWith(
                compareBy<Album, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
                    .thenBy { it.id }
            )
            SortOption.AlbumTitleZA -> albums.sortedWith(
                compareByDescending<Album, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
                    .thenBy { it.id }
            )
            SortOption.AlbumArtist -> albums.sortedWith(
                compareBy<Album, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumArtistDesc -> albums.sortedWith(
                compareByDescending<Album, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumReleaseYear -> albums.sortedWith(
                compareByDescending<Album> { it.year }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumReleaseYearAsc -> albums.sortedWith(
                compareBy<Album> { it.year }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumDateAdded -> albums.sortedWith(
                compareByDescending<Album> { it.dateAdded }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumSizeAsc -> albums.sortedWith(
                compareBy<Album> { it.songCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            SortOption.AlbumSizeDesc -> albums.sortedWith(
                compareByDescending<Album> { it.songCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                    .thenBy { it.id }
            )
            else -> albums.toList()
        }
    }

    private fun sortArtistsList(artists: Iterable<Artist>, sortOption: SortOption): List<Artist> {
        return when (sortOption) {
            SortOption.ArtistNameAZ -> artists.sortedWith(
                compareBy<Artist, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.id }
            )
            SortOption.ArtistNameZA -> artists.sortedWith(
                compareByDescending<Artist, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.id }
            )
            SortOption.ArtistNumSongsDesc -> artists.sortedWith(
                compareByDescending<Artist> { it.songCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.id }
            )
            SortOption.ArtistNumSongsAsc -> artists.sortedWith(
                compareBy<Artist> { it.songCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.id }
            )
            else -> artists.toList()
        }
    }

    private fun sortFoldersList(folders: Iterable<MusicFolder>, sortOption: SortOption): List<MusicFolder> {
        return when (sortOption) {
            SortOption.FolderNameAZ -> folders.sortedWith(
                compareBy<MusicFolder, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            SortOption.FolderNameZA -> folders.sortedWith(
                compareByDescending<MusicFolder, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            SortOption.FolderSongCountAsc -> folders.sortedWith(
                compareBy<MusicFolder> { it.totalSongCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            SortOption.FolderSongCountDesc -> folders.sortedWith(
                compareByDescending<MusicFolder> { it.totalSongCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            SortOption.FolderSubdirCountAsc -> folders.sortedWith(
                compareBy<MusicFolder> { it.totalSubFolderCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            SortOption.FolderSubdirCountDesc -> folders.sortedWith(
                compareByDescending<MusicFolder> { it.totalSubFolderCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.path }
            )
            else -> folders.toList()
        }
    }

    fun sortFavoriteSongs(sortOption: SortOption, persist: Boolean = true) {
        scope?.launch {
            if (persist && _currentFavoriteSortOption.value.storageKey == sortOption.storageKey) {
                return@launch
            }
            if (persist) {
                userPreferencesRepository.setLikedSongsSortOption(sortOption.storageKey)
            }
            _currentFavoriteSortOption.value = sortOption
        }
    }

    /**
     * Updates a single song in the in-memory list.
     * Used effectively after metadata edits to reflect changes immediately.
     */
    fun updateSong(updatedSong: Song) {
        synchronized(recentSongsCacheLock) {
            if (recentSongsCache.containsKey(updatedSong.id)) {
                recentSongsCache[updatedSong.id] = updatedSong
            }
        }
        if (_allSongs.value.isNotEmpty()) {
            _allSongs.update { currentList ->
                currentList.map { if (it.id == updatedSong.id) updatedSong else it }.toImmutableList()
            }
        }
        _allSongsById.update { currentMap ->
            if (updatedSong.id in currentMap) {
                HashMap(currentMap).apply { put(updatedSong.id, updatedSong) }
            } else {
                currentMap
            }
        }
    }

    fun removeSong(songId: String) {
        synchronized(recentSongsCacheLock) {
            recentSongsCache.remove(songId)
        }
        if (_allSongs.value.isNotEmpty()) {
            _allSongs.update { currentList ->
                currentList.filter { it.id != songId }.toImmutableList()
            }
        }
        _allSongsById.update { currentMap ->
            if (songId in currentMap) {
                HashMap(currentMap).apply { remove(songId) }
            } else {
                currentMap
            }
        }
    }

    fun setStorageFilter(filter: com.pixel.player.data.model.StorageFilter) {
        _currentStorageFilter.value = filter
        scope?.launch {
            userPreferencesRepository.saveLastStorageFilter(filter)
        }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        val shouldReleaseLibraryState =
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        if (!shouldReleaseLibraryState) return

        val hasLoadedData =
            _allSongs.value.isNotEmpty() ||
                _albums.value.isNotEmpty() ||
                _artists.value.isNotEmpty() ||
                _musicFolders.value.isNotEmpty() ||
                synchronized(recentSongsCacheLock) { recentSongsCache.isNotEmpty() }
        val hasActiveCollectors =
            songsJob?.isActive == true ||
                albumsJob?.isActive == true ||
                artistsJob?.isActive == true ||
                foldersJob?.isActive == true
        if (!hasLoadedData && !hasActiveCollectors) return

        val wasObservingFull = fullLibraryObserved
        val wasObservingFolders = foldersObserved
        cancelLibraryObservers()

        synchronized(recentSongsCacheLock) {
            recentSongsCache.clear()
        }
        _allSongs.value = persistentListOf()
        _allSongsById.value = emptyMap()
        _albums.value = persistentListOf()
        _artists.value = persistentListOf()
        _musicFolders.value = persistentListOf()
        _isLoadingLibrary.value = false
        _isLoadingCategories.value = false
        needsReloadAfterTrim = wasObservingFull
        needsFoldersReloadAfterTrim = wasObservingFolders
    }

    fun restoreAfterTrimIfNeeded() {
        if (scope == null) return
        if (needsReloadAfterTrim) {
            startObservingLibraryData()
        } else if (needsFoldersReloadAfterTrim) {
            startObservingFolders()
        }
    }

    private fun cancelLibraryObservers() {
        songsJob?.cancel()
        albumsJob?.cancel()
        artistsJob?.cancel()
        foldersJob?.cancel()
        songsJob = null
        albumsJob = null
        artistsJob = null
        foldersJob = null
        fullLibraryObserved = false
        foldersObserved = false
        observerScope = null
    }

    private companion object {
        const val MAX_RECENT_SONG_CACHE_SIZE = 512
    }
}
