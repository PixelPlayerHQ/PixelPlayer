package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import app.cash.turbine.test
import com.pixel.player.data.database.AlbumArtThemeDao
import com.google.common.util.concurrent.ListenableFuture
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchHistoryItem
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.playlist.PlaylistSongs
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.service.MusicNotificationProvider
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.service.player.PlayPauseFade
import com.pixel.player.data.stream.CloudAccountCleanup
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.AppShortcutManager
import com.pixel.player.utils.HandQueueMarks
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.MediaStorePermissionHelper
import com.pixel.player.presentation.navigation.MusicPage
import com.pixel.player.presentation.navigation.SongPages
import com.pixel.player.presentation.viewmodel.*
import app.cash.turbine.Turbine

import androidx.core.content.ContextCompat

@ExperimentalCoroutinesApi
@ExtendWith(MainCoroutineExtension::class)
class PlayerViewModelTest {

    private lateinit var playerViewModel: PlayerViewModel
    private val mockMusicRepository: MusicRepository = mockk()
    private val mockUserPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val mockThemePreferencesRepository: ThemePreferencesRepository = mockk(relaxed = true)
    private val mockAlbumArtThemeDao: AlbumArtThemeDao = mockk(relaxed = true)
    private val mockContext: Context = mockk(relaxed = true)

