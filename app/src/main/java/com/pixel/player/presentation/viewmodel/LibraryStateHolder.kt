package com.pixel.player.presentation.viewmodel

import android.content.ComponentCallbacks2
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.library.sortMusicFolders
import com.pixel.player.utils.foldedNameOrder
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val nameOrder = foldedNameOrder()
    val byName = compareBy<Genre, String>(nameOrder) { it.name }.thenBy { it.id }
    val sorted = when (sortOption) {
        SortOption.GenreNameZA -> known.sortedWith(
            compareByDescending<Genre, String>(nameOrder) { it.name }.thenBy { it.id }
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
 * The library's paged lists, its folder tree and the sort options and storage filter they follow.
 */
@Singleton
class LibraryStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository
) {

    // Bounded LRU cache of recently resolved/played songs so playback, sleep timer, and folder
    // hydration avoid keeping an eager full-library Song map (25-45 MB on large libraries) in RAM.
    private val recentSongsCacheLock = Any()
    private val recentSongsCache = object : LinkedHashMap<String, Song>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>?): Boolean =
            size > MAX_RECENT_SONG_CACHE_SIZE
    }

    fun lookupCachedSong(id: String): Song? = synchronized(recentSongsCacheLock) { recentSongsCache[id] }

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

    fun snapshotCachedSongsById(): Map<String, Song> = synchronized(recentSongsCacheLock) {
        if (recentSongsCache.isEmpty()) emptyMap() else HashMap(recentSongsCache)
    }

    private val _musicFolders = MutableStateFlow<ImmutableList<MusicFolder>>(persistentListOf())
    val musicFolders = _musicFolders.asStateFlow()

    /** Whether [musicFolders] is the library's folder tree. Otherwise it is empty because nothing was loaded yet. */
    var areFoldersLoaded = false
        private set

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
        }.distinctUntilChanged()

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
        // The folder collector dies with the scope it was launched in, whichever binding that
        // was, so move it to the scope that is current now.
        if (observerScope === owner) {
            val restartFolders = foldersObserved
            cancelFolderObserver()
            if (scope != null && restartFolders) startObservingFolders()
        }
    }

    private var foldersJob: Job? = null
    private var foldersObserved: Boolean = false
    /** The scope the folder collector was launched in, or null while it is stopped. */
    private var observerScope: CoroutineScope? = null
    @Volatile
    private var needsFoldersReloadAfterTrim: Boolean = false

    /** Loads the folder tree and keeps it up to date, once the Folders tab needs it. */
    fun startObservingFolders() {
        if (foldersJob?.isActive == true) return
        val activeScope = scope ?: return
        needsFoldersReloadAfterTrim = false
        foldersObserved = true
        observerScope = activeScope
        foldersJob = activeScope.launch {
            if (_musicFolders.value.isEmpty()) {
                _isLoadingCategories.value = true
            }
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            effectiveStorageFilter.map(::effectiveFoldersStorageFilter).distinctUntilChanged().flatMapLatest { filter ->
                musicRepository.getMusicFolders(filter)
            }.conflate().collect { folders ->
                val sortedFolders = withContext(Dispatchers.Default) {
                    sortMusicFolders(folders, _currentFolderSortOption.value).toImmutableList()
                }
                areFoldersLoaded = true
                _musicFolders.value = sortedFolders
                _isLoadingCategories.value = false
            }
        }
    }

    fun isObservingFolders(): Boolean = foldersObserved || foldersJob?.isActive == true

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
                sortMusicFolders(_musicFolders.value, sortOption).toImmutableList()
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

    /** Replaces the cached copies of [updatedSongs], given by their id. */
    fun updateSongs(updatedSongs: Map<String, Song>) {
        synchronized(recentSongsCacheLock) {
            updatedSongs.forEach { (id, song) -> if (id in recentSongsCache) recentSongsCache[id] = song }
        }
    }

    fun removeSongs(songIds: Set<String>) {
        synchronized(recentSongsCacheLock) {
            songIds.forEach { recentSongsCache.remove(it) }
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
            _musicFolders.value.isNotEmpty() ||
                synchronized(recentSongsCacheLock) { recentSongsCache.isNotEmpty() }
        if (!hasLoadedData && foldersJob?.isActive != true) return

        val wasObservingFolders = foldersObserved
        cancelFolderObserver()

        synchronized(recentSongsCacheLock) {
            recentSongsCache.clear()
        }
        areFoldersLoaded = false
        _musicFolders.value = persistentListOf()
        _isLoadingCategories.value = false
        needsFoldersReloadAfterTrim = wasObservingFolders
    }

    fun restoreAfterTrimIfNeeded() {
        if (needsFoldersReloadAfterTrim) startObservingFolders()
    }

    private fun cancelFolderObserver() {
        foldersJob?.cancel()
        foldersJob = null
        foldersObserved = false
        observerScope = null
    }

    private companion object {
        const val MAX_RECENT_SONG_CACHE_SIZE = 512
    }
}
