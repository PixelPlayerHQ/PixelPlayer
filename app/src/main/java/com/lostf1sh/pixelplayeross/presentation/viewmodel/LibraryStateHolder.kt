package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.content.ComponentCallbacks2
import android.os.Trace
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.lostf1sh.pixelplayeross.data.model.Album
import com.lostf1sh.pixelplayeross.data.model.Artist
import com.lostf1sh.pixelplayeross.data.model.Genre
import com.lostf1sh.pixelplayeross.data.model.LibraryTabId
import com.lostf1sh.pixelplayeross.data.model.MusicFolder
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SortOption
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.EnumSet
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val ENABLE_FOLDERS_STORAGE_FILTER = false
/** [com.lostf1sh.pixelplayeross.data.model.Genre.id] of the bucket for songs without a genre tag. */
internal const val UNKNOWN_GENRE_ID = "unknown"

/**
 * Orders genres for the Library's Genres tab. The Unknown bucket (songs without a genre tag)
 * always stays last, whatever the sort.
 */
internal fun sortGenresList(genres: List<Genre>, sortOption: SortOption): List<Genre> {
    val (unknown, known) = genres.partition { it.id == UNKNOWN_GENRE_ID }
    val byName = compareBy<Genre> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id }
    val sorted = when (sortOption) {
        SortOption.GenreNameZA -> known.sortedWith(
            compareByDescending<Genre> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id }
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

    private val _allSongs = MutableStateFlow<PersistentList<Song>>(persistentListOf())
    val allSongs: StateFlow<ImmutableList<Song>> = _allSongs.asStateFlow()

    private val _allSongsById = MutableStateFlow<PersistentMap<String, Song>>(persistentMapOf())
    val allSongsById: StateFlow<Map<String, Song>> = _allSongsById.asStateFlow()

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

    private val _currentStorageFilter = MutableStateFlow(com.lostf1sh.pixelplayeross.data.model.StorageFilter.ALL)
    val currentStorageFilter = _currentStorageFilter.asStateFlow()

    /**
     * Effective storage filter that accounts for the "hide local media" preference.
     * When hideLocalMedia is true, forces ONLINE filter (excludes source_type = 0).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val effectiveStorageFilter: kotlinx.coroutines.flow.Flow<com.lostf1sh.pixelplayeross.data.model.StorageFilter> =
        kotlinx.coroutines.flow.combine(
            _currentStorageFilter,
            userPreferencesRepository.hideLocalMediaFlow
        ) { filter, hideLocal ->
            if (hideLocal) com.lostf1sh.pixelplayeross.data.model.StorageFilter.ONLINE else filter
        }

    private fun effectiveFoldersStorageFilter(
        selectedFilter: com.lostf1sh.pixelplayeross.data.model.StorageFilter
    ): com.lostf1sh.pixelplayeross.data.model.StorageFilter {
        return if (ENABLE_FOLDERS_STORAGE_FILTER) {
            selectedFilter
        } else {
            com.lostf1sh.pixelplayeross.data.model.StorageFilter.OFFLINE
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
            val songSortKey = userPreferencesRepository.songsSortOptionFlow.first()
            _currentSongSortOption.value = SortOption.SONGS.find { it.storageKey == songSortKey } ?: SortOption.SongDefaultOrder

            val albumSortKey = userPreferencesRepository.albumsSortOptionFlow.first()
            _currentAlbumSortOption.value = SortOption.ALBUMS.find { it.storageKey == albumSortKey } ?: SortOption.AlbumTitleAZ

            val artistSortKey = userPreferencesRepository.artistsSortOptionFlow.first()
            _currentArtistSortOption.value = SortOption.ARTISTS.find { it.storageKey == artistSortKey } ?: SortOption.ArtistNameAZ

            val folderSortKey = userPreferencesRepository.foldersSortOptionFlow.first()
            _currentFolderSortOption.value = SortOption.FOLDERS.find { it.storageKey == folderSortKey } ?: SortOption.FolderNameAZ

            val folderSongSortKey = userPreferencesRepository.folderSongsSortOptionFlow.first()
            _currentFolderSongSortOption.value = SortOption.FOLDER_SONGS.find { it.storageKey == folderSongSortKey } ?: SortOption.FolderSongTitleAZ

            val likedSortKey = userPreferencesRepository.likedSongsSortOptionFlow.first()
            _currentFavoriteSortOption.value = SortOption.LIKED.find { it.storageKey == likedSortKey } ?: SortOption.LikedSongDateLiked

            val genreSortKey = userPreferencesRepository.genresSortOptionFlow.first()
            _currentGenreSortOption.value = SortOption.GENRES.find { it.storageKey == genreSortKey } ?: SortOption.GenreNameAZ

            _currentStorageFilter.value = userPreferencesRepository.lastStorageFilterFlow.first()
        }
    }

    private enum class LibraryCategory {
        SONGS,
        ALBUMS,
        ARTISTS,
        FOLDERS
    }

    fun onCleared(owner: CoroutineScope) {
        // A stale PlayerViewModel clearing leaves the newer binding alone; the current one
        // clearing hands the holder back to the previous live PlayerViewModel. Going scope-less
        // instead would make sorting and library loading silently no-op until process restart.
        owners.remove(owner) { next -> scope = next }
        // The library collectors die with the scope they were launched in, whichever binding
        // that was, so move only the active ones to the scope that is current now.
        if (observerScope === owner) {
            val activeCategories = registeredObserverCategories()
            cancelLibraryObservers()
            if (scope != null && activeCategories.isNotEmpty()) {
                startObservingCategories(activeCategories)
            }
        }
    }

    private var songsJob: Job? = null
    private var albumsJob: Job? = null
    private var artistsJob: Job? = null
    private var foldersJob: Job? = null
    /** The scope the library collectors were launched in, or null while they are stopped. */
    private var observerScope: CoroutineScope? = null
    private val categoriesToRestoreLock = Any()
    private val categoriesToRestoreAfterTrim: EnumSet<LibraryCategory> =
        EnumSet.noneOf(LibraryCategory::class.java)

    fun startObservingLibraryData() {
        startObservingCategories(EnumSet.allOf(LibraryCategory::class.java))
    }

    private fun registeredObserverCategories(): EnumSet<LibraryCategory> {
        val registered = EnumSet.noneOf(LibraryCategory::class.java)
        if (songsJob != null) registered.add(LibraryCategory.SONGS)
        if (albumsJob != null) registered.add(LibraryCategory.ALBUMS)
        if (artistsJob != null) registered.add(LibraryCategory.ARTISTS)
        if (foldersJob != null) registered.add(LibraryCategory.FOLDERS)
        return registered
    }

    private fun startObservingCategories(categories: Set<LibraryCategory>) {
        if (LibraryCategory.SONGS in categories) startObservingSongs()
        if (LibraryCategory.ALBUMS in categories) startObservingAlbums()
        if (LibraryCategory.ARTISTS in categories) startObservingArtists()
        if (LibraryCategory.FOLDERS in categories) startObservingFolders()
    }

    private fun clearTrimRestoreFlag(category: LibraryCategory) {
        synchronized(categoriesToRestoreLock) {
            categoriesToRestoreAfterTrim.remove(category)
        }
    }

    private fun startObservingSongs() {
        if (songsJob?.isActive == true) return
        val currentScope = scope ?: return
        clearTrimRestoreFlag(LibraryCategory.SONGS)
        observerScope = currentScope
        Timber.tag("LibraryStateHolder").d("startObservingSongs called.")

        songsJob = currentScope.launch {
            _isLoadingLibrary.value = true
            musicRepository.getAudioFiles().conflate().collect { songs ->
                val (immutableSongs, songsMap) = withContext(Dispatchers.Default) {
                    val persistentSongs = songs.toPersistentList()
                    val persistentMap = persistentMapOf<String, Song>().mutate { map ->
                        for (song in songs) {
                            map[song.id] = song
                        }
                    }
                    persistentSongs to persistentMap
                }

                _allSongs.value = immutableSongs
                _allSongsById.value = songsMap
                _isLoadingLibrary.value = false
            }
        }
    }

    private fun startObservingAlbums() {
        if (albumsJob?.isActive == true) return
        val currentScope = scope ?: return
        clearTrimRestoreFlag(LibraryCategory.ALBUMS)
        observerScope = currentScope
        Timber.tag("LibraryStateHolder").d("startObservingAlbums called.")

        albumsJob = currentScope.launch {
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
    }

    private fun startObservingArtists() {
        if (artistsJob?.isActive == true) return
        val currentScope = scope ?: return
        clearTrimRestoreFlag(LibraryCategory.ARTISTS)
        observerScope = currentScope
        Timber.tag("LibraryStateHolder").d("startObservingArtists called.")

        artistsJob = currentScope.launch {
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
    }

    private fun startObservingFolders() {
        if (foldersJob?.isActive == true) return
        val currentScope = scope ?: return
        clearTrimRestoreFlag(LibraryCategory.FOLDERS)
        observerScope = currentScope
        Timber.tag("LibraryStateHolder").d("startObservingFolders called.")

        foldersJob = currentScope.launch {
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

    fun loadSongsFromRepository() {
        startObservingSongs()
    }

    fun loadAlbumsFromRepository() {
        startObservingAlbums()
    }

    fun loadArtistsFromRepository() {
        startObservingArtists()
    }

    fun loadFoldersFromRepository() {
        startObservingFolders()
    }

    fun loadSongsIfNeeded() {
        startObservingSongs()
    }

    fun loadAlbumsIfNeeded() {
        startObservingAlbums()
    }

    fun loadArtistsIfNeeded() {
        startObservingArtists()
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

            val currentAlbums = _albums.value
            if (currentAlbums.isNotEmpty()) {
                val sorted = withContext(Dispatchers.Default) {
                    sortAlbumsList(currentAlbums, sortOption).toImmutableList()
                }
                _albums.value = sorted
            }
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

            val currentArtists = _artists.value
            if (currentArtists.isNotEmpty()) {
                val sorted = withContext(Dispatchers.Default) {
                    sortArtistsList(currentArtists, sortOption).toImmutableList()
                }
                _artists.value = sorted
            }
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

            val currentFolders = _musicFolders.value
            if (currentFolders.isNotEmpty()) {
                val sorted = withContext(Dispatchers.Default) {
                    sortFoldersList(currentFolders, sortOption).toImmutableList()
                }
                _musicFolders.value = sorted
            }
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
                compareBy<Album> { it.title.lowercase() }
                    .thenBy { it.artist.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumTitleZA -> albums.sortedWith(
                compareByDescending<Album> { it.title.lowercase() }
                    .thenBy { it.artist.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumArtist -> albums.sortedWith(
                compareBy<Album> { it.artist.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumArtistDesc -> albums.sortedWith(
                compareByDescending<Album> { it.artist.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumReleaseYear -> albums.sortedWith(
                compareByDescending<Album> { it.year }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumReleaseYearAsc -> albums.sortedWith(
                compareBy<Album> { it.year }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumDateAdded -> albums.sortedWith(
                compareByDescending<Album> { it.dateAdded }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumSizeAsc -> albums.sortedWith(
                compareBy<Album> { it.songCount }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.AlbumSizeDesc -> albums.sortedWith(
                compareByDescending<Album> { it.songCount }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            else -> albums.toList()
        }
    }

    private fun sortArtistsList(artists: Iterable<Artist>, sortOption: SortOption): List<Artist> {
        return when (sortOption) {
            SortOption.ArtistNameAZ -> artists.sortedWith(
                compareBy<Artist> { it.name.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.ArtistNameZA -> artists.sortedWith(
                compareByDescending<Artist> { it.name.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.ArtistNumSongsDesc -> artists.sortedWith(
                compareByDescending<Artist> { it.songCount }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.ArtistNumSongsAsc -> artists.sortedWith(
                compareBy<Artist> { it.songCount }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
            else -> artists.toList()
        }
    }

    private fun sortFoldersList(folders: Iterable<MusicFolder>, sortOption: SortOption): List<MusicFolder> {
        return when (sortOption) {
            SortOption.FolderNameAZ -> folders.sortedWith(
                compareBy<MusicFolder> { it.name.lowercase() }
                    .thenBy { it.path }
            )
            SortOption.FolderNameZA -> folders.sortedWith(
                compareByDescending<MusicFolder> { it.name.lowercase() }
                    .thenBy { it.path }
            )
            SortOption.FolderSongCountAsc -> folders.sortedWith(
                compareBy<MusicFolder> { it.totalSongCount }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.path }
            )
            SortOption.FolderSongCountDesc -> folders.sortedWith(
                compareByDescending<MusicFolder> { it.totalSongCount }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.path }
            )
            SortOption.FolderSubdirCountAsc -> folders.sortedWith(
                compareBy<MusicFolder> { it.totalSubFolderCount }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.path }
            )
            SortOption.FolderSubdirCountDesc -> folders.sortedWith(
                compareByDescending<MusicFolder> { it.totalSubFolderCount }
                    .thenBy { it.name.lowercase() }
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
     * Updates a single song in the in-memory list using O(log32 n) structural sharing
     * instead of O(n) full-library list/map rebuilds.
     */
    fun updateSong(updatedSong: Song) {
        _allSongs.update { currentList ->
            val index = currentList.indexOfFirst { it.id == updatedSong.id }
            if (index == -1) currentList else currentList.replacingAt(index, updatedSong)
        }
        _allSongsById.update { currentMap ->
            if (updatedSong.id in currentMap) {
                currentMap.putting(updatedSong.id, updatedSong)
            } else {
                currentMap
            }
        }
    }

    fun removeSong(songId: String) {
        _allSongs.update { currentList ->
            val index = currentList.indexOfFirst { it.id == songId }
            if (index == -1) currentList else currentList.removingAt(index)
        }
        _allSongsById.update { currentMap ->
            if (songId in currentMap) {
                currentMap.removing(songId)
            } else {
                currentMap
            }
        }
    }

    fun setStorageFilter(filter: com.lostf1sh.pixelplayeross.data.model.StorageFilter) {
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

        val toRestore = EnumSet.noneOf(LibraryCategory::class.java)
        if (_allSongs.value.isNotEmpty() || songsJob?.isActive == true) {
            toRestore.add(LibraryCategory.SONGS)
        }
        if (_albums.value.isNotEmpty() || albumsJob?.isActive == true) {
            toRestore.add(LibraryCategory.ALBUMS)
        }
        if (_artists.value.isNotEmpty() || artistsJob?.isActive == true) {
            toRestore.add(LibraryCategory.ARTISTS)
        }
        if (_musicFolders.value.isNotEmpty() || foldersJob?.isActive == true) {
            toRestore.add(LibraryCategory.FOLDERS)
        }
        if (toRestore.isEmpty()) return

        cancelLibraryObservers()

        _allSongs.value = persistentListOf()
        _allSongsById.value = persistentMapOf()
        _albums.value = persistentListOf()
        _artists.value = persistentListOf()
        _musicFolders.value = persistentListOf()
        _isLoadingLibrary.value = false
        _isLoadingCategories.value = false
        synchronized(categoriesToRestoreLock) {
            categoriesToRestoreAfterTrim.addAll(toRestore)
        }
    }

    fun restoreAfterTrimIfNeeded() {
        if (scope == null) return
        val toRestore = synchronized(categoriesToRestoreLock) {
            if (categoriesToRestoreAfterTrim.isEmpty()) return
            EnumSet.copyOf(categoriesToRestoreAfterTrim).also {
                categoriesToRestoreAfterTrim.clear()
            }
        }
        startObservingCategories(toRestore)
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
        observerScope = null
    }
}
