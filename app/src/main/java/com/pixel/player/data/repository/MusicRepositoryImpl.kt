package com.pixel.player.data.repository



import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore

import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.ArtistImageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.GenreSongCountRow
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.SearchHistoryDao
import com.pixel.player.data.database.SearchHistoryEntity
import com.pixel.player.data.database.SearchQueryBuilder
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.toAlbum
import com.pixel.player.data.database.toArtist
import com.pixel.player.data.database.toSearchHistoryItem
import com.pixel.player.data.database.toSong
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchHistoryItem
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.model.SortOption
import com.pixel.player.utils.QueueUtils
import com.pixel.player.data.model.FolderSource
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.worker.LocalSongStore
import com.pixel.player.ui.theme.GenreThemeUtils
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.LogUtils
import com.pixel.player.utils.StorageType
import com.pixel.player.utils.StorageUtils
import com.pixel.player.utils.foldText
import com.pixel.player.utils.lyricsContainPhrase
import com.pixel.player.utils.normalizeLyricSearchQuery
import com.pixel.player.utils.toHexString
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.paging.filter
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import timber.log.Timber
import com.pixel.player.data.favorites.CloudFavoriteSync
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.utils.foldedNameOrder

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class MusicRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val searchHistoryDao: SearchHistoryDao,
    private val musicDao: MusicDao,
    private val database: PixelPlayerDatabase,
    private val lyricsRepository: LyricsRepository,
    private val songRepository: SongRepository,
    private val favoritesDao: FavoritesDao,
    private val artistImageRepository: ArtistImageRepository,
    private val folderTreeBuilder: FolderTreeBuilder,
    private val localSongStoreProvider: () -> LocalSongStore,
    private val jellyfinRepository: JellyfinRepository? = null,
    private val navidromeAccounts: NavidromeAccounts? = null,
    // Resolved on first use so building the repository does not instantiate the server graphs.
    private val jellyfinRepositoryProvider: () -> JellyfinRepository? = { jellyfinRepository },
    private val navidromeAccountsProvider: () -> NavidromeAccounts? = { navidromeAccounts },
    private val youTubeLibraryProvider: () -> YouTubeLibrary? = { null },
    private val repositoryScope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) : MusicRepository {

    companion object {
        private const val LYRIC_SEARCH_BATCH_SIZE = 32
        private const val SEARCH_HISTORY_SIZE = 15
        /** How long artists wait for their images from music folders before they are shown without. */
        private const val ARTIST_ARTWORK_WAIT_MS = 100L
        private const val UNKNOWN_GENRE_NAME = "Unknown"
        private const val UNKNOWN_GENRE_ID = "unknown"
        /** Songs per by-id query, under SQLite's 999 bound-variable limit. */
        private const val SONGS_BY_ID_BATCH_SIZE = 900
    }

    private val directoryScanMutex = Mutex()
    private val defaultLibraryPagingConfig = PagingConfig(
        pageSize = 50,
        enablePlaceholders = true,
        maxSize = 250,
        jumpThreshold = 250
    )
    @Volatile private var currentSongArtistPrefetchJob: Job? = null
    @Volatile private var currentSongArtistPrefetchSongId: Long? = null

    private fun Flow<List<Artist>>.withFolderArtwork(): Flow<List<Artist>> =
        combine(this, artistImageRepository.folderArtworkRevision) { artists, _ ->
            artists.withFolderArtwork()
        }

    private suspend fun List<Artist>.withFolderArtwork(): List<Artist> {
        if (isEmpty() || !artistImageRepository.isFolderArtworkEnabled()) return this
        return map { artist ->
            if (!artist.customImageUri.isNullOrBlank()) {
                artist
            } else {
                val folderImage = artistImageRepository.getFolderArtistImageUrlAssumeEnabled(artist.id, artist.name)
                if (folderImage != null) artist.copy(imageUrl = folderImage) else artist
            }
        }
    }

    /**
     * Like [withFolderArtwork], for artists that should not wait long for their images: when looking
     * through the folders takes a while, they come without the images first.
     */
    private fun Flow<List<Artist>>.withFolderArtworkWhenReady(): Flow<List<Artist>> =
        combine(this, artistImageRepository.folderArtworkRevision) { artists, _ -> artists }
            .transformLatest { artists ->
                coroutineScope {
                    val withArtwork = async { artists.withFolderArtwork() }
                    withTimeoutOrNull(ARTIST_ARTWORK_WAIT_MS) { withArtwork.join() } ?: emit(artists)
                    emit(withArtwork.await())
                }
            }

    /** Emits when the artist images found in music folders may have changed, or were switched on or off. */
    private val folderArtworkChanges: Flow<Pair<Long, Int>?>
        get() = combine(
            userPreferencesRepository.useFolderAlbumArtFlow,
            artistImageRepository.folderArtworkRevision,
            artistImageRepository.foundFolderImages
        ) { enabled, revision, foundImages -> (revision to foundImages).takeIf { enabled } }
            .distinctUntilChanged()
            .drop(1)

    init {
        repositoryScope.launch {
            val localSongDao = database.localSongDao()
            excludedFolders(
                allowed = userPreferencesRepository.allowedDirectoriesFlow,
                blocked = userPreferencesRepository.blockedDirectoriesFlow,
                libraryFolders = localSongDao::getLibraryFolders
            ).collect(localSongDao::setExcludedFolders)
        }
    }

    private fun List<Artist>.missingImageCandidates(): List<Pair<Long, String>> =
        asSequence()
            .filter { it.effectiveImageUrl.isNullOrBlank() && it.name.isNotBlank() }
            .map { it.id to it.name }
            .distinctBy { (_, name) -> name.trim().lowercase() }
            .toList()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getAudioFiles(): Flow<List<Song>> {
        return musicDao.getAllSongs().map { entities ->
            entities.map { it.toSong() }
        }.distinctUntilChanged().conflate().flowOn(Dispatchers.IO)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun isLibraryEmpty(): Flow<Boolean> {
        return musicDao.hasAnySong().map { hasAny -> !hasAny }
            .distinctUntilChanged().conflate().flowOn(Dispatchers.IO)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getPaginatedSongs(sortOption: SortOption, storageFilter: com.pixel.player.data.model.StorageFilter): Flow<PagingData<Song>> {
        return songRepository.getPaginatedSongs(sortOption, storageFilter)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getPaginatedAlbums(
        sortOption: SortOption,
        storageFilter: StorageFilter,
        minTracks: Int
    ): Flow<PagingData<Album>> {
        return libraryPages(defaultLibraryPagingConfig, storageFilter, musicDao) {
            musicDao.getAlbumsPaginated(
                filterMode = storageFilter.toFilterMode(),
                sortOrder = sortOption.storageKey,
                minTracks = minTracks
            )
        }.map { pagingData ->
            pagingData.map { entity -> entity.toAlbum() }
        }.flowOn(Dispatchers.IO)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getPaginatedArtists(
        sortOption: SortOption,
        storageFilter: StorageFilter
    ): Flow<PagingData<Artist>> {
        return combine(
            userPreferencesRepository.groupByAlbumArtistFlow,
            userPreferencesRepository.minTracksPerArtistFlow,
            ::Pair
        ).flatMapLatest { (groupByAlbumArtist, minTracks) ->
            channelFlow {
                val pagingSourceFactory = InvalidatingPagingSourceFactory {
                    if (groupByAlbumArtist) {
                        musicDao.getArtistsPaginatedByAlbumArtist(
                            filterMode = storageFilter.toFilterMode(),
                            sortOrder = sortOption.storageKey,
                            minTracks = minTracks
                        )
                    } else {
                        musicDao.getArtistsPaginated(
                            filterMode = storageFilter.toFilterMode(),
                            sortOrder = sortOption.storageKey,
                            minTracks = minTracks
                        )
                    }
                }
                // Reloads around the visible rows; a new Pager would load the list from its top.
                launch { folderArtworkChanges.collect { pagingSourceFactory.invalidate() } }
                libraryPages(defaultLibraryPagingConfig, storageFilter, musicDao, pagingSourceFactory)
                    .collect { send(it) }
            }
        }.map { pagingData ->
            // The list has the images looked up for the rows on screen; a page doesn't wait for it.
            val useFolderArtwork = artistImageRepository.isFolderArtworkEnabled()
            pagingData.map { entity ->
                val artist = entity.toArtist()
                val folderImage = if (useFolderArtwork && artist.customImageUri.isNullOrBlank()) {
                    artistImageRepository.knownFolderImage(artist.id)
                } else {
                    null
                }
                if (folderImage != null) artist.copy(imageUrl = folderImage) else artist
            }
        }.flowOn(Dispatchers.IO)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getPaginatedFavoriteSongs(sortOption: SortOption, storageFilter: StorageFilter): Flow<PagingData<Song>> {
        return songRepository.getPaginatedFavoriteSongs(sortOption, storageFilter)
    }

    override suspend fun getFavoriteSongsPage(
        limit: Int,
        offset: Int,
        sortOption: SortOption,
        storageFilter: StorageFilter
    ): List<Song> = withContext(Dispatchers.IO) {
        musicDao.getFavoriteSongsPage(
            sortOrder = sortOption.storageKey,
            filterMode = storageFilter.toFilterMode(),
            limit = limit,
            offset = offset
        ).map { it.toSong() }
    }

    override fun getFavoriteSongCountFlow(storageFilter: StorageFilter): Flow<Int> {
        return songRepository.getFavoriteSongCountFlow(storageFilter)
    }

    override fun getSongCountFlow(): Flow<Int> {
        return musicDao.getSongCount().distinctUntilChanged()
    }

    override fun getCloudSongCountFlow(): Flow<Int> {
        return musicDao.getCloudSongCount().distinctUntilChanged()
    }

    override suspend fun getRandomSongs(limit: Int): List<Song> = withContext(Dispatchers.IO) {
        val libraryIds = musicDao.getSongIdsSorted(
            sortOrder = SortOption.SongDefaultOrder.storageKey,
            filterMode = StorageFilter.ALL.toFilterMode()
        )
        val ids = QueueUtils.sampleInOrder(libraryIds, limit)
        val songsById = HashMap<Long, Song>(ids.size)
        ids.chunked(SONGS_BY_ID_BATCH_SIZE).forEach { batch ->
            musicDao.getSongsByIdsListSimple(batch).associateByTo(songsById, { it.id }, { it.toSong() })
        }
        ids.mapNotNull(songsById::get)
    }

    override suspend fun getSongsPage(
        limit: Int,
        offset: Int,
        sortOption: SortOption,
        storageFilter: StorageFilter
    ): List<Song> = withContext(Dispatchers.IO) {
        musicDao.getSongsPage(
            sortOrder = sortOption.storageKey,
            filterMode = storageFilter.toFilterMode(),
            limit = limit,
            offset = offset,
            secondarySortOrder = sortOption.resolveSecondarySongSort(
                userPreferencesRepository.songsSecondarySortOptionFlow.first()
            )?.storageKey
        ).map { it.toSong() }
    }

    override suspend fun getAlbumsPage(
        limit: Int,
        offset: Int,
        sortOption: SortOption,
        storageFilter: StorageFilter,
        minTracks: Int
    ): List<Album> = withContext(Dispatchers.IO) {
        musicDao.getAlbumsPage(
            sortOrder = sortOption.storageKey,
            filterMode = storageFilter.toFilterMode(),
            minTracks = minTracks,
            limit = limit,
            offset = offset
        ).map { it.toAlbum() }
    }

    override suspend fun getArtistsPage(
        limit: Int,
        offset: Int,
        sortOption: SortOption,
        storageFilter: StorageFilter
    ): List<Artist> = withContext(Dispatchers.IO) {
        val minTracks = userPreferencesRepository.minTracksPerArtistFlow.first()
        val pageQuery = if (userPreferencesRepository.groupByAlbumArtistFlow.first()) {
            musicDao::getArtistsPageByAlbumArtist
        } else {
            musicDao::getArtistsPage
        }
        pageQuery(
            storageFilter.toFilterMode(),
            sortOption.storageKey,
            limit,
            offset,
            minTracks
        ).map { it.toArtist() }.withFolderArtwork()
    }

    override suspend fun getFirstPlayableSong(): Song? = withContext(Dispatchers.IO) {
        musicDao.getFirstPlayableSong()?.toSong()
    }

    private fun StorageFilter.toFilterMode(): Int = value

    override fun getAlbumById(id: Long): Flow<Album?> {
        return musicDao.getAlbumById(id).map { it?.toAlbum() }
    }

    override fun getAlbumsByIds(albumIds: Collection<Long>): Flow<List<Album>> {
        val batches = albumIds.distinct().chunked(SONGS_BY_ID_BATCH_SIZE).map(musicDao::observeAlbumsByIds)
        if (batches.isEmpty()) return flowOf(emptyList())
        return combine(batches) { entities -> entities.flatMap { batch -> batch.map { it.toAlbum() } } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
    }

    override fun getArtistsByIds(artistIds: Collection<Long>): Flow<List<Artist>> {
        val batches = artistIds.distinct().chunked(SONGS_BY_ID_BATCH_SIZE).map(musicDao::observeArtistsByIds)
        if (batches.isEmpty()) return flowOf(emptyList())
        return combine(batches) { entities -> entities.flatMap { batch -> batch.map { it.toArtist() } } }
            .distinctUntilChanged()
            .withFolderArtworkWhenReady()
            .flowOn(Dispatchers.IO)
    }

    override fun getSongsForAlbum(albumId: Long): Flow<List<Song>> {
        // MusicDao.getSongsByAlbumId already orders by disc, then track; re-sorting by track
        // alone would interleave the discs of a multi-disc album.
        return musicDao.getSongsByAlbumId(albumId).map { entities ->
            entities.map { it.toSong() }
        }.flowOn(Dispatchers.IO)
    }

    override fun getArtistById(artistId: Long): Flow<Artist?> {
        return musicDao.getArtistById(artistId).toArtistFlow()
    }

    override fun getAlbumArtist(albumId: Long): Flow<Artist?> = musicDao.getAlbumArtist(albumId).toArtistFlow()

    private fun Flow<ArtistEntity?>.toArtistFlow(): Flow<Artist?> =
        map { entity -> listOfNotNull(entity?.toArtist()) }
            .withFolderArtworkWhenReady()
            .map { it.firstOrNull() }
            .flowOn(Dispatchers.IO)

    override suspend fun getArtistIdByName(name: String): Long? = withContext(Dispatchers.IO) {
        musicDao.getArtistIdByName(name)
    }

    override fun getArtistsForSong(songId: Long): Flow<List<Artist>> {
        return musicDao.getArtistsForSong(songId)
            .map { entities -> entities.map { it.toArtist() } }
            .withFolderArtwork()
            .distinctUntilChanged()
            .onEach { artists ->
                val missingImages = artists.missingImageCandidates()
                if (missingImages.isNotEmpty()) {
                    val isNewSong = currentSongArtistPrefetchSongId != songId
                    if (isNewSong) {
                        currentSongArtistPrefetchJob?.cancel()
                        currentSongArtistPrefetchSongId = songId
                    } else if (currentSongArtistPrefetchJob?.isActive == true) {
                        return@onEach
                    }

                    currentSongArtistPrefetchJob = repositoryScope.launch {
                        artistImageRepository.prefetchArtistImages(missingImages)
                    }
                }
            }
            .flowOn(Dispatchers.IO)
    }

    override fun getSongsForArtist(artistId: Long): Flow<List<Song>> {
        // "Group by Album Artist" only collapses the Artists tab; an artist's songs are the
        // union of their track-artist and album-artist songs in both modes (issues #292/#299).
        return musicDao.getSongsForArtist(artistId)
            .map { entities ->
                entities.map { it.toSong() }
            }.flowOn(Dispatchers.IO)
    }

    override suspend fun getAllUniqueAudioDirectories(): Set<String> = withContext(Dispatchers.IO) {
        LogUtils.d(this, "getAllUniqueAudioDirectories")
        directoryScanMutex.withLock {
            val directories = mutableSetOf<String>()
            val projection = arrayOf(MediaStore.Audio.Media.DATA)
            val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DATA} LIKE '%.m4a' OR ${MediaStore.Audio.Media.DATA} LIKE '%.flac')"
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection, selection, null, null
            )?.use { c ->
                val dataColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (c.moveToNext()) {
                    File(c.getString(dataColumn)).parent?.let { directories.add(it) }
                }
            }
            LogUtils.i(this, "Found ${directories.size} unique audio directories")
            return@withLock directories
        }
    }

    override fun getAllUniqueAlbumArtUris(): Flow<List<Uri>> {
        return musicDao.getAllUniqueAlbumArtUrisFromSongs().map { uriStrings ->
            uriStrings.mapNotNull { it.toUri() }
        }.flowOn(Dispatchers.IO)
    }

    /** [query] as the search queries compare it with the folded columns; empty when nothing is left to look for. */
    private fun searchTextOf(query: String): String = foldText(query).trim()

    override fun searchSongs(
        query: String,
        storageFilter: StorageFilter,
        favoritesOnly: Boolean,
        limit: Int
    ): Flow<List<Song>> {
        val text = searchTextOf(query)
        if (text.isEmpty()) return flowOf(emptyList())
        return musicDao.searchSongs(text, storageFilter.toFilterMode(), favoritesOnly, limit).map { entities ->
            entities.map { it.toSong() }
        }.flowOn(Dispatchers.IO)
    }

    private fun searchSongsByLyrics(query: String): Flow<List<SearchResultItem>> {
        val phrase = normalizeLyricSearchQuery(query)
        if (phrase.isEmpty()) return flowOf(emptyList())

        val limit = SearchFilterType.LYRICS.songLimit
        return database.invalidationTracker.createFlow(
            "songs", "lyrics", "excluded_folders", emitInitialState = true
        ).mapLatest {
            val matchingIds = ArrayList<Long>(limit)
            var afterId = Long.MIN_VALUE
            while (matchingIds.size < limit) {
                val rows = musicDao.getSongLyricSearchBatch(afterId, LYRIC_SEARCH_BATCH_SIZE)
                if (rows.isEmpty()) break
                for (row in rows) {
                    currentCoroutineContext().ensureActive()
                    if (lyricsContainPhrase(row.id, row.content, phrase)) {
                        matchingIds.add(row.id)
                        if (matchingIds.size == limit) break
                    }
                }
                if (rows.size < LYRIC_SEARCH_BATCH_SIZE) break
                afterId = rows.last().id
            }
            if (matchingIds.isEmpty()) {
                emptyList()
            } else {
                musicDao.getSongsByIdsListSimple(matchingIds)
                    .sortedWith(compareBy(foldedNameOrder()) { it.title })
                    .map { SearchResultItem.SongItem(it.toSong()) }
            }
        }.flowOn(Dispatchers.IO)
    }

    override fun searchAlbums(query: String, minTracks: Int, storageFilter: StorageFilter): Flow<List<Album>> {
        val text = searchTextOf(query)
        if (text.isEmpty()) return flowOf(emptyList())
        return musicDao.searchAlbums(text, minTracks, storageFilter.toFilterMode()).map { entities ->
            entities.map { it.toAlbum() }
        }.flowOn(Dispatchers.IO)
    }

    override fun searchArtists(query: String, minTracks: Int, storageFilter: StorageFilter): Flow<List<Artist>> =
        matchingArtists(query, minTracks, storageFilter).withFolderArtwork().flowOn(Dispatchers.IO)

    private fun matchingArtists(query: String, minTracks: Int, storageFilter: StorageFilter): Flow<List<Artist>> {
        val text = searchTextOf(query)
        if (text.isEmpty()) return flowOf(emptyList())
        return userPreferencesRepository.groupByAlbumArtistFlow.flatMapLatest { groupByAlbumArtist ->
            musicDao.searchArtists(text, minTracks, groupByAlbumArtist, storageFilter.toFilterMode())
        }.map { entities -> entities.map { it.toArtist() } }
    }

    override suspend fun searchPlaylists(query: String): List<Playlist> =
        playlistsNamed(query, playlistPreferencesRepository.getPlaylistRowsOnce())

    private suspend fun playlistsNamed(query: String, rows: List<PlaylistEntity>): List<Playlist> {
        val text = searchTextOf(query)
        if (text.isEmpty()) return emptyList()
        val matchingIds = SearchQueryBuilder.filter(rows, text) { foldText(it.name) }
            .filterNot { isSwitchedOffServerPlaylist(it.id) }
            .map { it.id }
        val places = matchingIds.withIndex().associate { (place, id) -> id to place }
        return playlistPreferencesRepository.getPlaylistsOnce(matchingIds).sortedBy { places[it.id] }
    }

    private fun isSwitchedOffServerPlaylist(playlistId: String): Boolean =
        NavidromeAppPlaylistIds.isServerPlaylist(playlistId) &&
            navidromeAccountsProvider()?.isSwitchedOffPlaylist(playlistId) == true

    override fun searchAll(query: String, filterType: SearchFilterType): Flow<List<SearchResultItem>> {
        if (query.isBlank()) return flowOf(emptyList())

        fun songs() = searchSongs(query, limit = filterType.songLimit)
            .map { results -> results.map { SearchResultItem.SongItem(it) } }
        fun albums() =
            userPreferencesRepository.minTracksPerAlbumFlow.flatMapLatest { minTracks ->
                searchAlbums(query, minTracks).map { results -> results.map { SearchResultItem.AlbumItem(it) } }
            }
        fun artists() =
            userPreferencesRepository.minTracksPerArtistFlow
                .flatMapLatest { minTracks -> matchingArtists(query, minTracks, StorageFilter.ALL) }
                .withFolderArtworkWhenReady()
                .flowOn(Dispatchers.IO)
                .map { results -> results.map { SearchResultItem.ArtistItem(it) } }
        fun playlists() = playlistPreferencesRepository.playlistRowsFlow.mapLatest { rows ->
            playlistsNamed(query, rows).map { SearchResultItem.PlaylistItem(it) }
        }

        return when (filterType) {
            SearchFilterType.ALL -> flow<List<SearchResultItem>> {
                // Decided once: a section that moved when the library changes would take the row
                // the user is about to tap with it.
                var sectionOrder: List<SearchFilterType>? = null
                emitAll(
                    combine(songs(), albums(), artists(), playlists()) { songs, albums, artists, playlists ->
                        val sections = mapOf<SearchFilterType, List<SearchResultItem>>(
                            SearchFilterType.SONGS to songs,
                            SearchFilterType.ALBUMS to albums,
                            SearchFilterType.ARTISTS to artists,
                            SearchFilterType.PLAYLISTS to playlists
                        )
                        val order = sectionOrder ?: searchSectionOrder(searchTextOf(query), sections).also { found ->
                            if (sections.values.any { it.isNotEmpty() }) sectionOrder = found
                        }
                        order.flatMap { sections.getValue(it) }
                    }
                )
            }
            SearchFilterType.SONGS -> songs()
            SearchFilterType.ALBUMS -> albums()
            SearchFilterType.ARTISTS -> artists()
            SearchFilterType.PLAYLISTS -> playlists()
            SearchFilterType.LYRICS -> searchSongsByLyrics(query)
        }.flowOn(Dispatchers.Default)
    }

    override suspend fun addSearchHistoryItem(query: String) {
        withContext(Dispatchers.IO) {
            searchHistoryDao.add(
                SearchHistoryEntity(query = query.trim(), timestamp = System.currentTimeMillis()),
                count = SEARCH_HISTORY_SIZE
            )
        }
    }

    override suspend fun getRecentSearchHistory(limit: Int): List<SearchHistoryItem> {
        return withContext(Dispatchers.IO) {
            searchHistoryDao.getRecentSearches(limit).map { it.toSearchHistoryItem() }
        }
    }

    override suspend fun deleteSearchHistoryItemByQuery(query: String) {
        withContext(Dispatchers.IO) {
            searchHistoryDao.deleteByQuery(query)
        }
    }

    override suspend fun clearSearchHistory() {
        withContext(Dispatchers.IO) {
            searchHistoryDao.clearAll()
        }
    }

    override fun getMusicByGenre(genreId: String): Flow<List<Song>> {
        return userPreferencesRepository.mockGenresEnabledFlow.flatMapLatest { mockEnabled ->
            val genreName = if (mockEnabled) "Mock" else genreId
            if (genreName.equals(UNKNOWN_GENRE_ID, ignoreCase = true)) {
                musicDao.getUnknownGenreSongCandidates(GenreParser.noGenreCharacters).map { candidates ->
                    candidates.filter { GenreParser.split(it.genre).isEmpty() }
                }
            } else {
                // A song stored as "Alternative; Indie Rock" belongs to both genres, so
                // the LIKE query only narrows the rows and the split genres decide.
                musicDao.getSongsWithGenreLike(GenreParser.likePattern(genreName)).map { candidates ->
                    candidates.filter { GenreParser.matches(it.genre, genreName) }
                }
            }
        }.map { entities ->
            entities.map { it.toSong() }
        }.flowOn(Dispatchers.IO)
    }

    override fun getSongsByIds(songIds: List<String>): Flow<List<Song>> {
        if (songIds.isEmpty()) return flowOf(emptyList())
        val longIds = songIds.mapNotNull { it.toLongOrNull() }
        if (longIds.isEmpty()) return flowOf(emptyList())
        val uniqueLongIds = longIds.distinct()
        val entitiesFlow: Flow<List<SongEntity>> = if (uniqueLongIds.size <= SONGS_BY_ID_BATCH_SIZE) {
            musicDao.getSongsByIds(uniqueLongIds)
        } else {
            val chunkFlows = uniqueLongIds.chunked(SONGS_BY_ID_BATCH_SIZE).map { batch ->
                musicDao.getSongsByIds(batch)
            }
            combine(chunkFlows) { chunks ->
                val totalSize = chunks.sumOf { it.size }
                ArrayList<SongEntity>(totalSize).apply {
                    chunks.forEach { addAll(it) }
                }
            }
        }
        val librarySongs = entitiesFlow.map { entities -> entities.associate { it.id.toString() to it.toSong() } }
        val youTubeIds = uniqueLongIds.filter { YouTubeIds.isSongId(it) }
        val youTubeLibrary = if (youTubeIds.isEmpty()) null else youTubeLibraryProvider()
        val songsById = if (youTubeLibrary == null) {
            librarySongs
        } else {
            combine(librarySongs, youTubeLibrary.observeRememberedSongs(youTubeIds)) { inLibrary, remembered ->
                remembered.associateBy { it.id } + inLibrary
            }
        }
        return songsById.map { songMap -> songIds.mapNotNull { songMap[it] } }.flowOn(Dispatchers.IO)
    }

    override suspend fun getSongByPath(path: String): Song? {
        return withContext(Dispatchers.IO) {
            musicDao.getSongByPath(path)?.toSong()
        }
    }

    override suspend fun getAllSongsOnce(): List<Song> = withContext(Dispatchers.IO) {
        musicDao.getAllSongs().first().map { it.toSong() }
    }

    // Never stops once collected: a change missed between two collectors would keep its number.
    override val libraryVersion: Flow<Int> by lazy {
        database.invalidationTracker.createFlow("songs", "excluded_folders", emitInitialState = true)
            .withIndex()
            .map { it.index }
            .shareIn(repositoryScope, SharingStarted.Lazily, replay = 1)
    }

    override val hiddenFolders: Flow<List<String>>
        get() = database.localSongDao().observeExcludedFolders().distinctUntilChanged()

    private val localSongStore: LocalSongStore get() = localSongStoreProvider()

    override val hiddenSongs: Flow<List<Song>>
        get() = localSongStore.hiddenSongs
            .distinctUntilChanged()
            .map { songs -> songs.map { it.toSong() } }
            .flowOn(Dispatchers.IO)

    override suspend fun hideSongs(songIds: Collection<String>) = withContext(Dispatchers.IO) {
        localSongStore.hideSongs(songIds.mapNotNull(String::toLongOrNull))
    }

    override suspend fun showHiddenSongs(songIds: Collection<String>) = withContext(Dispatchers.IO) {
        localSongStore.showSongs(songIds.mapNotNull(String::toLongOrNull))
    }

    override suspend fun getSongsByIdsOnce(songIds: Collection<String>): List<Song> = withContext(Dispatchers.IO) {
        val ids = songIds.mapNotNull { it.toLongOrNull() }
        val librarySongs = ids.chunked(SONGS_BY_ID_BATCH_SIZE).flatMap { batch -> musicDao.getSongsByIds(batch).first() }
        val youTubeIds = ids.filter { YouTubeIds.isSongId(it) }
        val remembered = if (youTubeIds.isEmpty()) {
            emptyList()
        } else {
            val savedIds = librarySongs.mapTo(HashSet()) { it.id }
            youTubeLibraryProvider()?.rememberedSongs(youTubeIds.filter { it !in savedIds }).orEmpty()
        }
        librarySongs.map { it.toSong() } + remembered
    }

    override suspend fun getDistinctAlbumArtSongs(): List<Song> = withContext(Dispatchers.IO) {
        musicDao.getDistinctAlbumArtSongs().map { it.toSong() }
    }

    override fun getDistinctAlbumArtCount(): Flow<Int> =
        musicDao.getDistinctAlbumArtCount().distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getHomeMixPreviewSongs(limit: Int): Flow<List<Song>> {
        return musicDao.getHomeMixPreviewSongs(
            limit = limit
        ).map { entities ->
            entities.map { it.toSong() }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    override suspend fun getAllAlbumsOnce(storageFilter: StorageFilter, minTracks: Int): List<Album> = withContext(Dispatchers.IO) {
        musicDao.getAlbumsPage(
            sortOrder = SortOption.AlbumTitleAZ.storageKey,
            filterMode = storageFilter.toFilterMode(),
            minTracks = minTracks,
            limit = Int.MAX_VALUE,
            offset = 0
        ).map { it.toAlbum() }
    }

    override suspend fun getAllArtistsOnce(): List<Artist> = withContext(Dispatchers.IO) {
        musicDao.getArtistsWithSongCountsFiltered(
            filterMode = StorageFilter.ALL.toFilterMode()
        ).first().map { it.toArtist() }.withFolderArtwork()
    }

    /** The server favourite sync and server song id behind a cloud song, or null for local songs. */
    private suspend fun cloudFavoriteTarget(songId: Long): Pair<CloudFavoriteSync, String>? {
        if (songId >= 0L || YouTubeIds.isSongId(songId)) return null
        jellyfinRepositoryProvider()?.let { repo ->
            val contentUri = musicDao.getJellyfinContentUriBySongId(songId)
            contentUri?.removePrefix("jellyfin://")
                ?.takeIf { it.isNotBlank() && it != contentUri }
                ?.let { return repo.favoriteSync to it }
        }
        navidromeAccountsProvider()?.let { accounts ->
            // The like goes to the server of the song's own account.
            val ref = NavidromeSongUri.parse(musicDao.getNavidromeContentUriBySongId(songId))
            val repo = accounts.forSong(ref)
            if (ref != null && repo != null) return repo.favoriteSync.engine to ref.songId
        }
        return null
    }

    override suspend fun saveStreamedSongs(songs: Collection<Song>) {
        if (songs.any { YouTubeIds.isSongUri(it.contentUriString) }) youTubeLibraryProvider()?.save(songs)
    }

    /**
     * A like puts a song of YouTube Music in the library, which has to have it before it is liked.
     * Returns the songs that can't be liked because nothing is known about them.
     */
    private suspend fun saveLikedYouTubeSongs(songIds: Collection<Long>): Set<Long> {
        val youTubeIds = songIds.filter { YouTubeIds.isSongId(it) }
        if (youTubeIds.isEmpty()) return emptySet()
        val unknown = youTubeLibraryProvider()?.saveByIds(youTubeIds.map(Long::toString)).orEmpty()
        if (unknown.isNotEmpty()) Timber.w("Nothing is known about %d songs to like", unknown.size)
        return unknown.mapTo(HashSet(), String::toLong)
    }

    override suspend fun setFavoriteStatus(songId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        val id = songId.toLongOrNull() ?: return@withContext false
        if (isFavorite && saveLikedYouTubeSongs(listOf(id)).isNotEmpty()) return@withContext false
        val cloudTarget = cloudFavoriteTarget(id)

        val writeLocalFavorite: suspend () -> Unit = {
            if (isFavorite) {
                favoritesDao.setFavorite(
                    com.pixel.player.data.database.FavoritesEntity(
                        songId = id,
                        isFavorite = true
                    )
                )
            } else {
                favoritesDao.removeFavorite(id)
            }
        }

        if (cloudTarget != null) {
            val (favoriteSync, remoteId) = cloudTarget
            // Record the account-bound mutation, update Room, and launch the push atomically under
            // the sync's local lock; if the Room write fails or is cancelled, clean up immediately so
            // later sync passes are never blocked for this song.
            favoriteSync.withLocalLock {
                val token = favoriteSync.recordLocalMutation(remoteId, isFavorite)
                var pushLaunched = false
                try {
                    writeLocalFavorite()
                    if (token != null) {
                        repositoryScope.launch {
                            favoriteSync.pushChange(remoteId, isFavorite, token)
                        }
                        pushLaunched = true
                    }
                } finally {
                    if (token != null && !pushLaunched) {
                        favoriteSync.clearLocalMutation(remoteId, isFavorite, token)
                    }
                }
            }
        } else {
            writeLocalFavorite()
        }
        true
    }

    override suspend fun setFavoriteStatuses(songIds: Collection<String>, isFavorite: Boolean) =
        withContext(Dispatchers.IO) {
            // Songs of servers have negative ids, and each is also liked there. YouTube isn't told.
            val (cloudIds, ownIds) = songIds.mapNotNull(String::toLongOrNull)
                .partition { it < 0L && !YouTubeIds.isSongId(it) }
            val likedIds = if (isFavorite) ownIds - saveLikedYouTubeSongs(ownIds) else emptyList()
            favoritesDao.applyFavoriteChanges(
                adds = likedIds.map { FavoritesEntity(songId = it, isFavorite = true) },
                removes = if (isFavorite) emptyList() else ownIds
            )
            cloudIds.forEach { setFavoriteStatus(it.toString(), isFavorite) }
        }

    override suspend fun getFavoriteSongIdsOnce(): Set<String> = withContext(Dispatchers.IO) {
        favoritesDao.getFavoriteSongIdsOnce()
            .map { it.toString() }
            .toSet()
    }

    override fun getFavoriteSongIdsFlow(): Flow<Set<String>> {
        return favoritesDao.getFavoriteSongIds()
            .map { ids -> ids.asSequence().map(Long::toString).toSet() }
            .distinctUntilChanged()
    }

    override fun getFavoriteSongOrderFlow(): Flow<List<Long>> =
        favoritesDao.observeCustomOrder().distinctUntilChanged()

    override suspend fun reorderFavoriteSongs(shownSongIds: List<Long>) = withContext(Dispatchers.IO) {
        favoritesDao.saveCustomOrder(shownSongIds)
    }

    override suspend fun toggleFavoriteStatus(songId: String): Boolean = withContext(Dispatchers.IO) {
        val id = songId.toLongOrNull() ?: return@withContext false
        val isFav = favoritesDao.isFavorite(id) ?: false
        val newFav = !isFav
        return@withContext if (setFavoriteStatus(songId, newFav)) newFav else isFav
    }

    override fun getSong(songId: String): Flow<Song?> {
        val longId = songId.toLongOrNull() ?: return flowOf(null)
        val librarySong = musicDao.getSongById(longId).map { it?.toSong() }
        val youTubeLibrary = if (YouTubeIds.isSongId(longId)) youTubeLibraryProvider() else null
        val song = if (youTubeLibrary == null) {
            librarySong
        } else {
            combine(librarySong, youTubeLibrary.observeRememberedSongs(listOf(longId))) { inLibrary, remembered ->
                inLibrary ?: remembered.firstOrNull()
            }
        }
        return song.flowOn(Dispatchers.IO)
    }

    override fun getGenres(): Flow<List<Genre>> {
        return musicDao.getGenreSongCounts().map(::buildGenres).conflate().flowOn(Dispatchers.IO)
    }

    /**
     * Turns per-value song counts into one [Genre] per split genre, sorted by name with Unknown
     * last. A song tagged "House; Electronic" counts towards both House and Electronic.
     */
    private fun buildGenres(rows: List<GenreSongCountRow>): List<Genre> {
        val songCounts = LinkedHashMap<String, Int>()
        // Spellings seen per genre key with their song counts; the most used one names the genre.
        val spellings = HashMap<String, LinkedHashMap<String, Int>>()
        var unknownSongCount = 0
        rows.forEach { row ->
            val names = GenreParser.split(row.genre)
            if (names.isEmpty()) {
                unknownSongCount += row.songCount
                return@forEach
            }
            names.forEach { name ->
                val key = GenreParser.key(name)
                songCounts[key] = (songCounts[key] ?: 0) + row.songCount
                spellings.getOrPut(key) { LinkedHashMap() }.merge(name, row.songCount, Int::plus)
            }
        }

        val knownGenres = songCounts.map { (key, songCount) ->
            val name = spellings.getValue(key).maxBy { it.value }.key
            buildGenre(name).copy(songCount = songCount)
        }.sortedWith(compareBy(foldedNameOrder()) { it.name })

        return if (unknownSongCount > 0) {
            knownGenres + buildGenre(UNKNOWN_GENRE_NAME).copy(songCount = unknownSongCount)
        } else {
            knownGenres
        }
    }

    private fun buildGenre(genreName: String): Genre {
        val id = if (genreName.equals(UNKNOWN_GENRE_NAME, ignoreCase = true)) {
            UNKNOWN_GENRE_ID
        } else {
            GenreParser.key(genreName)
        }
        val lightThemeColor = GenreThemeUtils.getGenreThemeColor(id, isDark = false)
        val darkThemeColor = GenreThemeUtils.getGenreThemeColor(id, isDark = true)
        return Genre(
            id = id,
            name = genreName,
            lightColorHex = lightThemeColor.container.toHexString(),
            onLightColorHex = lightThemeColor.onContainer.toHexString(),
            darkColorHex = darkThemeColor.container.toHexString(),
            onDarkColorHex = darkThemeColor.onContainer.toHexString()
        )
    }

    override suspend fun resolveLyrics(
        song: Song,
        sourcePreference: LyricsSourcePreference,
        embeddedFallback: com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
    ): com.pixel.player.data.model.LyricsResolution {
        return lyricsRepository.resolveLyrics(song, sourcePreference, embeddedFallback)
    }

    override suspend fun findOfflineLyrics(song: Song, sourcePreference: LyricsSourcePreference): OfflineLyrics {
        return lyricsRepository.findOfflineLyrics(song, sourcePreference)
    }

    /**
     * Fetches a song's lyrics from the LRCLIB API, persists them in the database
     * and returns them as a parsed Lyrics object.
     *
     * @param song The song to look up lyrics for.
     * @param replaced The lyrics the song showed until now.
     * @return A Result object containing the Lyrics object if found, or an error.
     */
    override suspend fun getLyricsFromRemote(song: Song, replaced: Lyrics?): Result<Pair<Lyrics, String>> {
        return lyricsRepository.fetchFromRemote(song, replaced)
    }

    override suspend fun currentLyrics(song: Song): Lyrics? = lyricsRepository.currentLyrics(song)

    override suspend fun searchRemoteLyrics(song: Song): Result<Pair<String, List<LyricsSearchResult>>> {
        return lyricsRepository.searchRemote(song)
    }

    override suspend fun composersOf(song: Song): List<String> = lyricsRepository.composersOf(song)

    override suspend fun searchRemoteLyricsByQuery(title: String, artist: String?): Result<Pair<String, List<LyricsSearchResult>>> {
        return lyricsRepository.searchRemoteByQuery(title, artist)
    }

    override suspend fun updateLyrics(songId: String, lyrics: String, replaced: Lyrics?) {
        lyricsRepository.updateLyrics(songId, lyrics, replaced)
    }

    override suspend fun savePickedLyrics(songId: String, lyrics: String, replaced: Lyrics?) {
        lyricsRepository.savePickedLyrics(songId, lyrics, replaced)
    }

    override suspend fun resetLyrics(songId: String) {
        lyricsRepository.resetLyrics(songId)
    }

    override suspend fun resetAllLyrics() {
        lyricsRepository.resetAllLyrics()
    }

    override fun getMusicFolders(storageFilter: StorageFilter): Flow<List<MusicFolder>> {
        return combine(
            musicDao.getFolderSongs(filterMode = storageFilter.toFilterMode()).distinctUntilChanged(),
            userPreferencesRepository.foldersSourceFlow
        ) { folderSongs, folderSource ->
            folderTreeBuilder.buildFolderTree(folderSongs, folderSource, context)
        }.conflate().flowOn(Dispatchers.IO)
    }

    override suspend fun hasMusicFolder(path: String): Boolean = withContext(Dispatchers.IO) {
        val internalRoot = Environment.getExternalStorageDirectory().path
        val isInternal = path == internalRoot || path.startsWith("$internalRoot/")
        val showsInternal = userPreferencesRepository.foldersSourceFlow.first() == FolderSource.INTERNAL
        if (isInternal != showsInternal) return@withContext false

        val storageRoots = StorageUtils.getAvailableStorages(context).mapTo(HashSet()) { it.path.path }
        // The entry for a storage root lists only the songs directly in it.
        musicDao.hasSongsInFolder(path, includeSubfolders = !folderTreeBuilder.isStorageRoot(path, storageRoots))
    }

    override suspend fun deleteSongs(songIds: List<Long>) {
        localSongStore.deleteSongs(songIds)
    }

    override suspend fun getSongIdsSorted(
        sortOption: SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Long> = withContext(Dispatchers.IO) {
        musicDao.getSongIdsSorted(
            sortOrder = sortOption.storageKey,
            filterMode = storageFilter.toFilterMode(),
            secondarySortOrder = sortOption.resolveSecondarySongSort(
                userPreferencesRepository.songsSecondarySortOptionFlow.first()
            )?.storageKey
        )
    }

    override suspend fun getFavoriteSongIdsSorted(
        sortOption: SortOption,
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Long> = withContext(Dispatchers.IO) {
        musicDao.getFavoriteSongIdsSorted(
            sortOrder = sortOption.storageKey,
            filterMode = storageFilter.toFilterMode()
        )
    }

    override suspend fun getSongIdByContentUri(contentUri: String): Long? =
        withContext(Dispatchers.IO) {
            musicDao.getSongIdByContentUri(contentUri)
        }

}