    private val mockSyncManager: SyncManager = mockk(relaxed = true)
    private val mockDualPlayerEngine: DualPlayerEngine = mockk(relaxed = true)
    private val mockAppShortcutManager: AppShortcutManager = mockk(relaxed = true)
    private val mockListeningStatsTracker: ListeningStatsTracker = mockk(relaxed = true)
    private val mockDailyMixStateHolder: DailyMixStateHolder = mockk(relaxed = true)
    private val mockLyricsStateHolder: LyricsStateHolder = mockk(relaxed = true)
    // A real one, because it keeps the job that attaches a queue.
    private val mockQueueStateHolder: QueueStateHolder =
        spyk(QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)))
    private val mockQueueUndoStateHolder: QueueUndoStateHolder = mockk(relaxed = true)
    private val mockPlaylistDismissUndoStateHolder: PlaylistDismissUndoStateHolder = mockk(relaxed = true)
    private val mockPlaylistPreferencesRepository: PlaylistPreferencesRepository = mockk(relaxed = true)
    private val mockPlaylistContents: PlaylistContents = mockk()
    private val mockPlaybackStateHolder: PlaybackStateHolder = mockk(relaxed = true)
    private val mockSleepTimerStateHolder: SleepTimerStateHolder = mockk(relaxed = true)
    private val mockSearchStateHolder: SearchStateHolder = mockk(relaxed = true)
    private val mockLibraryStateHolder: LibraryStateHolder = mockk(relaxed = true)
    private val mockLibraryTabsStateHolder: LibraryTabsStateHolder = mockk(relaxed = true)
    private val mockMetadataEditStateHolder: MetadataEditStateHolder = mockk(relaxed = true)
    private val mockSongRemovalStateHolder: SongRemovalStateHolder = mockk(relaxed = true)
    private val mockExternalMediaStateHolder: ExternalMediaStateHolder = mockk(relaxed = true)
    private val mockThemeStateHolder: ThemeStateHolder = mockk(relaxed = true)
    private val mockMultiSelectionStateHolder: MultiSelectionStateHolder = mockk(relaxed = true)
    private val mockPlaylistSelectionStateHolder: PlaylistSelectionStateHolder = mockk(relaxed = true)
    private val mockSongSharer: com.pixel.player.data.media.SongSharer = mockk(relaxed = true)
    private lateinit var mockMediaControllerFactory: com.pixel.player.data.media.MediaControllerFactory

    private val testDispatcher = StandardTestDispatcher()

    // Keeps the view model's background hops on the test scheduler: work left on a real pool
    // would resume through Dispatchers.Main after tearDown resets it and fail a later test.
    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private val appScope = CoroutineScope(testDispatcher)

    private val _searchHistoryFlow = MutableStateFlow<ImmutableList<SearchHistoryItem>>(persistentListOf())
    private val _searchResultsFlow = MutableStateFlow(SearchResults())
    private val _selectedSearchFilterFlow = MutableStateFlow(SearchFilterType.ALL)
    private val _repeatModeFlow = MutableStateFlow(Player.REPEAT_MODE_OFF)
    private val _favoriteIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val folderSongSortFlow = MutableStateFlow<SortOption>(SortOption.FolderSongTitleAZ)
    private val isSyncingFlow = MutableStateFlow(true)
    private lateinit var stablePlayerStateFlow: MutableStateFlow<StablePlayerState>
    private lateinit var mockController: MediaController
    private val controllerRepeatModeWrites = mutableListOf<Int>()
    private var controllerRepeatMode = Player.REPEAT_MODE_OFF

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        MockKAnnotations.init(this)

        mockkStatic(ContextCompat::class)
        val directExecutor = java.util.concurrent.Executor { it.run() }
        every { ContextCompat.getMainExecutor(any()) } returns directExecutor
        every { mockContext.dataDir } returns java.io.File("/data/user/0/com.pixel.player")
        coEvery { mockUserPreferencesRepository.favoriteSongIdsFlow } returns flowOf(emptySet())
        coEvery { mockUserPreferencesRepository.songsSortOptionFlow } returns flowOf("SongTitleAZ")
        every { mockUserPreferencesRepository.songsSecondarySortOptionFlow } returns flowOf(null)
        coEvery { mockUserPreferencesRepository.albumsSortOptionFlow } returns flowOf("AlbumTitleAZ")
        coEvery { mockUserPreferencesRepository.artistsSortOptionFlow } returns flowOf("ArtistNameAZ")
        coEvery { mockUserPreferencesRepository.likedSongsSortOptionFlow } returns flowOf("LikedSongTitleAZ")
        coEvery { mockUserPreferencesRepository.navBarCornerRadiusFlow } returns flowOf(32)
        coEvery { mockUserPreferencesRepository.navBarStyleFlow } returns flowOf("Default")
        coEvery { mockUserPreferencesRepository.libraryNavigationModeFlow } returns flowOf("TabRow")
        coEvery { mockUserPreferencesRepository.carouselStyleFlow } returns flowOf("NoPeek")
        coEvery { mockUserPreferencesRepository.fullPlayerLoadingTweaksFlow } returns flowOf(com.pixel.player.data.preferences.FullPlayerLoadingTweaks())
        coEvery { mockUserPreferencesRepository.tapBackgroundClosesPlayerFlow } returns flowOf(true)
        coEvery { mockUserPreferencesRepository.hapticsEnabledFlow } returns flowOf(true)
        coEvery { mockUserPreferencesRepository.foldersSortOptionFlow } returns flowOf("FolderNameAZ")
        coEvery { mockUserPreferencesRepository.folderSongsSortOptionFlow } returns flowOf(SortOption.FolderSongTitleAZ.storageKey)
        coEvery { mockUserPreferencesRepository.persistentShuffleEnabledFlow } returns flowOf(false)
        coEvery { mockUserPreferencesRepository.isShuffleOnFlow } returns flowOf(false)
        every { mockUserPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.CURRENT_QUEUE)
        every { mockUserPreferencesRepository.searchContinuousPlaybackFlow } returns flowOf(false)
        every { mockUserPreferencesRepository.repeatModeFlow } returns _repeatModeFlow
        coEvery { mockThemePreferencesRepository.playerThemePreferenceFlow } returns flowOf("Global")
        every { mockSyncManager.isSyncing } returns isSyncingFlow
        every { mockLibraryStateHolder.isLoadingCategories } returns MutableStateFlow(false)
        every { mockLibraryStateHolder.genres } returns MutableStateFlow(persistentListOf())
        every { mockLibraryStateHolder.musicFolders } returns MutableStateFlow(persistentListOf())
        every { mockLibraryStateHolder.currentSongSortOption } returns MutableStateFlow<SortOption>(SortOption.SongTitleAZ)
        every { mockLibraryStateHolder.currentAlbumSortOption } returns MutableStateFlow<SortOption>(SortOption.AlbumTitleAZ)
        every { mockLibraryStateHolder.currentArtistSortOption } returns MutableStateFlow<SortOption>(SortOption.ArtistNameAZ)
        every { mockLibraryStateHolder.currentFolderSortOption } returns MutableStateFlow<SortOption>(SortOption.FolderNameAZ)
        every { mockLibraryStateHolder.currentFolderSongSortOption } returns folderSongSortFlow
        every { mockLibraryStateHolder.currentFavoriteSortOption } returns MutableStateFlow<SortOption>(SortOption.LikedSongTitleAZ)
        every { mockLibraryStateHolder.currentStorageFilter } returns MutableStateFlow(StorageFilter.ALL)
        every { mockLibraryStateHolder.snapshotCachedSongsById() } returns emptyMap()

        every { mockSearchStateHolder.searchHistory } returns _searchHistoryFlow
        every { mockSearchStateHolder.searchResults } returns _searchResultsFlow
        every { mockSearchStateHolder.selectedSearchFilter } returns _selectedSearchFilterFlow
        every { mockSearchStateHolder.loadSearchHistory(any()) } just runs
        every { mockSearchStateHolder.clearSearchHistory() } just runs
        every { mockSearchStateHolder.deleteSearchHistoryItem(any()) } just runs
        every { mockSearchStateHolder.updateSearchFilter(any()) } just runs
        every { mockSearchStateHolder.initialize(any()) } just runs

        _favoriteIdsFlow.value = emptySet()
        stablePlayerStateFlow = MutableStateFlow(StablePlayerState(currentSong = null))
        every { mockPlaybackStateHolder.stablePlayerState } returns stablePlayerStateFlow
        every { mockPlaybackStateHolder.currentPosition } returns MutableStateFlow(0L)
        every { mockPlaybackStateHolder.setMediaController(any()) } just runs

        every { mockSleepTimerStateHolder.initialize(any(), any(), any(), any()) } just runs
        every { mockLibraryStateHolder.initialize(any()) } just runs

        every { mockMusicRepository.getPaginatedSongs(any(), any()) } returns flowOf(androidx.paging.PagingData.empty())
        every { mockMusicRepository.getPaginatedFavoriteSongs(any(), any()) } returns flowOf(androidx.paging.PagingData.empty())
        every { mockMusicRepository.getAudioFiles() } returns flowOf(emptyList())
        every { mockMusicRepository.getHomeMixPreviewSongs(any()) } returns flowOf(emptyList())
        every { mockMusicRepository.getSongCountFlow() } returns flowOf(0)
        every { mockMusicRepository.hiddenFolders } returns flowOf(emptyList())
        every { mockMusicRepository.hiddenSongs } returns flowOf(emptyList())
        every { mockMusicRepository.getCloudSongCountFlow() } returns flowOf(0)
        every { mockMusicRepository.searchSongs(any()) } returns flowOf(emptyList())
        every { mockMusicRepository.getMusicByGenre(any()) } returns flowOf(emptyList())
        coEvery { mockMusicRepository.getFavoriteSongIdsOnce() } returns emptySet()
        every { mockMusicRepository.getFavoriteSongIdsFlow() } returns _favoriteIdsFlow
        every { mockMusicRepository.getSong(any()) } returns flowOf(null)
        coEvery { mockMusicRepository.getSongIdByContentUri(any()) } returns null
        coEvery { mockMusicRepository.getSongByPath(any()) } returns null
        coEvery { mockMusicRepository.setFavoriteStatus(any(), any()) } returns true
        coEvery { mockMusicRepository.getAllSongsOnce() } returns emptyList()
        coEvery { mockMusicRepository.getSongsByIdsOnce(any()) } returns emptyList()
        coEvery { mockMusicRepository.getFirstPlayableSong() } returns null
        coEvery { mockMusicRepository.getRandomSongs(any()) } returns emptyList()
        coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns emptyList()
        coEvery { mockMusicRepository.getFavoriteSongIdsSorted(any(), any()) } returns emptyList()
        every { mockLyricsStateHolder.songUpdates } returns MutableSharedFlow()

        mockMediaControllerFactory = mockk(relaxed = true)
        
        mockController = mockk(relaxed = true)
        every { mockController.repeatMode } answers { controllerRepeatMode }
        every { mockController.repeatMode = any() } answers {
            controllerRepeatMode = firstArg()
            controllerRepeatModeWrites += controllerRepeatMode
        }
        val mockFuture = mockk<ListenableFuture<MediaController>>(relaxed = true)
        every { mockFuture.get() } returns mockController
        every { mockFuture.addListener(any(), any()) } answers {
            val runnable = firstArg<Runnable>()
            runnable.run()
        }
        every { mockMediaControllerFactory.create(any(), any(), any()) } returns mockFuture

        // The service already runs, so a view model connects as soon as it is created.
        every { mockDualPlayerEngine.masterPlayerOrNull } returns mockk(relaxed = true)

        playerViewModel = createViewModel(testDispatchers)
    }

    private fun createViewModel(
        dispatchers: DispatcherProvider,
        dismissUndoStateHolder: PlaylistDismissUndoStateHolder = mockPlaylistDismissUndoStateHolder,
        savedStateHandle: SavedStateHandle = SavedStateHandle()
    ): PlayerViewModel {
        val sessionToken = mockk<SessionToken>(relaxed = true)
        return PlayerViewModel(
            mockContext,
            mockMusicRepository,
            mockUserPreferencesRepository,
            mockPlaylistPreferencesRepository,
            { mockPlaylistContents },
            mockThemePreferencesRepository,
            mockAlbumArtThemeDao,
            mockSyncManager,
            mockDualPlayerEngine,
            mockAppShortcutManager,
            mockListeningStatsTracker,
            mockDailyMixStateHolder,
            mockLyricsStateHolder,
            mockQueueStateHolder,
            mockQueueUndoStateHolder,
            dismissUndoStateHolder,
            mockPlaybackStateHolder,
            mockSleepTimerStateHolder,
            mockSearchStateHolder,
            mockLibraryStateHolder,
            FolderNavigationStateHolder(),
            mockLibraryTabsStateHolder,
            mockMetadataEditStateHolder,
            BulkTagEditor(mockMetadataEditStateHolder, { mockk(relaxed = true) }, dispatchers, appScope),
            mockSongRemovalStateHolder,
            mockExternalMediaStateHolder,
            mockThemeStateHolder,
            mockMultiSelectionStateHolder,
            mockPlaylistSelectionStateHolder,
            sessionToken,
            mockMediaControllerFactory,
            dispatchers,
            CloudAccountCleanup({ mockk() }, mockUserPreferencesRepository),
            mockSongSharer,
            SongPages(mockMusicRepository, { mockk() }, mockk()),
            appScope,
            savedStateHandle
        )
    }

    /** Runs work on [delegate] unless held, so a test can keep background work from finishing. */
    private class HoldableDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        private val held = ArrayDeque<Pair<kotlin.coroutines.CoroutineContext, Runnable>>()
        var holding = false

        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            if (holding) held.addLast(context to block) else delegate.dispatch(context, block)
        }

        fun release() {
            holding = false
            while (held.isNotEmpty()) {
                val (context, block) = held.removeFirst()
                delegate.dispatch(context, block)
            }
        }
    }

    @Test
    fun `controller queue sync keeps the published queue until the rest of it is attached`() = runTest {
        val songs = List(3) { index ->
            Song(
                id = "$index", title = "Song $index", artist = "Artist", artistId = 1L,
                album = "Album", albumId = 1L, path = "/storage/emulated/0/Music/$index.mp3",
                contentUriString = "content://media/external/audio/media/$index",
                albumArtUriString = null, duration = 180_000L, mimeType = "audio/mpeg",
                bitrate = 320_000, sampleRate = 44_100
            )
        }
        mockkStatic(Uri::class)
        val playbackUri = mockk<Uri>(relaxed = true)
        every { Uri.parse(any()) } returns playbackUri
        every { playbackUri.scheme } returns "content"
        coEvery { mockDualPlayerEngine.resolveMediaItem(any()) } answers { firstArg() }
        every { mockController.currentMediaItem } returns null
        holdLibrarySongs(songs)

        val player = mockk<Player>(relaxed = true)
        val playerItems = mutableListOf<MediaItem>()
        every { mockDualPlayerEngine.masterPlayer } returns player
        var fullQueueReads = 0
        every { mockController.currentTimeline } answers {
            fullQueueReads++
            timelineOf(playerItems.toList())
        }
        every { player.currentMediaItem } answers { playerItems.firstOrNull() }
        every { player.mediaItemCount } answers { playerItems.size }
        every { player.getMediaItemAt(any()) } answers { playerItems[firstArg<Int>()] }
        every { player.addMediaItems(any(), any()) } answers { playerItems.addAll(firstArg(), secondArg()) }

        val defaultDispatcher = HoldableDispatcher(testDispatcher)
        val viewModel = createViewModel(object : DispatcherProvider {
            override val main: CoroutineDispatcher = testDispatcher
            override val io: CoroutineDispatcher = testDispatcher
            override val default: CoroutineDispatcher = defaultDispatcher
        })
        advanceUntilIdle()
        val listeners = mutableListOf<Player.Listener>()
        verify { mockController.addListener(capture(listeners)) }
        val controllerListener = listeners.last()

        every { player.setMediaItem(any(), 0L) } answers {
            playerItems.clear()
            playerItems.add(firstArg())
            // Preparing the rest of the queue takes a while, and the one-item timeline reaches
            // the controller meanwhile.
            defaultDispatcher.holding = true
            controllerListener.onTimelineChanged(
                androidx.media3.common.Timeline.EMPTY,
                Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED
            )
        }
        fullQueueReads = 0

        viewModel.playSongs(songsToPlay = songs, startSong = songs.first(), queueName = "Album")
        advanceTimeBy(500)
        runCurrent()

        assertEquals(songs.map { it.id }, viewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
        assertEquals(0, fullQueueReads)

        defaultDispatcher.release()
        advanceUntilIdle()

        assertEquals(songs.map { it.id }, playerItems.map { it.mediaId })
        assertEquals(songs.map { it.id }, viewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
        assertTrue(fullQueueReads > 0)
    }

    @Test
    fun `a shuffle tapped while a queue is attached does not reach a queue started after it`() = runTest {
        val songs = List(3) { index ->
            Song(
                id = "$index", title = "Song $index", artist = "Artist", artistId = 1L,
                album = "Album", albumId = 1L, path = "/storage/emulated/0/Music/$index.mp3",
                contentUriString = "content://media/external/audio/media/$index",
                albumArtUriString = null, duration = 180_000L, mimeType = "audio/mpeg",
                bitrate = 320_000, sampleRate = 44_100
            )
        }
        mockkStatic(Uri::class)
        val playbackUri = mockk<Uri>(relaxed = true)
        every { Uri.parse(any()) } returns playbackUri
        every { playbackUri.scheme } returns "content"
        coEvery { mockDualPlayerEngine.resolveMediaItem(any()) } answers { firstArg() }
        every { mockController.currentMediaItem } returns null
        holdLibrarySongs(songs)

        val player = mockk<Player>(relaxed = true)
        val playerItems = mutableListOf<MediaItem>()
        every { mockDualPlayerEngine.masterPlayer } returns player
        every { mockDualPlayerEngine.presentedPlayer } returns player
        every { mockController.currentTimeline } answers { timelineOf(playerItems.toList()) }
        every { player.currentMediaItem } answers { playerItems.firstOrNull() }
        every { player.mediaItemCount } answers { playerItems.size }
        every { player.getMediaItemAt(any()) } answers { playerItems[firstArg<Int>()] }
        every { player.addMediaItems(any(), any()) } answers { playerItems.addAll(firstArg(), secondArg()) }

        val defaultDispatcher = HoldableDispatcher(testDispatcher)
        val viewModel = createViewModel(object : DispatcherProvider {
            override val main: CoroutineDispatcher = testDispatcher
            override val io: CoroutineDispatcher = testDispatcher
            override val default: CoroutineDispatcher = defaultDispatcher
        })
        advanceUntilIdle()

        every { player.setMediaItem(any(), 0L) } answers {
            playerItems.clear()
            playerItems.add(firstArg())
            defaultDispatcher.holding = true
        }
        every { mockController.mediaItemCount } answers { playerItems.size }

        viewModel.playSongs(songsToPlay = songs, startSong = songs.first(), queueName = "First")
        advanceTimeBy(500)
        runCurrent()
        viewModel.toggleShuffle()
        viewModel.playSongs(songsToPlay = songs.reversed(), startSong = songs.last(), queueName = "Second")
        advanceTimeBy(500)
        runCurrent()
        defaultDispatcher.release()
        advanceUntilIdle()

        assertEquals(listOf("2", "1", "0"), playerItems.map { it.mediaId })
        verify(exactly = 0) { mockPlaybackStateHolder.toggleShuffle(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a song added during a crossfade reaches the shown queue`() = runTest {
        val songs = List(2) { index -> Song.emptySong().copy(id = "$index", title = "Song $index") }
        holdLibrarySongs(songs)
        every { mockDualPlayerEngine.isTransitionRunning() } returns true
        every { mockController.currentMediaItem } returns null
        val viewModel = createViewModel(testDispatchers)
        advanceUntilIdle()
        val listeners = mutableListOf<Player.Listener>()
        verify { mockController.addListener(capture(listeners)) }
        every { mockController.currentTimeline } returns
            timelineOf(songs.map { MediaItem.Builder().setMediaId(it.id).build() })

        listeners.last().onTimelineChanged(
            androidx.media3.common.Timeline.EMPTY,
            Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED
        )
        advanceTimeBy(500)
        runCurrent()

        assertEquals(songs.map { it.id }, viewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
    }

    /** The queue of the engine's player and of the controller that sees it, with real items. */
    private inner class FakeQueue {
        val items = mutableListOf<MediaItem>()
        var currentIndex = 0
        val player = mockk<Player>(relaxed = true)
        val ids: List<String> get() = items.map { it.mediaId }

        /** Runs once, when the first song of a new queue is in the player. */
        var onStarted: (() -> Unit)? = null

        init {
            mockkStatic(Uri::class)
            val playbackUri = mockk<Uri>(relaxed = true)
            every { Uri.parse(any()) } returns playbackUri
            every { playbackUri.scheme } returns "content"
            coEvery { mockDualPlayerEngine.resolveMediaItem(any()) } answers { firstArg() }
            every { mockDualPlayerEngine.masterPlayer } returns player
            every { mockDualPlayerEngine.presentedPlayer } returns player
            every { mockController.isConnected } returns true
            every { mockController.currentTimeline } answers { timelineOf(items.toList()) }
            listOf(player, mockController).forEach { target ->
                every { target.currentMediaItem } answers { items.getOrNull(currentIndex) }
                every { target.currentMediaItemIndex } answers { currentIndex }
                every { target.mediaItemCount } answers { items.size }
                every { target.getMediaItemAt(any()) } answers { items[firstArg<Int>()] }
                every { target.setMediaItem(any(), any<Long>()) } answers {
                    items.clear()
                    items += firstArg<MediaItem>()
                    currentIndex = 0
                    val started = onStarted
                    onStarted = null
                    started?.invoke()
                }
                every { target.addMediaItems(any<Int>(), any()) } answers {
                    val added = secondArg<List<MediaItem>>()
                    if (items.isNotEmpty() && firstArg<Int>() <= currentIndex) currentIndex += added.size
                    items.addAll(firstArg(), added)
                }
                every { target.clearMediaItems() } answers {
                    items.clear()
                    currentIndex = 0
                }
                every { target.seekTo(any<Int>(), any()) } answers { currentIndex = firstArg() }
            }
        }
    }

    @Nested
    @DisplayName("Building the queue")
    inner class QueueBuildingTests {

        private fun songs(ids: IntRange) = ids.map { id ->
            Song(
                id = "$id", title = "Song $id", artist = "Artist", artistId = 1L,
                album = "Album", albumId = 1L, path = "/storage/emulated/0/Music/$id.mp3",
                contentUriString = "content://media/external/audio/media/$id",
                albumArtUriString = null, duration = 180_000L, mimeType = "audio/mpeg",
                bitrate = 320_000, sampleRate = 44_100
            )
        }

        private val backgroundWork = HoldableDispatcher(testDispatcher)

        private fun TestScope.createQueueViewModel(): PlayerViewModel {
            every { mockLibraryStateHolder.lookupCachedSong(any()) } returns null
            val viewModel = createViewModel(
                object : DispatcherProvider {
                    override val main: CoroutineDispatcher = testDispatcher
                    override val io: CoroutineDispatcher = testDispatcher
                    override val default: CoroutineDispatcher = backgroundWork
                },
                PlaylistDismissUndoStateHolder(mockContext)
            )
            advanceUntilIdle()
            return viewModel
        }

        private fun TestScope.settle() {
            advanceTimeBy(500)
            runCurrent()
        }

        /** Leaves the next queue with its first song only until [backgroundWork] is released. */
        private fun FakeQueue.holdRestOfNextQueue() {
            onStarted = { backgroundWork.holding = true }
        }

        @Test
        fun `songs added while the rest of a queue is attached end up around all of it`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            queue.holdRestOfNextQueue()
            viewModel.playSongs(songs(1..6), songs(3..3).single(), "Album")
            settle()

            viewModel.addSelectedLast(songs(10..11))
            viewModel.addSelectedToQueue(songs(8..9))
            viewModel.addSongNextToQueue(songs(7..7).single())
            settle()
            assertEquals(listOf("3"), queue.ids)

            backgroundWork.release()
            advanceUntilIdle()

            assertEquals(listOf("1", "2", "3", "7", "8", "9", "4", "5", "6", "10", "11"), queue.ids)
        }

        @Test
        fun `songs added to the queue play in the order they were added, before the rest of the album`() = runTest {
            HandQueueMarks().use {
                val queue = FakeQueue()
                val viewModel = createQueueViewModel()
                viewModel.playSongs(songs(1..4), songs(2..2).single(), "Album")
                advanceUntilIdle()

                viewModel.addSongToQueue(songs(10..10).single())
                viewModel.addSelectedToQueue(songs(11..12))
                viewModel.addSongNextToQueue(songs(13..13).single())
                viewModel.playSongLast(songs(14..14).single())
                viewModel.addSongToQueue(songs(15..15).single())
                advanceUntilIdle()

                assertEquals(listOf("1", "2", "13", "10", "11", "12", "15", "3", "4", "14"), queue.ids)

                // Those that have played no longer count.
                queue.currentIndex = 7
                viewModel.addSongToQueue(songs(16..16).single())
                advanceUntilIdle()

                assertEquals(listOf("3", "16", "4", "14"), queue.ids.drop(7))
            }
        }

        @Test
        fun `undoing a dismissal remembers which songs were queued by hand`() = runTest {
            HandQueueMarks().use {
                val queue = FakeQueue()
                val viewModel = createQueueViewModel()
                viewModel.playSongs(songs(1..3), songs(1..1).single(), "Album")
                advanceUntilIdle()
                viewModel.addSongToQueue(songs(10..10).single())
                advanceUntilIdle()
                stablePlayerStateFlow.value = StablePlayerState(currentSong = songs(1..1).single())
                every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(songs(1..10))

                viewModel.dismissPlaylistAndShowUndo()
                runCurrent()
                viewModel.undoDismissPlaylist()
                advanceUntilIdle()
                viewModel.addSongToQueue(songs(11..11).single())
                advanceUntilIdle()

                assertEquals(listOf("1", "10", "11", "2", "3"), queue.ids)
            }
        }

        @Test
        fun `a large selection plays next in its own order with few calls`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()

            viewModel.addSelectedAsNext(songs(100..1_299))
            advanceUntilIdle()

            assertEquals(listOf("1") + (100..1_299).map { "$it" } + "2", queue.ids)
            verify(atMost = 3) { mockController.addMediaItems(any<Int>(), any()) }
            verify(exactly = 0) { mockController.addMediaItem(any<MediaItem>()) }
        }

        @Test
        fun `a player dismissed while its queue is attached stays empty`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            queue.holdRestOfNextQueue()
            viewModel.playSongs(songs(1..6), songs(3..3).single(), "Album")
            settle()
            viewModel.addSongToQueue(songs(7..7).single())
            settle()
            assertEquals(listOf("3"), queue.ids)

            viewModel.dismissPlaylistAndShowUndo()
            backgroundWork.release()
            advanceUntilIdle()

            assertEquals(emptyList<String>(), queue.ids)
            assertTrue(viewModel.playerUiState.value.currentPlaybackQueue.isEmpty())
        }

        @Test
        fun `songs still loading when the player is dismissed do not start`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val loaded = CompletableDeferred<List<Song>>()
            every { mockMusicRepository.getSongsForArtist(5L) } returns
                kotlinx.coroutines.flow.flow { emit(loaded.await()) }

            viewModel.playArtist(Artist(id = 5L, name = "Artist", songCount = 2))
            settle()
            viewModel.dismissPlaylistAndShowUndo()
            loaded.complete(songs(1..2))
            advanceUntilIdle()

            assertEquals(emptyList<String>(), queue.ids)
        }

        @Test
        fun `undoing a dismissal brings back the paused place, the order and its shuffle`() = runTest {
            val queue = FakeQueue()
            val shuffled = songs(1..5).shuffled(kotlin.random.Random(2))
            val source = PlaybackQueueSource.Album(9L)
            every { mockPlaybackStateHolder.currentPosition } returns MutableStateFlow(137_000L)
            every { mockQueueStateHolder.originalQueueOrder } returns songs(1..5)
            every { mockQueueStateHolder.originalQueuePlaylistIds } returns null
            val viewModel = createQueueViewModel()
            viewModel.playSongs(shuffled, shuffled[2], "Album", source = source)
            advanceUntilIdle()
            stablePlayerStateFlow.value =
                StablePlayerState(currentSong = shuffled[2], playWhenReady = false, isShuffleEnabled = true)

            viewModel.dismissPlaylistAndShowUndo()
            runCurrent()
            assertEquals(emptyList<String>(), queue.ids)
            clearMocks(queue.player, answers = false)
            val states = mutableListOf<(StablePlayerState) -> StablePlayerState>()
            every { mockPlaybackStateHolder.updateStablePlayerState(capture(states)) } just runs

            viewModel.undoDismissPlaylist()
            advanceUntilIdle()

            assertEquals(shuffled.map { it.id }, queue.ids)
            assertEquals(2, queue.currentIndex)
            verify { queue.player.setMediaItem(any(), 137_000L) }
            verify(exactly = 0) { queue.player.play() }
            verify { mockQueueStateHolder.setOriginalQueueOrder(songs(1..5), null) }
            val restored = states.fold(StablePlayerState()) { state, update -> update(state) }
            assertTrue(restored.isShuffleEnabled)
            assertEquals(false, restored.playWhenReady)
            assertEquals("Album", viewModel.queueOrigin.value.name)
            assertEquals(source, viewModel.queueOrigin.value.source)
        }

        @Test
        fun `undoing a dismissal during a restore brings back the songs still missing`() = runTest {
            val queue = FakeQueue()
            val saved = songs(1..6).map { MediaItem.Builder().setMediaId(it.id).build() }
            val complete: suspend (List<MediaItem>) -> List<MediaItem> =
                { held -> saved.subList(0, 2) + held + saved.subList(4, 6) }
            every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(songs(1..6))
            val viewModel = createQueueViewModel()
            queue.items += saved.subList(2, 4)
            queue.currentIndex = 1
            every { mockQueueStateHolder.restoringQueue } returns complete
            stablePlayerStateFlow.value = StablePlayerState(currentSong = songs(4..4).single())

            viewModel.dismissPlaylistAndShowUndo()
            runCurrent()
            every { mockQueueStateHolder.restoringQueue } returns null
            viewModel.undoDismissPlaylist()
            advanceUntilIdle()

            assertEquals((1..6).map { "$it" }, queue.ids)
            assertEquals(3, queue.currentIndex)
        }

        @Test
        fun `a started queue is completed after its activity is gone`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            queue.holdRestOfNextQueue()
            viewModel.playSongs(songs(1..4), songs(2..2).single(), "Album")
            settle()

            viewModel.viewModelScope.cancel()
            backgroundWork.release()
            advanceUntilIdle()

            assertEquals(listOf("1", "2", "3", "4"), queue.ids)
        }

        @Test
        fun `a pick that waited for the queue does not replace a later one`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            queue.holdRestOfNextQueue()
            viewModel.playSongs(songs(1..4), songs(1..1).single(), "Album")
            settle()
            val shown = viewModel.playerUiState.value.currentPlaybackQueue

            viewModel.showAndPlaySong(shown[2], shown, "Album", indexInQueue = 2)
            viewModel.showAndPlaySong(shown[0], shown, "Album", indexInQueue = 0)
            backgroundWork.release()
            advanceUntilIdle()

            assertEquals(listOf("1", "2", "3", "4"), queue.ids)
            assertEquals(0, queue.currentIndex)
        }

        @Test
        fun `songs added while the next queue is starting end up in that queue`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()
            val nextSongIsReady = CompletableDeferred<Unit>()
            coEvery { mockDualPlayerEngine.resolveMediaItem(any()) } coAnswers {
                nextSongIsReady.await()
                firstArg()
            }

            backgroundWork.holding = true
            viewModel.addSelectedToQueue(songs(8..9))
            viewModel.playSongs(songs(20..21), songs(20..20).single(), "Next album")
            backgroundWork.release()
            settle()
            assertEquals(listOf("1", "2"), queue.ids)

            nextSongIsReady.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf("20", "8", "9", "21"), queue.ids)
        }

        @Test
        fun `a selection still being looked up is not added to a dismissed player`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val found = CompletableDeferred<List<Song>>()
            every { mockMusicRepository.getMusicByGenre("Rock") } returns
                kotlinx.coroutines.flow.flow { emit(found.await()) }
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()

            viewModel.addSelectedGenresToQueue(listOf(com.pixel.player.data.model.Genre(id = "rock", name = "Rock")))
            settle()
            viewModel.dismissPlaylistAndShowUndo()
            found.complete(songs(8..9))
            advanceUntilIdle()

            assertEquals(emptyList<String>(), queue.ids)
        }

        @Test
        fun `after a sync another song of the same list starts from the new files`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns listOf(1L, 2L, 3L)
            every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(songs(1..3))
            viewModel.showAndPlaySongFromLibrary(songs(1..1).single())
            advanceUntilIdle()
            isSyncingFlow.value = false
            advanceUntilIdle()

            // The playing song goes on.
            viewModel.showAndPlaySongFromLibrary(songs(1..1).single())
            advanceUntilIdle()
            verify(exactly = 1) { queue.player.setMediaItem(any(), any<Long>()) }

            val renamed = songs(1..3).map { it.copy(path = "/storage/emulated/0/Music/new-${it.id}.mp3") }
            every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(renamed)
            viewModel.showAndPlaySongFromLibrary(renamed[2])
            advanceUntilIdle()

            verify(exactly = 2) { queue.player.setMediaItem(any(), any<Long>()) }
            assertEquals(renamed, viewModel.playerUiState.value.currentPlaybackQueue.toList())
            assertEquals(2, queue.currentIndex)
        }

        @Test
        fun `a library tap starts its song before the library is read and then queues all of it`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val rows = CompletableDeferred<List<Song>>()
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns listOf(1L, 2L, 3L, 4L)
            every { mockMusicRepository.getSongsByIds(listOf("1", "2", "3", "4")) } returns
                kotlinx.coroutines.flow.flow { emit(rows.await()) }
            // What the recently played songs remember is from before the last sync.
            every { mockLibraryStateHolder.snapshotCachedSongsById() } returns
                songs(1..4).associate { it.id to it.copy(title = "Old title") }

            viewModel.showAndPlaySongFromLibrary(songs(3..3).single())
            settle()
            assertEquals(listOf("3"), queue.ids)

            rows.complete(songs(1..4))
            advanceUntilIdle()

            assertEquals(listOf("1", "2", "3", "4"), queue.ids)
            assertEquals(2, queue.currentIndex)
            assertEquals(songs(1..4), viewModel.playerUiState.value.currentPlaybackQueue.toList())

            // Another song of the loaded library only needs a seek.
            viewModel.showAndPlaySongFromLibrary(songs(1..1).single())
            advanceUntilIdle()
            assertEquals(0, queue.currentIndex)
            verify(exactly = 1) { queue.player.setMediaItem(any(), any<Long>()) }
        }

        @Test
        fun `a second library tap while the queue is attached ends with the whole library`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns (1L..6L).toList()
            every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(songs(1..6))
            queue.holdRestOfNextQueue()
            viewModel.showAndPlaySongFromLibrary(songs(2..2).single())
            settle()
            assertEquals(listOf("2"), queue.ids)

            viewModel.showAndPlaySongFromLibrary(songs(5..5).single())
            settle()
            backgroundWork.release()
            advanceUntilIdle()

            assertEquals((1..6).map { "$it" }, queue.ids)
            assertEquals("5", queue.ids[queue.currentIndex])
        }

        @Test
        fun `picking a queued song during a crossfade keeps the loaded queue`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..4), songs(1..1).single(), "Album")
            advanceUntilIdle()
            every { mockDualPlayerEngine.isTransitionRunning() } returns true

            viewModel.showAndPlaySong(
                song = songs(4..4).single(),
                contextSongs = viewModel.playerUiState.value.currentPlaybackQueue,
                queueName = "Album",
                indexInQueue = 3
            )
            settle()

            verify { mockController.seekTo(3, 0L) }
            verify(exactly = 1) { queue.player.setMediaItem(any(), any<Long>()) }
        }

        @Test
        fun `the latest request plays even when an earlier one finishes loading after it`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val slowIds = CompletableDeferred<List<Long>>()
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } coAnswers { slowIds.await() }
            every { mockMusicRepository.getSongsByIds(any()) } returns flowOf(songs(1..3))

            viewModel.shuffleAllSongs()
            settle()
            viewModel.playSongs(songs(10..11), songs(10..10).single(), "Album")
            advanceUntilIdle()
            slowIds.complete(listOf(1L, 2L, 3L))
            advanceUntilIdle()

            assertEquals(listOf("10", "11"), queue.ids)
        }

        @Test
        fun `starting a song before the first frame connects by itself`() = runTest {
            val queue = FakeQueue()
            every { mockDualPlayerEngine.masterPlayerOrNull } returns null
            val viewModel = createQueueViewModel()

            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()

            assertEquals(listOf("1", "2"), queue.ids)
        }

        @Test
        fun `an opened file plays before the rest of its folder is read`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val file = CompletableDeferred<ExternalSong?>()
            val following = CompletableDeferred<List<Song>>()
            coEvery { mockExternalMediaStateHolder.openSong(any()) } coAnswers { file.await() }
            coEvery { mockExternalMediaStateHolder.loadFollowingSongs(any()) } coAnswers { following.await() }

            viewModel.playExternalUri(mockk(relaxed = true))
            settle()
            assertTrue(viewModel.externalFileState.value is ExternalFileState.Opening)

            file.complete(ExternalSong(songs(1..1).single()))
            settle()
            assertEquals(listOf("1"), queue.ids)
            assertEquals(ExternalFileState.Idle, viewModel.externalFileState.value)

            following.complete(songs(2..3))
            advanceUntilIdle()
            assertEquals(listOf("1", "2", "3"), queue.ids)
        }

        @ParameterizedTest
        @ValueSource(booleans = [true, false])
        fun `a file whose card is closed before it starts never plays`(connectsBeforeFileIsRead: Boolean) = runTest {
            val queue = FakeQueue()
            every { mockDualPlayerEngine.masterPlayerOrNull } returns null
            val connection = mockk<ListenableFuture<MediaController>>(relaxed = true)
            val onConnected = mutableListOf<Runnable>()
            every { connection.get() } returns mockController
            every { connection.addListener(capture(onConnected), any()) } just runs
            every { mockMediaControllerFactory.create(any(), any(), any()) } returns connection
            val viewModel = createQueueViewModel()
            val file = CompletableDeferred<ExternalSong?>()
            coEvery { mockExternalMediaStateHolder.openSong(any()) } coAnswers { file.await() }
            if (connectsBeforeFileIsRead) {
                viewModel.connectToSession()
                onConnected.forEach { it.run() }
            }

            viewModel.playExternalUri(mockk(relaxed = true))
            settle()
            if (!connectsBeforeFileIsRead) {
                file.complete(ExternalSong(songs(1..1).single()))
                settle()
            }
            assertEquals(1, onConnected.size)
            assertTrue(viewModel.externalFileState.value is ExternalFileState.Opening)

            viewModel.cancelOpeningExternalFile()
            if (connectsBeforeFileIsRead) {
                file.complete(ExternalSong(songs(1..1).single()))
            } else {
                onConnected.forEach { it.run() }
            }
            advanceUntilIdle()

            assertEquals(emptyList<String>(), queue.ids)
            verify(exactly = 0) { queue.player.play() }
        }

        @Test
        fun `a second opened file replaces one that is still loading`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            val slowUri = mockk<Uri>(relaxed = true)
            val nextUri = mockk<Uri>(relaxed = true)
            val slowFile = CompletableDeferred<ExternalSong?>()
            val nextFile = CompletableDeferred<ExternalSong?>()
            coEvery { mockExternalMediaStateHolder.openSong(slowUri) } coAnswers { slowFile.await() }
            coEvery { mockExternalMediaStateHolder.openSong(nextUri) } coAnswers { nextFile.await() }
            coEvery { mockExternalMediaStateHolder.loadFollowingSongs(any()) } returns emptyList()

            viewModel.playExternalUri(slowUri)
            settle()
            viewModel.playExternalUri(nextUri)
            slowFile.complete(ExternalSong(songs(1..1).single()))
            settle()
            assertTrue(viewModel.externalFileState.value is ExternalFileState.Opening)
            assertEquals(emptyList<String>(), queue.ids)

            nextFile.complete(ExternalSong(songs(2..2).single()))
            advanceUntilIdle()
            assertEquals(listOf("2"), queue.ids)
            assertEquals(ExternalFileState.Idle, viewModel.externalFileState.value)
        }

        @Test
        fun `a file that cannot be opened leaves the queue and is reported once messages are shown`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            every { mockContext.getString(R.string.external_playback_error) } returns "Cannot open"
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()
            coEvery { mockExternalMediaStateHolder.openSong(any()) } returns null

            viewModel.playExternalUri(mockk(relaxed = true))
            advanceUntilIdle()

            assertEquals(ExternalFileState.Failed, viewModel.externalFileState.value)
            assertEquals(listOf("1", "2"), queue.ids)
            viewModel.toastEvents.test { assertEquals("Cannot open", awaitItem()) }
        }

        @Test
        fun `a bookmark replaces the queue only for another song that still exists`() = runTest {
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            every { mockMusicRepository.getSong("4") } returns flowOf(songs(4..4).single())
            viewModel.playSongs(songs(1..3), songs(2..2).single(), "Album")
            advanceUntilIdle()

            for (id in listOf("2", "radio:station", "77")) {
                viewModel.playSongAtPosition(id, 95_000L)
                advanceUntilIdle()
            }
            assertEquals(listOf("1", "2", "3"), queue.ids)
            verify(exactly = 1) { queue.player.setMediaItem(any(), any<Long>()) }
            verify(exactly = 1) { mockPlaybackStateHolder.seekTo(95_000L) }

            viewModel.playSongAtPosition("4", 95_000L)
            advanceUntilIdle()
            assertEquals(listOf("4"), queue.ids)
            verify { queue.player.setMediaItem(any(), 95_000L) }
        }

        @Test
        fun `deleting another song keeps the playing one's place and the name of the queue`() = runTest {
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..3), songs(1..1).single(), "Album")
            advanceUntilIdle()
            clearMocks(mockPlaybackStateHolder, answers = false)

            viewModel.removeSongs(songs(3..3))
            advanceUntilIdle()

            val state = viewModel.playerUiState.value
            assertEquals(listOf("1", "2"), state.currentPlaybackQueue.map { it.id })
            assertEquals("Album", mockQueueStateHolder.queueOrigin.value.name)
            verify(exactly = 0) { mockPlaybackStateHolder.setCurrentPosition(any()) }
        }

        @Test
        fun `new metadata on the playing item does not start its song again`() = runTest {
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..3), songs(1..1).single(), "Album")
            advanceUntilIdle()
            val listener = controllerListener()
            controllerRepeatMode = Player.REPEAT_MODE_ALL
            stablePlayerStateFlow.value =
                StablePlayerState(currentSong = songs(1..1).single(), currentMediaItemIndex = 0)
            clearMocks(mockPlaybackStateHolder, answers = false)

            // The controller repeats the reason of the last real transition.
            listener.onMediaItemTransition(
                mockController.currentMediaItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            )
            settle()

            verify(exactly = 0) { mockPlaybackStateHolder.onPlaybackOccurrenceTransition(any()) }
            verify(exactly = 0) { mockPlaybackStateHolder.reshuffleForRepeat(any(), any(), any(), any()) }

            // The same song starting over jumps back to its beginning.
            val position = Player.PositionInfo(null, 0, null, null, 0, 0L, 0L, -1, -1)
            listener.onPositionDiscontinuity(position, position, Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
            listener.onMediaItemTransition(
                mockController.currentMediaItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            )
            settle()

            verify(exactly = 1) { mockPlaybackStateHolder.onPlaybackOccurrenceTransition("1") }
        }

        private fun keepWholeLibraryShuffleOn() {
            every { mockUserPreferencesRepository.persistentShuffleEnabledFlow } returns flowOf(true)
            every { mockUserPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.WHOLE_LIBRARY)
            stablePlayerStateFlow.value = StablePlayerState(isShuffleEnabled = true)
            applyPlayerStateUpdates()
        }

        private fun applyPlayerStateUpdates() {
            every { mockPlaybackStateHolder.updateStablePlayerState(any()) } answers {
                stablePlayerStateFlow.update(firstArg<(StablePlayerState) -> StablePlayerState>())
            }
        }

        private fun controllerListener(): Player.Listener {
            val listeners = mutableListOf<Player.Listener>()
            verify { mockController.addListener(capture(listeners)) }
            return listeners.last()
        }

        @Test
        fun `Play next to a Shuffle button plays in order and turns kept shuffle off`() = runTest {
            keepWholeLibraryShuffleOn()
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()

            viewModel.playSongs(songs(1..20), songs(1..1).single(), "Playlist", startUnshuffled = true)
            advanceUntilIdle()

            assertEquals((1..20).map { "$it" }, queue.ids)
            assertEquals(false, stablePlayerStateFlow.value.isShuffleEnabled)
            coVerify { mockUserPreferencesRepository.setShuffleOn(false) }
        }

        @Test
        fun `a radio does not queue the library while whole library shuffle is on`() = runTest {
            keepWholeLibraryShuffleOn()
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()

            viewModel.playSongs(songs(1..1), songs(1..1).single(), "Song 1 Radio", mixWithLibrary = false)
            advanceUntilIdle()

            assertEquals(listOf("1"), queue.ids)
            assertEquals("Song 1 Radio", viewModel.queueOrigin.value.name)
            coVerify(exactly = 0) { mockQueueStateHolder.libraryShuffleSource(any(), any()) }
        }

        @Test
        fun `the only song of a queue is not shown as playing once it failed`() = runTest {
            applyPlayerStateUpdates()
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..1), songs(1..1).single(), "Search")
            advanceUntilIdle()
            assertTrue(stablePlayerStateFlow.value.showPauseButton)

            every { mockController.playWhenReady } returns false
            every { mockController.playbackState } returns Player.STATE_IDLE
            controllerListener().onPlayerError(mockk(relaxed = true))

            assertEquals(false, stablePlayerStateFlow.value.isPlaying)
            assertEquals(false, stablePlayerStateFlow.value.showPauseButton)
        }

        @Test
        fun `lyrics of a song that starts while the app is not open load once it is`() = runTest {
            applyPlayerStateUpdates()
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Album")
            advanceUntilIdle()
            clearMocks(mockLyricsStateHolder, answers = false)

            viewModel.onMainActivityStop()
            mockController.seekTo(1, 0L)
            controllerListener().onMediaItemTransition(
                mockController.currentMediaItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            )
            settle()
            verify(exactly = 0) { mockLyricsStateHolder.loadLyricsForSong(any(), any()) }

            viewModel.onMainActivityStart()
            verify { mockLyricsStateHolder.loadLyricsForSong(match { it.id == "2" }, any()) }
        }

        @Test
        fun `the position a pause fade stops at is shown`() = runTest {
            val fade = MutableStateFlow<PlayPauseFade?>(null)
            every { mockDualPlayerEngine.sessionFade } returns fade
            applyPlayerStateUpdates()
            val queue = FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..1), songs(1..1).single(), "Album")
            advanceUntilIdle()

            fade.value = PlayPauseFade(toPause = true, settledVolume = 1f)
            advanceUntilIdle()
            every { queue.player.playWhenReady } returns false
            every { queue.player.currentPosition } returns 143_400L
            fade.value = null
            advanceUntilIdle()

            verify { mockPlaybackStateHolder.syncCurrentPositionFromPlayer("1", 143_400L) }
        }

        @Test
        fun `lyrics of the first song in an empty player load`() = runTest {
            applyPlayerStateUpdates()
            FakeQueue()
            val viewModel = createQueueViewModel()
            val listener = controllerListener()
            viewModel.playSongs(songs(1..1), songs(1..1).single(), "Album")
            advanceUntilIdle()
            assertTrue(stablePlayerStateFlow.value.isLoadingLyrics)

            // ExoPlayer reports no discontinuity when the timeline was empty before.
            listener.onTimelineChanged(
                mockController.currentTimeline,
                Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED
            )
            listener.onMediaItemTransition(
                mockController.currentMediaItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
            )
            settle()

            verify { mockLyricsStateHolder.loadLyricsForSong(match { it.id == "1" }, any()) }
        }

        @Test
        fun `Playing from follows its playlist when it is renamed and deleted`() = runTest {
            val name = MutableStateFlow<String?>("Old name")
            every { mockPlaylistPreferencesRepository.observePlaylistName("p") } returns name
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..2), songs(1..1).single(), "Old name", playlistId = "p")
            advanceUntilIdle()

            name.value = "New name"
            advanceUntilIdle()
            assertEquals("New name", viewModel.queueOrigin.value.name)
            assertEquals(PlaybackQueueSource.Playlist("p"), viewModel.queueOrigin.value.source)

            name.value = null
            advanceUntilIdle()
            assertEquals("New name", viewModel.queueOrigin.value.name)
            assertEquals(null, viewModel.queueOrigin.value.source)
        }

        @Test
        fun `a repeated queue that wraps in a crossfade is mixed again once the crossfade ends`() = runTest {
            FakeQueue()
            val viewModel = createQueueViewModel()
            viewModel.playSongs(songs(1..3), songs(1..1).single(), "Album")
            advanceUntilIdle()
            controllerRepeatMode = Player.REPEAT_MODE_ALL
            every { mockDualPlayerEngine.isTransitionRunning() } returns true

            controllerListener().onMediaItemTransition(
                mockController.currentMediaItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            )
            settle()
            verify(exactly = 0) { mockPlaybackStateHolder.reshuffleForRepeat(any(), any(), any(), any()) }

            every { mockDualPlayerEngine.isTransitionRunning() } returns false
            settle()
            verify(exactly = 1) { mockPlaybackStateHolder.reshuffleForRepeat(any(), any(), any(), any()) }
        }
    }

    private fun timelineOf(items: List<MediaItem>) = mockk<androidx.media3.common.Timeline> {
        every { windowCount } returns items.size
        every { getWindow(any(), any()) } answers {
            secondArg<androidx.media3.common.Timeline.Window>().also { it.mediaItem = items[firstArg()] }
        }
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Nested
    @DisplayName("GetSongUrisForGenre Tests")
    inner class GetSongUrisForGenreTests {

        private val song1 = Song(id = "1", title = "Song 1", artist = "Artist A", genre = "Rock", albumArtUriString = "rock_cover1.png", artistId = 1L, albumId = 1L, contentUriString = "content://dummy/1", duration = 180000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song2 = Song(id = "2", title = "Song 2", artist = "Artist B", genre = "Pop", albumArtUriString = "pop_cover1.png", artistId = 2L, albumId = 2L, contentUriString = "content://dummy/2", duration = 200000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song3 = Song(id = "3", title = "Song 3", artist = "Artist A", genre = "Rock", albumArtUriString = "rock_cover2.png", artistId = 3L, albumId = 3L, contentUriString = "content://dummy/3", duration = 190000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song4 = Song(id = "4", title = "Song 4", artist = "Artist C", genre = "Jazz", albumArtUriString = "jazz_cover1.png", artistId = 4L, albumId = 4L, contentUriString = "content://dummy/4", duration = 210000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song5 = Song(id = "5", title = "Song 5", artist = "Artist A", genre = "Rock", albumArtUriString = "rock_cover3.png", artistId = 5L, albumId = 5L, contentUriString = "content://dummy/5", duration = 220000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song6 = Song(id = "6", title = "Song 6", artist = "Artist A", genre = "Rock", albumArtUriString = "rock_cover4.png", artistId = 6L, albumId = 6L, contentUriString = "content://dummy/6", duration = 230000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song7 = Song(id = "7", title = "Song 7", artist = "Artist A", genre = "Rock", albumArtUriString = "rock_cover5.png", artistId = 7L, albumId = 7L, contentUriString = "content://dummy/7", duration = 240000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song8 = Song(id = "8", title = "Song 8", artist = "Artist A", genre = "Rock", albumArtUriString = "", artistId = 8L, albumId = 8L, contentUriString = "content://dummy/8", duration = 250000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song9 = Song(id = "9", title = "Song 9", artist = "Artist D", genre = null, albumArtUriString = "null_genre_cover.png", artistId = 9L, albumId = 9L, contentUriString = "content://dummy/9", duration = 260000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")

        private fun setupViewModelWithSongs(songs: List<Song>) {
            testDispatcher.scheduler.advanceUntilIdle()
            
            val genreSlot = slot<String>()
            every { mockMusicRepository.getMusicByGenre(capture(genreSlot)) } answers {
                val genre = genreSlot.captured
                val filtered = songs.filter { it.genre.equals(genre, ignoreCase = true) }
                flowOf(filtered)
            }
        }

        @Test
        fun `single song with genre returns its cover`() = runTest {
            val testSongs = listOf(song1)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertEquals(listOf("rock_cover1.png"), uris)
        }

        @Test
        fun `multiple songs with same genre return all covers`() = runTest {
            val testSongs = listOf(song1, song3)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertEquals(listOf("rock_cover1.png", "rock_cover2.png"), uris)
        }

        @Test
        fun `no songs with genre returns empty list`() = runTest {
            val testSongs = listOf(song2, song4)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertTrue(uris.isEmpty())
        }
        
        @Test
        fun `genre with more than 3 songs returns first 4 valid covers`() = runTest {
            val testSongs = listOf(song1, song3, song5, song6, song7)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertEquals(4, uris.size)
            assertEquals(listOf("rock_cover1.png", "rock_cover2.png", "rock_cover3.png", "rock_cover4.png"), uris)
        }

        @Test
        fun `songs with blank album art are ignored`() = runTest {
            val testSongs = listOf(song1, song8)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertEquals(listOf("rock_cover1.png"), uris)
        }

        @Test
        fun `empty allSongs list returns empty list for any genre`() = runTest {
            setupViewModelWithSongs(emptyList())

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertTrue(uris.isEmpty())
        }

        @Test
        fun `case insensitive genre matching`() = runTest {
            val testSongs = listOf(song1, song3)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("rOcK").first()
            assertEquals(listOf("rock_cover1.png", "rock_cover2.png"), uris)
        }

        @Test
        fun `genre not found among songs with null genres`() = runTest {
            val testSongs = listOf(song9)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertTrue(uris.isEmpty())
        }
         @Test
        fun `songs with null genre do not match specific genre query`() = runTest {
            val testSongs = listOf(song1, song9)
            setupViewModelWithSongs(testSongs)

            val uris = playerViewModel.getSongUrisForGenre("Rock").first()
            assertEquals(listOf("rock_cover1.png"), uris)
        }
    }

    @Nested
    inner class ConnectingToARunningSession {
        private val answer = com.google.common.util.concurrent.SettableFuture
            .create<androidx.media3.session.SessionResult>()
        private val shuffleStatesSent = mutableListOf<Boolean>()

        @BeforeEach
        fun setUpSession() {
            mockkConstructor(Bundle::class)
            every { mockController.currentMediaItem } returns null
            every { mockPlaybackStateHolder.updateStablePlayerState(any()) } answers {
                stablePlayerStateFlow.update(firstArg<(StablePlayerState) -> StablePlayerState>())
            }
            every { mockController.sendCustomCommand(any(), any()) } returns mockk(relaxed = true)
            every {
                mockController.sendCustomCommand(
                    match { it.customAction == MusicNotificationProvider.CUSTOM_COMMAND_GET_SHUFFLE_STATE },
                    any()
                )
            } returns answer
            every { anyConstructed<Bundle>().putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, any()) } answers {
                shuffleStatesSent += secondArg<Boolean>()
            }
        }

        private fun answerWithShuffle(enabled: Boolean) {
            every { anyConstructed<Bundle>().getBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED) } returns enabled
            answer.set(
                androidx.media3.session.SessionResult(androidx.media3.session.SessionResult.RESULT_SUCCESS, Bundle())
            )
        }

        @Test
        fun `shuffle and repeat changed while the app was closed are shown, not undone`() = runTest {
            controllerRepeatMode = Player.REPEAT_MODE_ALL
            _repeatModeFlow.value = Player.REPEAT_MODE_OFF

            createViewModel(testDispatchers)
            advanceUntilIdle()
            answerWithShuffle(true)
            advanceUntilIdle()

            assertTrue(stablePlayerStateFlow.value.isShuffleEnabled)
            assertEquals(Player.REPEAT_MODE_ALL, stablePlayerStateFlow.value.repeatMode)
            assertEquals(emptyList<Boolean>(), shuffleStatesSent)
            assertEquals(emptyList<Int>(), controllerRepeatModeWrites)
        }

        @Test
        fun `a queue started before the session answers keeps its own shuffle state`() = runTest {
            val viewModel = createViewModel(testDispatchers)
            advanceUntilIdle()

            viewModel.playSongs(listOf(Song.emptySong()), Song.emptySong())
            answerWithShuffle(true)

            assertEquals(false, stablePlayerStateFlow.value.isShuffleEnabled)
            assertEquals(listOf(false), shuffleStatesSent)
            viewModel.viewModelScope.cancel()
        }

        @Test
        fun `a song of a session that was closed since is no longer shown`() = runTest {
            stablePlayerStateFlow.value = StablePlayerState(currentSong = Song.emptySong().copy(id = "7"))

            createViewModel(testDispatchers)
            advanceUntilIdle()
            assertEquals("7", stablePlayerStateFlow.value.currentSong?.id)
            answerWithShuffle(false)
            advanceUntilIdle()

            assertEquals(null, stablePlayerStateFlow.value.currentSong)
        }

        @Test
        fun `a cold launch builds no player until it is told to connect`() = runTest {
            every { mockDualPlayerEngine.masterPlayerOrNull } returns null
            clearMocks(mockMediaControllerFactory, mockDualPlayerEngine, answers = false)
            val viewModel = createViewModel(testDispatchers)

            viewModel.onMainActivityStart()
            advanceUntilIdle()
            verify(exactly = 0) { mockMediaControllerFactory.create(any(), any(), any()) }
            verify(exactly = 0) { mockDualPlayerEngine.masterPlayer }

            viewModel.connectToSession()
            viewModel.connectToSession()
            verify(exactly = 1) { mockMediaControllerFactory.create(any(), any(), any()) }
        }

        @ParameterizedTest
        @ValueSource(ints = [0, 3])
        fun `a session tells whether it restored nothing once it has answered`(restoredSongs: Int) = runTest {
            every { mockDualPlayerEngine.masterPlayer.mediaItemCount } returns restoredSongs
            val viewModel = createViewModel(testDispatchers)
            viewModel.connectToSession()
            advanceUntilIdle()
            assertEquals(false, viewModel.nothingRestored.value)

            answerWithShuffle(false)
            advanceUntilIdle()

            assertEquals(restoredSongs == 0, viewModel.nothingRestored.value)
        }
    }

    @Test
    fun `startup delegates stored folder song sort loading to library state holder without writing it back`() = runTest {
        advanceUntilIdle()

        verify { mockLibraryStateHolder.initialize(any()) }
        verify(exactly = 0) { mockLibraryStateHolder.sortFolderSongs(any(), true) }
        assertEquals(SortOption.FolderSongTitleAZ, playerViewModel.playerUiState.value.currentFolderSongSortOption)
    }

    @Test
    fun `folder song sort changes reach the ui state without touching the folder sort`() = runTest {
        advanceUntilIdle()

        folderSongSortFlow.value = SortOption.FolderSongAlbumArtistDesc
        advanceUntilIdle()

        val state = playerViewModel.playerUiState.value
        assertEquals(SortOption.FolderSongAlbumArtistDesc, state.currentFolderSongSortOption)
        assertEquals(SortOption.FolderNameAZ, state.currentFolderSortOption)
    }

    @Test
    fun `sorting folder songs is persisted through the library state holder`() = runTest {
        playerViewModel.sortFolderSongs(SortOption.FolderSongDuration)

        verify { mockLibraryStateHolder.sortFolderSongs(SortOption.FolderSongDuration, true) }
    }

    @Test
    fun `songs that arrive late do not replace what was picked after them`() = runTest {
        val slow = kotlinx.coroutines.CompletableDeferred<String>()
        val played = mutableListOf<String>()

        playerViewModel.playWhenLoaded({ slow.await() }) { played += it }
        playerViewModel.playWhenLoaded({ "newer" }) { played += it }
        slow.complete("older")
        advanceUntilIdle()

        assertEquals(listOf("newer"), played)
    }

    @Test
    fun `album navigation from player accepts synthetic negative album ids`() = runTest {
        playerViewModel.pageRequests.test {
            playerViewModel.openAlbumFromPlayer(Song.emptySong().copy(id = "-5", albumId = -42L))
            advanceUntilIdle()

            assertEquals(MusicPage.libraryAlbum(-42L), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun `album navigation from player still ignores sentinel album id`() = runTest {
        playerViewModel.pageRequests.test {
            playerViewModel.openAlbumFromPlayer(Song.emptySong().copy(id = "-5", albumId = -1L))
            advanceUntilIdle()

            expectNoEvents()
        }
    }

    @Test
    fun `album navigation from player uses the reindexed album for a queued local track`() = runTest {
        val queuedSong = Song.emptySong().copy(id = "10", albumId = 201L)
        coEvery { mockMusicRepository.getSongsByIdsOnce(listOf(queuedSong.id)) } returns
            listOf(queuedSong.copy(albumId = 202L))

        playerViewModel.pageRequests.test {
            playerViewModel.openAlbumFromPlayer(queuedSong)
            advanceUntilIdle()

            assertEquals(MusicPage.libraryAlbum(202L), awaitItem())
        }
    }

    @Test
    fun `playlist playback keeps playlist id on the initial media item and the original order`() = runTest {
        mockkStatic(Uri::class)
        mockkConstructor(Bundle::class)
        val playbackUri = mockk<Uri>(relaxed = true)
        every { Uri.parse(any()) } returns playbackUri
        every { playbackUri.scheme } returns "content"
        every { anyConstructed<Bundle>().putString(any(), any()) } just Runs
        val player = mockk<Player>(relaxed = true)
        every { mockDualPlayerEngine.masterPlayer } returns player
        val song = Song(
            id = "playlist-song",
            title = "Playlist Song",
            artist = "Artist",
            artistId = 1L,
            album = "Album",
            albumId = 1L,
            path = "/storage/emulated/0/Music/playlist-song.mp3",
            contentUriString = "content://media/external/audio/media/42",
            albumArtUriString = null,
            duration = 180_000L,
            mimeType = "audio/mpeg",
            bitrate = null,
            sampleRate = null,
        )

        playerViewModel.playSongs(
            songsToPlay = listOf(song),
            startSong = song,
            queueName = "Road Trip",
            playlistId = "playlist-42",
        )
        advanceUntilIdle()

        verify { anyConstructed<Bundle>().putString("playlistId", "playlist-42") }
        verify { player.setMediaItem(any(), 0L) }
        verify { mockQueueStateHolder.setOriginalQueueOrder(listOf(song), listOf("playlist-42")) }
    }

    @Test
    fun `toggleFavorite resolves external current song to MediaStore favorite id`() = runTest {
        val externalSong = Song(
            id = "external:content://media/external/audio/media/42",
            title = "External Song",
            artist = "Artist",
            artistId = -1L,
            album = "Album",
            albumId = -1L,
            path = "/storage/emulated/0/Music/external-song.mp3",
            contentUriString = "file:///data/user/0/com.pixel.player/cache/external_audio/audio_42.mp3",
            albumArtUriString = null,
            duration = 180000L,
            mimeType = "audio/mpeg",
            bitrate = null,
            sampleRate = null
        )
        stablePlayerStateFlow.value = StablePlayerState(currentSong = externalSong)

        // MediaStore has the file, but the library leaves it out.
        playerViewModel.toggleFavorite()
        advanceUntilIdle()
        coVerify(exactly = 0) { mockMusicRepository.setFavoriteStatus(any(), any()) }

        every { mockMusicRepository.getSong("42") } returns flowOf(externalSong.copy(id = "42"))
        playerViewModel.toggleFavorite()
        advanceUntilIdle()

        coVerify { mockMusicRepository.setFavoriteStatus("42", true) }
    }

    @Test
    fun `isCurrentSongFavorite resolves external current song before reading favorite ids`() = runTest {
        _favoriteIdsFlow.value = setOf("42")
        val externalSong = Song(
            id = "external:content://media/external/audio/media/42",
            title = "External Song",
            artist = "Artist",
            artistId = -1L,
            album = "Album",
            albumId = -1L,
            path = "/storage/emulated/0/Music/external-song.mp3",
            contentUriString = "file:///data/user/0/com.pixel.player/cache/external_audio/audio_42.mp3",
            albumArtUriString = null,
            duration = 180000L,
            mimeType = "audio/mpeg",
            bitrate = null,
            sampleRate = null
        )

        every { mockMusicRepository.getSong("42") } returns flowOf(externalSong.copy(id = "42"))

        playerViewModel.isCurrentSongFavorite.test {
            assertEquals(false, awaitItem())

            stablePlayerStateFlow.value = StablePlayerState(currentSong = externalSong)
            advanceUntilIdle()

            assertEquals(true, awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Nested
    @DisplayName("Shuffle Functionality")
    inner class ShuffleFunctionalityTests {

        private val song1 = Song(id = "1", title = "Song 1", artist = "Artist A", genre = "Rock", albumArtUriString = "cover1.png", artistId = 1L, albumId = 1L, contentUriString = "content://dummy/1", duration = 180000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song2 = Song(id = "2", title = "Song 2", artist = "Artist B", genre = "Pop", albumArtUriString = "cover2.png", artistId = 2L, albumId = 2L, contentUriString = "content://dummy/2", duration = 200000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")
        private val song3 = Song(id = "3", title = "Song 3", artist = "Artist C", genre = "Jazz", albumArtUriString = "cover3.png", artistId = 3L, albumId = 3L, contentUriString = "content://dummy/3", duration = 210000L, bitrate = null, sampleRate = null, album = "Album", path = "path", mimeType = "audio/mpeg")

        private fun stubShuffledPlayback(
            songs: List<Song>,
            startSong: Song = songs.first()
        ) {
            coEvery {
                mockQueueStateHolder.prepareShuffledQueueSuspending(songs, true)
            } returns Pair(songs, startSong)

            mockkObject(MediaItemBuilder)
            every { MediaItemBuilder.build(any()) } returns MediaItem.Builder()
                .setMediaId("test")
                .setUri("file:///tmp/test.mp3")
                .build()
            val mockedPlaybackUri = mockk<android.net.Uri>(relaxed = true)
            every { mockedPlaybackUri.scheme } returns "file"
            every { MediaItemBuilder.playbackUri(any<Song>()) } returns mockedPlaybackUri

            mockkStatic(android.net.Uri::class)
            every { android.net.Uri.parse(any()) } returns mockk(relaxed = true)
        }

        /** The Songs tab lists [songs] in this order while the library is filtered to [filter]. */
        private fun stubLibrary(songs: List<Song>, filter: StorageFilter = StorageFilter.ALL) {
            holdLibrarySongs(songs)
            coEvery { mockMusicRepository.getSongIdsSorted(any(), filter) } returns songs.map { it.id.toLong() }
        }

        @Test
        fun `shuffleAllSongs leaves out songs the library is filtered to hide`() = runTest {
            stubLibrary(listOf(song1, song2, song3))
            stubLibrary(listOf(song2), filter = StorageFilter.OFFLINE)
            every { mockLibraryStateHolder.currentStorageFilter } returns MutableStateFlow(StorageFilter.OFFLINE)
            stubShuffledPlayback(listOf(song2))
            val viewModel = createViewModel(testDispatchers)
            advanceUntilIdle()

            viewModel.shuffleAllSongs()
            advanceUntilIdle()

            coVerify { mockQueueStateHolder.prepareShuffledQueueSuspending(listOf(song2), true) }
        }

        @Test
        fun `shuffle all publishes and plays every track in a large library`() = runTest {
            val songs = List(2_048) { index ->
                song1.copy(
                    id = index.toString(),
                    albumArtUriString = null,
                    contentUriString = "content://media/external/audio/media/$index"
                )
            }
            stubLibrary(songs)
            val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
            coEvery { mockQueueStateHolder.prepareShuffledQueueSuspending(any(), any(), any()) } coAnswers {
                queueStateHolder.prepareShuffledQueueSuspending(firstArg(), secondArg(), thirdArg())
            }

            mockkStatic(Uri::class)
            val playbackUri = mockk<Uri>(relaxed = true)
            every { Uri.parse(any()) } returns playbackUri
            every { playbackUri.scheme } returns "content"
            coEvery { mockDualPlayerEngine.resolveMediaItem(any()) } answers { firstArg() }

            val player = mockk<Player>(relaxed = true)
            val mediaItems = mutableListOf<MediaItem>()
            val initialMediaItem = slot<MediaItem>()
            every { mockDualPlayerEngine.masterPlayer } returns player
            every { player.setMediaItem(capture(initialMediaItem), 0L) } answers { mediaItems.add(firstArg()) }
            every { player.currentMediaItem } answers { initialMediaItem.captured }
            every { player.mediaItemCount } answers { mediaItems.size }
            every { player.getMediaItemAt(any()) } answers { mediaItems[firstArg<Int>()] }
            every { player.addMediaItems(any(), any()) } answers { mediaItems.addAll(firstArg(), secondArg()) }

            advanceUntilIdle()
            playerViewModel.queueFlow.test {
                assertTrue(awaitItem().isEmpty())

                playerViewModel.shuffleAllSongs()
                val displayedQueue = awaitItem()
                advanceUntilIdle()

                assertEquals(songs.map { it.id }.sorted(), displayedQueue.map { it.id }.sorted())
                assertEquals(initialMediaItem.captured.mediaId, displayedQueue.first().id)
                assertEquals(displayedQueue.map { it.id }, mediaItems.map { it.mediaId })
            }
        }

        @Test
        fun `playRandomSong calls prepareShuffledQueue with startAtZero`() = runTest {
            val randomSongs = listOf(song3, song1, song2)
            stubLibrary(randomSongs)
            stubShuffledPlayback(randomSongs, startSong = song3)

            playerViewModel.playRandomSong()
            advanceUntilIdle()

            coVerify {
                mockQueueStateHolder.prepareShuffledQueueSuspending(
                    randomSongs,
                    true
                )
            }
        }

        @Test
        fun `shuffleFavoriteSongs calls prepareShuffledQueue with startAtZero`() = runTest {
            val favoriteSongs = listOf(song1, song3)
            stubLibrary(favoriteSongs)
            coEvery { mockMusicRepository.getFavoriteSongIdsSorted(any(), StorageFilter.ALL) } returns listOf(1L, 3L)
            stubShuffledPlayback(favoriteSongs, startSong = song1)

            playerViewModel.shuffleFavoriteSongs()
            advanceUntilIdle()

            coVerify {
                mockQueueStateHolder.prepareShuffledQueueSuspending(
                    favoriteSongs,
                    true
                )
            }
        }

        @Test
        fun `playRandomAlbum plays the album in track order without shuffling`() = runTest {
            val album = Album(
                id = 77L,
                title = "Album Roulette",
                artist = "Artist A",
                year = 2024,
                dateAdded = 0L,
                albumArtUriString = null,
                songCount = 3
            )
            val track1 = song3.copy(trackNumber = 1)
            val track2 = song1.copy(trackNumber = 2)
            val track3 = song2.copy(trackNumber = 3)
            every { mockUserPreferencesRepository.minTracksPerAlbumFlow } returns flowOf(1)
            coEvery { mockMusicRepository.getAlbumsPage(any(), any(), any(), any(), any()) } returns listOf(album)
            every { mockMusicRepository.getSongsForAlbum(album.id) } returns flowOf(listOf(track2, track3, track1))
            stubShuffledPlayback(listOf(track1, track2, track3))

            playerViewModel.playRandomAlbum()
            advanceUntilIdle()

            verify {
                mockQueueStateHolder.setOriginalQueueOrder(listOf(track1, track2, track3), listOf(null, null, null))
            }
            coVerify(exactly = 0) { mockQueueStateHolder.prepareShuffledQueueSuspending(any(), any(), any()) }
        }

        @Test
        fun `shuffleRandomArtist calls prepareShuffledQueue with startAtZero`() = runTest {
            val artist = Artist(id = 88L, name = "Artist Roulette", songCount = 3)
            coEvery { mockMusicRepository.getArtistsPage(any(), any(), any(), any()) } returns listOf(artist)
            every { mockMusicRepository.getSongsForArtist(artist.id) } returns flowOf(listOf(song3, song2, song1))
            stubShuffledPlayback(listOf(song3, song2, song1), startSong = song3)

            playerViewModel.shuffleRandomArtist()
            advanceUntilIdle()

            coVerify {
                mockQueueStateHolder.prepareShuffledQueueSuspending(
                    listOf(song3, song2, song1),
                    true
                )
            }
        }

        @Test
        fun `shuffleRandomPlaylist shuffles the songs the playlist's page would show`() = runTest {
            // The stored songs of a smart playlist can be older than what its rule picks now.
            val stored = Playlist(id = "p", name = "Roulette", songIds = listOf(song2.id))
            coEvery { mockPlaylistPreferencesRepository.getPlaylistOnce("p") } returns stored
            coEvery { mockPlaylistContents.songsOf("p") } returns
                PlaylistSongs(stored.copy(songIds = listOf(song3.id, song1.id)), listOf(song3, song1))
            stubShuffledPlayback(listOf(song3, song1))
            coEvery {
                mockQueueStateHolder.prepareShuffledQueueSuspending(listOf(song3, song1), true, "p")
            } returns Pair(listOf(song3, song1), song3)

            playerViewModel.shuffleRandomPlaylist(listOf("p"))
            advanceUntilIdle()

            assertEquals("Roulette", playerViewModel.queueOrigin.value.name)
            assertEquals(PlaybackQueueSource.Playlist("p"), playerViewModel.queueOrigin.value.source)
        }

        @Test
        fun `shuffling all songs names the queue in the app language`() = runTest {
            val randomSongs = listOf(song2, song3, song1)
            stubLibrary(randomSongs)
            stubShuffledPlayback(randomSongs, startSong = song2)
            every { mockContext.getString(R.string.queue_name_all_songs_shuffled) } returns "全部歌曲（随机）"
            advanceUntilIdle()

            playerViewModel.shuffleAllSongs()
            advanceUntilIdle()

            assertEquals("全部歌曲（随机）", playerViewModel.queueOrigin.value.name)
        }

        @Test
        fun `shuffle all tile names the queue in the app language`() = runTest {
            val songs = listOf(song1, song2, song3)
            stubLibrary(songs)
            stubShuffledPlayback(songs, startSong = song1)
            every { mockContext.getString(R.string.queue_name_all_songs_shuffled) } returns "全部歌曲（随机）"
            advanceUntilIdle()

            playerViewModel.triggerShuffleAllFromTile()
            advanceUntilIdle()

            assertEquals("全部歌曲（随机）", playerViewModel.queueOrigin.value.name)
        }

        @Test
        fun `shuffling liked songs names the queue in the app language`() = runTest {
            val favoriteSongs = listOf(song1, song3)
            stubLibrary(favoriteSongs)
            coEvery { mockMusicRepository.getFavoriteSongIdsSorted(any(), StorageFilter.ALL) } returns listOf(1L, 3L)
            stubShuffledPlayback(favoriteSongs, startSong = song1)
            every { mockContext.getString(R.string.queue_name_liked_songs_shuffled) } returns "我喜欢的歌曲（随机）"
            advanceUntilIdle()

            playerViewModel.shuffleFavoriteSongs()
            advanceUntilIdle()

            assertEquals("我喜欢的歌曲（随机）", playerViewModel.queueOrigin.value.name)
        }

        @Test
        fun `playing selected songs names the queue in the app language`() = runTest {
            val selectedSongs = listOf(song3, song1)
            stubShuffledPlayback(selectedSongs)
            every { mockContext.getString(R.string.queue_name_selected_songs) } returns "选中的歌曲"
            advanceUntilIdle()

            playerViewModel.playSelectedSongs(selectedSongs)
            advanceUntilIdle()

            assertEquals("选中的歌曲", playerViewModel.queueOrigin.value.name)
        }

        @Test
        fun `playing a song from the library tab names the queue in the app language`() = runTest {
            val librarySongs = listOf(song1, song2, song3)
            holdLibrarySongs(librarySongs)
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns listOf(1L, 2L, 3L)
            stubShuffledPlayback(librarySongs)
            every { mockContext.getString(R.string.tab_library) } returns "音乐库"
            advanceUntilIdle()

            playerViewModel.showAndPlaySongFromLibrary(song2)
            advanceUntilIdle()

            val state = playerViewModel.playerUiState.value

            assertEquals("音乐库", mockQueueStateHolder.queueOrigin.value.name)
            assertEquals(librarySongs.map { it.id }, state.currentPlaybackQueue.map { it.id })
        }

        @Test
        fun `continuous search playback queues the results then the rest of the library once`() = runTest {
            val song4 = song1.copy(id = "4", title = "Song 4")
            val librarySongs = listOf(song1, song2, song3, song4)
            holdLibrarySongs(librarySongs)
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns listOf(1L, 2L, 3L, 4L)
            every { mockUserPreferencesRepository.searchContinuousPlaybackFlow } returns flowOf(true)
            // Even with shuffle kept on, the results play first, in search order.
            every { mockUserPreferencesRepository.persistentShuffleEnabledFlow } returns flowOf(true)
            stablePlayerStateFlow.value = StablePlayerState(isShuffleEnabled = true)
            stubShuffledPlayback(librarySongs)
            advanceUntilIdle()

            playerViewModel.showAndPlaySearchSong(song2, listOf(song3, song2), "Search: song")
            advanceUntilIdle()

            val state = playerViewModel.playerUiState.value
            assertEquals(listOf("3", "2", "1", "4"), state.currentPlaybackQueue.map { it.id })
            assertEquals("Search: song", mockQueueStateHolder.queueOrigin.value.name)
            verify { mockQueueStateHolder.setOriginalQueueOrder(listOf(song3, song2, song1, song4), any()) }
        }

        @Test
        fun `search playback without continuation does not load the library`() = runTest {
            stubShuffledPlayback(listOf(song1, song2))
            advanceUntilIdle()

            playerViewModel.showAndPlaySearchSong(song2, listOf(song1, song2), "Search: song")
            advanceUntilIdle()

            assertEquals(listOf("1", "2"), playerViewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
            coVerify(exactly = 0) { mockMusicRepository.getSongIdsSorted(any(), any()) }
        }

        @Test
        fun `continuous search playback still plays the results when the library cannot load`() = runTest {
            every { mockUserPreferencesRepository.searchContinuousPlaybackFlow } returns flowOf(true)
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } throws IllegalStateException("Unavailable")
            stubShuffledPlayback(listOf(song1, song2))
            advanceUntilIdle()

            playerViewModel.showAndPlaySearchSong(song1, listOf(song1, song2), "Search: song")
            advanceUntilIdle()

            assertEquals(listOf("1", "2"), playerViewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
        }

        @Test
        fun `other playback does not continue into the library`() = runTest {
            every { mockUserPreferencesRepository.searchContinuousPlaybackFlow } returns flowOf(true)
            stubShuffledPlayback(listOf(song1, song2))
            advanceUntilIdle()

            playerViewModel.playSongs(listOf(song1, song2), song1, "Album")
            advanceUntilIdle()

            assertEquals(listOf("1", "2"), playerViewModel.playerUiState.value.currentPlaybackQueue.map { it.id })
            coVerify(exactly = 0) { mockMusicRepository.getSongIdsSorted(any(), any()) }
        }

        @Test
        fun `whole library mode shuffles the library starting with a song of the list`() = runTest {
            val library = listOf(song1, song2, song3)
            every { mockUserPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.WHOLE_LIBRARY)
            coEvery { mockQueueStateHolder.libraryShuffleSource(song2) } returns library
            coEvery {
                mockQueueStateHolder.prepareShuffledQueueSuspending(library, true, null, song2)
            } returns Pair(listOf(song2, song3, song1), song2)
            every { mockContext.getString(R.string.shuffle_mode_library_queue_name) } returns "All songs"
            stubShuffledPlayback(library)
            advanceUntilIdle()

            playerViewModel.playSongsShuffled(listOf(song2), "Album", playlistId = "album-playlist")
            advanceUntilIdle()

            val state = playerViewModel.playerUiState.value
            assertEquals("All songs", mockQueueStateHolder.queueOrigin.value.name)
            assertEquals(listOf("2", "3", "1"), state.currentPlaybackQueue.map { it.id })
        }
    }

    @Nested
    @DisplayName("Liked select all")
    inner class FavoriteSelectionTests {

        // More favorites than one page of the Liked list (paging maxSize is 250).
        private val favoriteSongs = (1..300).map { id ->
            Song(id = "$id", title = "Song $id", artist = "Artist", genre = "Rock", albumArtUriString = null, artistId = 1L, albumId = 1L, contentUriString = "content://dummy/$id", duration = 180000L, bitrate = null, sampleRate = null, album = "Album", path = "/music/$id.mp3", mimeType = "audio/mpeg")
        }

        private val hideLocalMedia = MutableStateFlow(false)

        // Runs before the view model's init collectors are first dispatched.
        @BeforeEach
        fun stubLibrarySongs() {
            holdLibrarySongs(favoriteSongs)
            every { mockUserPreferencesRepository.hideLocalMediaFlow } returns hideLocalMedia
        }

        @Test
        fun `select all returns every favorite in the order of the Liked list`() = runTest {
            advanceUntilIdle()
            val favoriteSort = playerViewModel.playerUiState.value.currentFavoriteSortOption
            val sortedIds = favoriteSongs.map { it.id.toLong() }.shuffled(kotlin.random.Random(7))
            coEvery { mockMusicRepository.getFavoriteSongIdsSorted(favoriteSort, StorageFilter.ALL) } returns sortedIds

            val selection = playerViewModel.getSongsForCurrentFavoriteSelection()

            assertEquals(sortedIds.map(Long::toString), selection.map { it.id })
        }

        @Test
        fun `select all reads the favorites from the library in their own order`() = runTest {
            advanceUntilIdle()
            val uncachedSong = favoriteSongs.first().copy(id = "301", title = "Song 301")
            coEvery { mockMusicRepository.getFavoriteSongIdsSorted(any(), any()) } returns listOf(301L, 1L)
            every { mockMusicRepository.getSongsByIds(listOf("301", "1")) } returns
                flowOf(listOf(favoriteSongs.first(), uncachedSong))

            val selection = playerViewModel.getSongsForCurrentFavoriteSelection()

            assertEquals(listOf("301", "1"), selection.map { it.id })
        }

        @Test
        fun `select all only asks for cloud favorites while local media is hidden`() = runTest {
            hideLocalMedia.value = true
            advanceUntilIdle()

            playerViewModel.getSongsForCurrentFavoriteSelection()

            coVerify { mockMusicRepository.getFavoriteSongIdsSorted(any(), StorageFilter.ONLINE) }
            coVerify(exactly = 0) { mockMusicRepository.getFavoriteSongIdsSorted(any(), StorageFilter.ALL) }
        }
    }

    @Nested
    @DisplayName("Locate current song")
    inner class LocateCurrentSongTests {

        private val currentSong = Song(id = "42", title = "Song 42", artist = "Artist", genre = "Rock", albumArtUriString = null, artistId = 1L, albumId = 1L, contentUriString = "content://dummy/42", duration = 180000L, bitrate = null, sampleRate = null, album = "Album", path = "/music/42.mp3", mimeType = "audio/mpeg")

        // The song sits at a different position in each list: 3 among all songs, 1 among favorites.
        private fun stubListOrders() {
            coEvery { mockMusicRepository.getSongIdsSorted(any(), any()) } returns listOf(1L, 2L, 3L, 42L)
            coEvery { mockMusicRepository.getFavoriteSongIdsSorted(any(), any()) } returns listOf(7L, 42L)
            stablePlayerStateFlow.value = StablePlayerState(currentSong = currentSong)
        }

        @Test
        fun `a Liked locate emits the favorites-order index tagged for Liked`() = runTest {
            advanceUntilIdle()
            stubListOrders()
            val favoriteSort = playerViewModel.playerUiState.value.currentFavoriteSortOption

            playerViewModel.scrollToIndexEvent.test {
                playerViewModel.requestLocateCurrentSong(LibraryTabId.LIKED)
                advanceUntilIdle()

                assertEquals(LocateScrollRequest(tab = LibraryTabId.LIKED, index = 1), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            coVerify { mockMusicRepository.getFavoriteSongIdsSorted(favoriteSort, any()) }
            coVerify(exactly = 0) { mockMusicRepository.getSongIdsSorted(any(), any()) }
        }

        @Test
        fun `a Songs locate emits the full library index tagged for Songs`() = runTest {
            advanceUntilIdle()
            stubListOrders()
            val songSort = playerViewModel.playerUiState.value.currentSongSortOption

            playerViewModel.scrollToIndexEvent.test {
                playerViewModel.requestLocateCurrentSong(LibraryTabId.SONGS)
                advanceUntilIdle()

                assertEquals(LocateScrollRequest(tab = LibraryTabId.SONGS, index = 3), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            coVerify { mockMusicRepository.getSongIdsSorted(songSort, any()) }
            coVerify(exactly = 0) { mockMusicRepository.getFavoriteSongIdsSorted(any(), any()) }
        }
    }

    @Nested
    @DisplayName("Daily Mix refresh")
    inner class DailyMixRefreshTests {

        @Test
        fun `a finished sync only regenerates the Daily Mix when it is due`() = runTest {
            advanceUntilIdle()

            isSyncingFlow.value = false
            advanceUntilIdle()

            // Generating reads the whole library; the holder decides whether today's mix is stale.
            verify { mockDailyMixStateHolder.checkAndUpdateIfNeeded() }
            verify(exactly = 0) { mockDailyMixStateHolder.forceUpdate() }
        }

        @Test
        fun `changing the excluded folders checks the mixes without waiting for a sync`() = runTest {
            val hiddenFolders = MutableStateFlow(emptyList<String>())
            every { mockMusicRepository.hiddenFolders } returns hiddenFolders
            createViewModel(testDispatchers)
            advanceUntilIdle()
            clearMocks(mockDailyMixStateHolder, answers = false)

            hiddenFolders.value = listOf("/music/calls")
            advanceUntilIdle()

            verify(exactly = 1) { mockDailyMixStateHolder.checkAndUpdateIfNeeded() }
        }

        @Test
        fun `hiding a song checks the mixes without waiting for a sync`() = runTest {
            val hiddenSongs = MutableStateFlow(emptyList<Song>())
            every { mockMusicRepository.hiddenSongs } returns hiddenSongs
            createViewModel(testDispatchers)
            advanceUntilIdle()
            clearMocks(mockDailyMixStateHolder, answers = false)

            hiddenSongs.value = listOf(Song.emptySong().copy(id = "7"))
            advanceUntilIdle()

            verify(exactly = 1) { mockDailyMixStateHolder.checkAndUpdateIfNeeded() }
        }
    }

    @Nested
    @DisplayName("Clearing the view model")
    inner class ClearingTests {

        @Test
        fun `clearing does not stop progress updates outside the playback holder's owner check`() = runTest {
            advanceUntilIdle()
            val boundScope = slot<CoroutineScope>()
            verify { mockPlaybackStateHolder.initialize(capture(boundScope)) }
            // Only the calls made while clearing matter; keep the stubs.
            clearMocks(mockPlaybackStateHolder, answers = false)

            PlayerViewModel::class.java.getDeclaredMethod("onCleared")
                .apply { isAccessible = true }
                .invoke(playerViewModel)

            // A stale view model stopping progress here would freeze a newer owner's seek bar.
            verify(exactly = 0) { mockPlaybackStateHolder.stopProgressUpdates() }
            val clearedScope = slot<CoroutineScope>()
            verify(exactly = 1) { mockPlaybackStateHolder.onCleared(capture(clearedScope)) }
            assertSame(boundScope.captured, clearedScope.captured)
        }

        @Test
        fun `clearing releases every shared holder for the scope that bound it`() = runTest {
            advanceUntilIdle()
            val boundScope = slot<CoroutineScope>()
            verify { mockThemeStateHolder.initialize(capture(boundScope)) }
            val owner = boundScope.captured
            verify { mockDailyMixStateHolder.initialize(owner) }
            verify { mockLyricsStateHolder.initialize(owner, any(), any()) }
            verify { mockSearchStateHolder.initialize(owner) }
            verify { mockLibraryStateHolder.initialize(owner) }
            verify { mockSleepTimerStateHolder.initialize(owner, any(), any(), any()) }

            PlayerViewModel::class.java.getDeclaredMethod("onCleared")
                .apply { isAccessible = true }
                .invoke(playerViewModel)

            // Each holder falls back to whichever PlayerViewModel is still bound, so a cleared
            // view model has to say which binding it is giving up.
            verify(exactly = 1) { mockPlaybackStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockDailyMixStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockLyricsStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockThemeStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockSearchStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockLibraryStateHolder.onCleared(owner) }
            verify(exactly = 1) { mockSleepTimerStateHolder.onCleared(owner) }
        }
    }

    @Nested
    @DisplayName("Restoring interrupted saves")
    inner class InterruptedSaveRestoreTests {

        private val songsAwaitingWriteAccess = MutableStateFlow<List<Uri>>(emptyList())
        private val restoreIntentSender: IntentSender = mockk()
        private val awaitingUris = listOf<Uri>(mockk(relaxed = true), mockk(relaxed = true))

        @BeforeEach
        fun stubRestoreSources() {
            // The view model's init coroutine has not run yet, so it collects this flow.
            every { mockMetadataEditStateHolder.songsAwaitingWriteAccess } returns songsAwaitingWriteAccess
            mockkObject(MediaStorePermissionHelper)
            every {
                MediaStorePermissionHelper.createWriteRequestIntentSender(any(), any())
            } returns restoreIntentSender
        }

        /** The dialog waits until a message about it can be shown. */
        private fun TestScope.showMessages() = backgroundScope.launch { playerViewModel.toastEvents.collect {} }

        @Test
        fun `the restore dialog waits for the one of an edit and comes once that is answered`() = runTest {
            showMessages()
            val song = Song.emptySong().copy(id = "1", title = "Edited")
            val songUri = mockk<Uri>(relaxed = true)
            val editIntentSender = mockk<IntentSender>()
            every { MediaStorePermissionHelper.findAudioUris(any(), any(), any()) } returns mapOf("1" to songUri)
            every {
                MediaStorePermissionHelper.createWriteRequestIntentSender(any(), listOf(songUri))
            } returns editIntentSender

            playerViewModel.editSongMetadata(song, SongTagChanges(title = "New"))
            advanceUntilIdle()
            songsAwaitingWriteAccess.value = awaitingUris
            advanceUntilIdle()
            assertSame(editIntentSender, playerViewModel.consentRequest.value)

            playerViewModel.onConsentRequestShown()
            playerViewModel.onConsentResult(granted = false)
            advanceUntilIdle()

            assertSame(restoreIntentSender, playerViewModel.consentRequest.value)
            verify(exactly = 1) {
                MediaStorePermissionHelper.createWriteRequestIntentSender(any(), awaitingUris)
            }
            coVerify(exactly = 0) { mockMetadataEditStateHolder.saveMetadata(any(), any()) }
        }

        @Test
        fun `a restore the user refused is not asked about again`() = runTest {
            showMessages()
            songsAwaitingWriteAccess.value = awaitingUris
            advanceUntilIdle()
            assertSame(restoreIntentSender, playerViewModel.consentRequest.value)
            playerViewModel.onConsentRequestShown()
            playerViewModel.onConsentResult(granted = false)
            advanceUntilIdle()

            songsAwaitingWriteAccess.value = awaitingUris.take(1)
            advanceUntilIdle()

            assertEquals(null, playerViewModel.consentRequest.value)
            coVerify(exactly = 0) { mockMetadataEditStateHolder.resumeInterruptedWriteBacks() }
        }
    }

    @Nested
    @DisplayName("Many files at once")
    inner class ManyFilesTests {

        private val songs = List(1_500) { Song.emptySong().copy(id = "${it + 1}", title = "Song ${it + 1}") }
        private val server =
            Song.emptySong().copy(id = "-7", title = "Server", contentUriString = "navidrome://7")
        private val messages = mutableListOf<String>()
        private val requestSizes = mutableListOf<Int>()

        @BeforeEach
        fun stubSystem() {
            mockkObject(MediaStorePermissionHelper)
            every { MediaStorePermissionHelper.findAudioUris(any(), any(), any()) } answers {
                secondArg<Collection<Song>>().associate { it.id to mockk<Uri>() }
            }
            every { MediaStorePermissionHelper.createWriteRequestIntentSender(any(), any()) } answers {
                requestSizes += secondArg<Collection<Uri>>().size
                mockk()
            }
            every { MediaStorePermissionHelper.createDeleteRequestIntentSender(any(), any()) } answers {
                requestSizes += secondArg<Collection<Uri>>().size
                mockk()
            }
            every { MediaStorePermissionHelper.holdWriteAccess(any(), any()) } just runs
            every { MediaStorePermissionHelper.releaseWriteAccess(any(), any()) } just runs
            every { mockContext.getString(any()) } answers { "${firstArg<Int>()}" }
            every { mockContext.getString(any(), *anyVararg()) } answers {
                "${firstArg<Int>()} ${secondArg<Array<*>>().joinToString(" ")}"
            }
            coEvery { mockMetadataEditStateHolder.saveMetadata(any(), any()) } answers {
                MetadataEditStateHolder.MetadataEditResult(success = true, updatedSong = firstArg())
            }
        }

        private fun TestScope.collectMessages() {
            // advanceUntilIdle leaves work queued in the background scope, so this one never queues.
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                playerViewModel.toastEvents.collect { messages += it }
            }
            advanceUntilIdle()
        }

        private fun TestScope.answer(granted: Boolean) {
            playerViewModel.onConsentRequestShown()
            playerViewModel.onConsentResult(granted)
            advanceUntilIdle()
        }

        @Test
        fun `songs left out of a shared archive are counted`() = runTest {
            every { mockContext.resources.getQuantityString(any(), any(), *anyVararg()) } answers {
                "${firstArg<Int>()} ${secondArg<Int>()}"
            }
            coEvery { mockSongSharer.archive(any()) } returns null
            collectMessages()
            val songs = listOf(
                Song.emptySong().copy(id = "-7", contentUriString = "navidrome://account/7"),
                Song.emptySong().copy(id = "41", cueStartMs = 0L, cueEndMs = 1_000L)
            )

            playerViewModel.shareSelectedAsZip(songs)
            advanceUntilIdle()

            assertEquals(
                listOf("${R.plurals.songs_left_out_of_zip} 2"),
                messages.filter { it != "${R.string.player_creating_zip}" }
            )
        }

        @Test
        fun `a refusal in the middle of a bulk edit edits the songs granted before and says how many`() = runTest {
            collectMessages()
            val started = mutableListOf<Unit>()
            playerViewModel.saveBatchMetadata(songs, SongTagChanges(genre = "Rock"), onStarted = { started += Unit })
            advanceUntilIdle()

            answer(granted = true)
            coVerify(exactly = 0) { mockMetadataEditStateHolder.saveMetadata(any(), any()) }
            answer(granted = false)

            assertEquals(listOf(1_000, 500), requestSizes)
            assertEquals(1, started.size)
            coVerify(exactly = 1_000) { mockMetadataEditStateHolder.saveMetadata(any(), any()) }
            assertEquals(listOf("${R.string.batch_edit_partial_success} 1000 1500"), messages)
        }

        @Test
        fun `refusing the first dialog of a bulk edit leaves the form open and every file alone`() = runTest {
            collectMessages()
            playerViewModel.saveBatchMetadata(
                songs, SongTagChanges(genre = "Rock"), onStarted = { error("The form was closed") }
            )
            advanceUntilIdle()

            answer(granted = false)

            assertEquals(listOf(1_000), requestSizes)
            coVerify(exactly = 0) { mockMetadataEditStateHolder.saveMetadata(any(), any()) }
            assertEquals(listOf("${R.string.player_permission_denied_edit_files}"), messages)
        }

        @Test
        fun `a song edited on its own during a bulk edit keeps those tags when it ends`() = runTest {
            collectMessages()
            val playing = songs[0].copy(lyrics = "Words")
            stablePlayerStateFlow.value = StablePlayerState(currentSong = playing)
            every { mockPlaybackStateHolder.updateStablePlayerState(any()) } answers {
                stablePlayerStateFlow.update(firstArg<(StablePlayerState) -> StablePlayerState>())
            }
            // The library has the later title by the end. Its lists come without lyrics.
            coEvery { mockMusicRepository.getSongsByIdsOnce(listOf("1", "2")) } returns
                listOf(songs[0].copy(title = "Corrected", genre = "Rock"), songs[1].copy(genre = "Rock"))

            playerViewModel.saveBatchMetadata(songs.take(2), SongTagChanges(genre = "Rock"))
            advanceUntilIdle()
            answer(granted = true)

            assertEquals(
                playing.copy(title = "Corrected", genre = "Rock"), stablePlayerStateFlow.value.currentSong
            )
        }

        @Test
        fun `a refusal in the middle of a deletion removes only the songs that are gone`() = runTest {
            collectMessages()
            var isDeleted: Boolean? = null
            playerViewModel.deleteSelectedFromDevice(mockk(relaxed = true), songs) { isDeleted = it }
            advanceUntilIdle()

            answer(granted = true)
            answer(granted = false)

            assertEquals(listOf(1_000, 500), requestSizes)
            coVerify(exactly = 1) { mockSongRemovalStateHolder.removeSongsFromLibrary(any()) }
            coVerify { mockSongRemovalStateHolder.removeSongsFromLibrary(songs.take(1_000)) }
            assertEquals(true, isDeleted)
            assertEquals(listOf("${R.string.player_batch_delete_partial_format} 1000 1500"), messages)
        }

        @Test
        fun `deleting a selection leaves its server songs in the library`() = runTest {
            collectMessages()
            playerViewModel.deleteSelectedFromDevice(mockk(relaxed = true), listOf(server, songs[0])) {}
            advanceUntilIdle()
            answer(granted = true)

            coVerify(exactly = 1) { mockSongRemovalStateHolder.removeSongsFromLibrary(any()) }
            coVerify { mockSongRemovalStateHolder.removeSongsFromLibrary(listOf(songs[0])) }
            assertEquals(listOf("${R.string.player_batch_delete_files_deleted_skipped_format} 1 1"), messages)
        }
    }

    @Nested
    @DisplayName("Palette during skip bursts")
    inner class PaletteSkipBurstTests {

        private val queue = List(5) { index ->
            Song(
                id = "palette-$index",
                title = "Palette Song $index",
                artist = "Artist",
                artistId = 1L,
                album = "Album $index",
                albumId = index + 1L,
                path = "/storage/emulated/0/Music/palette-$index.mp3",
                contentUriString = "content://media/external/audio/media/$index",
                albumArtUriString = "content://media/external/audio/albumart/$index",
                duration = 180_000L,
                mimeType = "audio/mpeg",
                bitrate = null,
                sampleRate = null
            )
        }

        private fun artworkOf(index: Int): String = queue[index].albumArtUriString!!

        @BeforeEach
        fun mockUriParsing() {
            mockkStatic(Uri::class)
            every { Uri.parse(any()) } returns mockk(relaxed = true)
        }

        /** Starts playback of [songs] so the view model's playback queue holds them. */
        private fun TestScope.startPlaybackOf(songs: List<Song>) {
            mockkObject(MediaItemBuilder)
            every { MediaItemBuilder.build(any()) } returns MediaItem.Builder()
                .setMediaId("test")
                .setUri("file:///tmp/test.mp3")
                .build()
            val playbackUri = mockk<Uri>(relaxed = true)
            every { playbackUri.scheme } returns "file"
            every { MediaItemBuilder.playbackUri(any<Song>()) } returns playbackUri
            // Let the controller connection read its (empty) timeline first, or that read lands
            // after playSongs and clears the queue again.
            advanceUntilIdle()

            playerViewModel.playSongs(songsToPlay = songs, startSong = songs.first())
            advanceUntilIdle()
        }

        private fun moveToQueueIndex(index: Int) {
            stablePlayerStateFlow.value = StablePlayerState(currentMediaItemIndex = index)
        }

        @Test
        fun `skipping past a song cancels its unfinished palette extraction`() = runTest {
            var skippedExtractionCancelled = false
            coEvery {
                mockThemeStateHolder.showColorsOf(artworkOf(0))
            } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    skippedExtractionCancelled = true
                }
            }
            advanceUntilIdle()

            stablePlayerStateFlow.value = StablePlayerState(currentSong = queue[0])
            runCurrent()
            stablePlayerStateFlow.value = StablePlayerState(currentSong = queue[1])
            runCurrent()

            assertTrue(skippedExtractionCancelled)
            coVerify(exactly = 1) {
                mockThemeStateHolder.showColorsOf(artworkOf(1))
            }
        }

        @Test
        fun `neighbour palettes are preloaded only once the queue index holds still`() = runTest {
            startPlaybackOf(queue)

            moveToQueueIndex(2)
            runCurrent()
            advanceTimeBy(PALETTE_NEIGHBOR_PRELOAD_DEBOUNCE_MS - 1)
            runCurrent()

            verify(exactly = 0) { mockThemeStateHolder.ensureAlbumColorScheme(any()) }

            advanceTimeBy(1)
            runCurrent()

            verify(exactly = 1) { mockThemeStateHolder.ensureAlbumColorScheme(artworkOf(1)) }
            verify(exactly = 1) { mockThemeStateHolder.ensureAlbumColorScheme(artworkOf(3)) }
            verify(exactly = 2) { mockThemeStateHolder.ensureAlbumColorScheme(any()) }
        }

        @Test
        fun `a burst of skips only preloads the neighbours of the song it lands on`() = runTest {
            startPlaybackOf(queue)

            listOf(1, 2, 3).forEach { index ->
                moveToQueueIndex(index)
                runCurrent()
                advanceTimeBy(PALETTE_NEIGHBOR_PRELOAD_DEBOUNCE_MS / 2)
            }
            advanceTimeBy(PALETTE_NEIGHBOR_PRELOAD_DEBOUNCE_MS)
            runCurrent()

            verify(exactly = 1) { mockThemeStateHolder.ensureAlbumColorScheme(artworkOf(2)) }
            verify(exactly = 1) { mockThemeStateHolder.ensureAlbumColorScheme(artworkOf(4)) }
            verify(exactly = 2) { mockThemeStateHolder.ensureAlbumColorScheme(any()) }
        }
    }

    @Nested
    @DisplayName("Search History")
    inner class SearchHistoryTests {

        @Test
        fun `test_loadSearchHistory_updatesUiState`() = runTest {
            val historyItems = listOf(SearchHistoryItem(query = "q1", timestamp = 1L))
            every { mockSearchStateHolder.loadSearchHistory(any()) } answers {
                _searchHistoryFlow.value = historyItems.toImmutableList()
            }

            playerViewModel.playerUiState.test {
                val initialState = awaitItem()
                if (initialState.searchHistory == historyItems) {
                    cancelAndConsumeRemainingEvents()
                    return@test
                }

                playerViewModel.loadSearchHistory()
                
                val currentItem = awaitItem()
                assertEquals(historyItems, currentItem.searchHistory)
                cancelAndConsumeRemainingEvents()
            }
        }


        @Test
        fun `test_clearSearchHistory_callsRepository_andUpdatesUiState`() = runTest {
            val initialHistory = listOf(SearchHistoryItem(query = "q1", timestamp = 1L))
            _searchHistoryFlow.value = initialHistory.toImmutableList()
            
            every { mockSearchStateHolder.clearSearchHistory() } answers {
                _searchHistoryFlow.value = persistentListOf()
            }

            playerViewModel.playerUiState.test {
               var state = awaitItem()
               while (state.searchHistory != initialHistory) {
                   state = awaitItem()
               }

                playerViewModel.clearSearchHistory()

                var emitted = awaitItem()
                while (emitted.searchHistory.isNotEmpty()) {
                    emitted = awaitItem()
                }
                assertTrue(emitted.searchHistory.isEmpty())
                verify { mockSearchStateHolder.clearSearchHistory() }
                cancelAndConsumeRemainingEvents()
            }
        }

        @Test
        fun `test_deleteSearchHistoryItem_callsRepository_andRefreshesHistory`() = runTest {
            val queryToDelete = "delete me"
            val keepQuery = "keep me"
            val initialHistory = listOf(SearchHistoryItem(query = queryToDelete, timestamp = 1L), SearchHistoryItem(query = keepQuery, timestamp = 2L))
            val finalHistory = listOf(SearchHistoryItem(query = keepQuery, timestamp = 2L))

            _searchHistoryFlow.value = initialHistory.toImmutableList()
            
            every { mockSearchStateHolder.deleteSearchHistoryItem(queryToDelete) } answers {
                _searchHistoryFlow.value = finalHistory.toImmutableList()
            }

            playerViewModel.playerUiState.test {
               var state = awaitItem()
               while (state.searchHistory != initialHistory) {
                   state = awaitItem()
               }

                playerViewModel.deleteSearchHistoryItem(queryToDelete)

                var emitted = awaitItem()
                while (emitted.searchHistory != finalHistory) {
                    emitted = awaitItem()
                }
                assertEquals(finalHistory, emitted.searchHistory)
                
                cancelAndConsumeRemainingEvents()
            }
        }
        
        @Test
        fun `test_updateSearchFilter_updatesUiState`() = runTest {
             val newFilter = SearchFilterType.ARTISTS
             
             coEvery { mockSearchStateHolder.updateSearchFilter(newFilter) } answers {
                 _selectedSearchFilterFlow.value = newFilter
             }

            playerViewModel.playerUiState.test {
                skipItems(1)

                playerViewModel.updateSearchFilter(newFilter)
                
                val emittedItem = awaitItem()
                assertEquals(newFilter, emittedItem.selectedSearchFilter)
                cancelAndConsumeRemainingEvents()
            }
        }
    }

    @Test
    fun `a bulk genre edit goes on to the last song after the activity is finished`() = runTest {
        val songs = List(3) { Song.emptySong().copy(id = "${it + 1}", title = "Song $it") }
        val firstSaveRuns = CompletableDeferred<Unit>()
        val edited = mutableListOf<String>()
        coEvery { mockMetadataEditStateHolder.saveMetadata(any(), any()) } coAnswers {
            firstSaveRuns.await()
            val song = firstArg<Song>()
            edited += song.id
            MetadataEditStateHolder.MetadataEditResult(success = true, updatedSong = song)
        }

        playerViewModel.saveBatchMetadata(songs, SongTagChanges(genre = "Rock"))
        runCurrent()
        playerViewModel.viewModelScope.cancel()
        firstSaveRuns.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("1", "2", "3"), edited)
    }

    @Nested
    inner class OpeningTheFullPlayerFromOutside {
        private val song = Song.emptySong().copy(id = "7")

        @Test
        fun `after a cold start it opens as soon as the song is known`() = runTest {
            playerViewModel.requestFullPlayer()
            runCurrent()
            assertEquals(PlayerSheetState.COLLAPSED, playerViewModel.sheetState.value)

            stablePlayerStateFlow.value = StablePlayerState(currentSong = song)
            runCurrent()

            assertEquals(PlayerSheetState.EXPANDED, playerViewModel.sheetState.value)
        }

        @Test
        fun `a song started after the user moved on leaves the player closed`() = runTest {
            playerViewModel.requestFullPlayer()
            runCurrent()

            playerViewModel.cancelFullPlayerRequest()
            stablePlayerStateFlow.value = StablePlayerState(currentSong = song)
            runCurrent()

            assertEquals(PlayerSheetState.COLLAPSED, playerViewModel.sheetState.value)
        }

        @Test
        fun `a player that was open when the process ended opens once its song is back`() = runTest {
            val viewModel = createViewModel(
                testDispatchers,
                savedStateHandle = SavedStateHandle(mapOf("player_expanded" to true))
            )
            runCurrent()

            stablePlayerStateFlow.value = StablePlayerState(currentSong = song)
            runCurrent()

            assertEquals(PlayerSheetState.EXPANDED, viewModel.sheetState.value)
        }

        @Test
        fun `a restored player does not open over a page that was asked for meanwhile`() = runTest {
            val savedState = SavedStateHandle(mapOf("player_expanded" to true))
            val viewModel = createViewModel(testDispatchers, savedStateHandle = savedState)
            runCurrent()

            viewModel.collapsePlayerSheet()
            stablePlayerStateFlow.value = StablePlayerState(currentSong = song)
            runCurrent()

            assertEquals(PlayerSheetState.COLLAPSED, viewModel.sheetState.value)
            // Nor the next time the process ends.
            assertEquals(false, savedState.get<Boolean>("player_expanded"))
        }
    }

    @Test
    fun `dismissing playback closes an open player, so that the next song does not open it`() = runTest {
        playerViewModel.expandPlayerSheet()

        playerViewModel.dismissPlaylistAndShowUndo()

        assertEquals(PlayerSheetState.COLLAPSED, playerViewModel.sheetState.value)
    }

    @Test
    fun `bulk edits leave out songs whose files the app can't write`() = runTest {
        val local = Song.emptySong().copy(id = "1", title = "Local")
        val server = Song.emptySong().copy(id = "-7", title = "Server", contentUriString = "navidrome://7")
        coEvery { mockMetadataEditStateHolder.saveMetadata(any(), any()) } answers {
            MetadataEditStateHolder.MetadataEditResult(success = true, updatedSong = firstArg())
        }

        playerViewModel.saveBatchMetadata(listOf(server, local), SongTagChanges(genre = "Rock"))
        advanceUntilIdle()
        playerViewModel.saveBatchMetadata(listOf(server, local), SongTagChanges(album = "New"))
        advanceUntilIdle()

        coVerify(exactly = 2) { mockMetadataEditStateHolder.saveMetadata(local, any()) }
        coVerify(exactly = 0) { mockMetadataEditStateHolder.saveMetadata(server, any()) }
    }

    @Test
    fun `lyrics of a server song and of the app's own copy ask where to go`() = runTest {
        val lyrics = com.pixel.player.data.model.Lyrics(plain = listOf("Words"))
        val server = Song.emptySong().copy(
            id = "-7", title = "Server: song", path = "/srv/music/a.mp3", contentUriString = "navidrome://7"
        )
        val opened = Song.emptySong().copy(
            id = "external:content://chat/1",
            title = "Opened",
            path = "/data/user/0/com.pixel.player/cache/external_audio/audio_1.mp3"
        )

        playerViewModel.lyricsFileRequest.test {
            listOf(server, opened).forEach {
                playerViewModel.saveLyricsToFile(it, lyrics, com.pixel.player.utils.LyricsFileFormat.PLAIN)
            }
            advanceUntilIdle()

            assertEquals("Server_ song.lrc", awaitItem())
            assertEquals("Opened.lrc", awaitItem())
        }
    }

    /** Makes [songs] the library, all of them played recently enough to be at hand. */
    private fun holdLibrarySongs(songs: List<Song>) {
        val songsById = songs.associateBy { it.id }
        every { mockLibraryStateHolder.snapshotCachedSongsById() } returns songsById
        every { mockLibraryStateHolder.lookupCachedSong(any()) } answers { songsById[firstArg<String>()] }
        every { mockMusicRepository.getSongsByIds(any()) } answers {
            flowOf(firstArg<List<String>>().mapNotNull(songsById::get))
        }
    }
}
