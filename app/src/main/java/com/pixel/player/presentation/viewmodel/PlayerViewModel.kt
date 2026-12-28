package com.pixel.player.presentation.viewmodel

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.os.Trace
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.Animatable
import androidx.core.content.ContextCompat
import com.pixel.player.data.model.LibraryTabId
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.Timeline
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.pixel.player.R
import com.pixel.player.data.database.AlbumArtThemeDao
import com.pixel.player.data.media.InvalidTagsException
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.SongArchive
import com.pixel.player.data.media.SongSharer
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.media.shareFileName
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.FolderSource
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongAction
import com.pixel.player.data.model.SongMenu
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.model.actionsIn
import com.pixel.player.data.model.mediaStoreAudioId
import com.pixel.player.data.model.toLibraryTabIdOrNull
import com.pixel.player.data.model.withEditableTags
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.preferences.AlbumCardStyle
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.data.preferences.CollagePattern
import com.pixel.player.data.preferences.BlurPreferences
import com.pixel.player.data.preferences.DEFAULT_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.data.preferences.FullPlayerLoadingTweaks
import com.pixel.player.data.preferences.NowPlayingControlsPreferences
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.preferences.AlbumArtQuality
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.data.preferences.restartsAtPosition
import com.pixel.player.data.preferences.SongTapAction
import com.pixel.player.data.preferences.SwipeToQueueAction
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.ui.glancewidget.LyricsWidgetUpdater
import com.pixel.player.utils.PlaybackSpeedUtils
import com.pixel.player.utils.SearchPlaybackQueue
import com.pixel.player.data.repository.LyricsSearchResult
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.service.MusicNotificationProvider
import com.pixel.player.data.service.MusicService
import com.pixel.player.data.service.SleepTimerSession
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.data.stream.CloudAccountCleanup
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.AppShortcutManager
import com.pixel.player.utils.ValidatedLyricsImport
import com.pixel.player.utils.QueueUtils
import com.pixel.player.utils.QueuePlacement
import com.pixel.player.utils.addMediaItemsInBatches
import com.pixel.player.utils.insertionIndexFor
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.LyricsFile
import com.pixel.player.utils.LyricsFileFormat
import com.pixel.player.utils.LyricsUtils
import com.pixel.player.utils.MediaStorePermissionHelper
import com.pixel.player.utils.ShuffleQueuePlayerOps
import com.pixel.player.utils.StorageType
import com.pixel.player.utils.StorageUtils
import com.pixel.player.utils.traceSection
import com.pixel.player.utils.updateQueuedSongs
import com.pixel.player.utils.withUpdatedSongs
import com.pixel.player.presentation.model.heldWhileCollected
import com.pixel.player.presentation.selection.flattenDistinctGroups
import com.pixel.player.presentation.navigation.PlayerSheetBackCoordinator
import com.pixel.player.presentation.library.allSongs
import com.pixel.player.presentation.library.folderPlaybackQueue
import com.pixel.player.presentation.selection.effectiveLibraryStorageFilter
import com.pixel.player.presentation.utils.GenreIconProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import androidx.paging.PagingData
import androidx.paging.cachedIn
import coil.memory.MemoryCache
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnostics

private const val ENABLE_FOLDERS_SOURCE_SWITCHING = true
private const val SAVED_FOLDER_PATH = "open_folder_path"
private const val SAVED_PLAYER_EXPANDED = "player_expanded"
private const val PLAYER_RESTORE_TIMEOUT_MS = 5_000L
private const val MAX_ALBUM_BATCH_SELECTION = 6
private const val SONG_ID_QUERY_CHUNK_SIZE = 900
private const val HOME_MIX_PREVIEW_LIMIT = 48
/** How long an edit of a queue that was just attached waits for the controller to see it. */
private const val QUEUE_ATTACH_SYNC_TIMEOUT_MS = 1_000L
private const val TRANSITION_END_POLL_MS = 100L
private val LOCAL_PLAYBACK_SCHEMES = setOf("content", "file", "android.resource")
// How long the current queue index has to hold still before the neighbours' palettes are preloaded.
internal const val PALETTE_NEIGHBOR_PRELOAD_DEBOUNCE_MS = 220L

private fun List<Song>.toPlaybackQueue(): ImmutableList<Song> = when (this) {
    is PersistentList<Song> -> this
    is ImmutableList<Song> -> this
    else -> this.toPersistentList()
}

private fun ImmutableList<Song>.asPersistentPlaybackQueue(): PersistentList<Song> =
    this as? PersistentList<Song> ?: this.toPersistentList()

/** This queue with every copy of [songs], by their id, brought up to date. */
private fun ImmutableList<Song>.replaceSongs(songs: Map<String, Song>): ImmutableList<Song> =
    if (all { song -> songs[song.id].let { it == null || it == song } }) {
        this
    } else {
        map { songs[it.id] ?: it }.toPersistentList()
    }

private fun ImmutableList<Song>.withoutSongs(songIds: Set<String>): ImmutableList<Song> =
    if (none { it.id in songIds }) this else filterNot { it.id in songIds }.toPersistentList()

private fun ImmutableList<Song>.moveSong(fromIndex: Int, toIndex: Int): ImmutableList<Song> {
    if (fromIndex == toIndex || fromIndex !in indices || toIndex !in indices) return this
    val movedSong = this[fromIndex]
    return asPersistentPlaybackQueue()
        .removingAt(fromIndex)
        .addingAt(toIndex, movedSong)
}

private data class QueueTimelineSignature(
    val count: Int,
    val orderHash: Long,
    val firstMediaId: String?,
    val lastMediaId: String?
)

@androidx.compose.runtime.Immutable
data class PlaybackHighlightState(
    val currentSongId: String? = null,
    val isPlaying: Boolean = false,
    /** For play/pause buttons; see [StablePlayerState.showPauseButton]. */
    val showPauseButton: Boolean = false
)

data class PlaybackAudioMetadata(
    val mediaId: String? = null,
    val mimeType: String? = null,
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    val channelCount: Int? = null,
    val bitDepth: Int? = null
)

/**
 * A Locate request for one Library list. [index] is the current song's position in [tab]'s own
 * order, so only that tab's list scrolls; a neighbouring pager page keeps its position.
 */
data class LocateScrollRequest(
    val tab: LibraryTabId,
    val index: Int
)

private data class SortOptionsSnapshot(
    val songSort: SortOption,
    val albumSort: SortOption,
    val artistSort: SortOption,
    val folderSort: SortOption,
    val favoriteSort: SortOption,
)

private class PreparedPlaybackQueueSegments(
    val beforeCurrent: List<MediaItem>,
    val afterCurrent: List<MediaItem>
)

/**
 * Songs in the order they play in, with the name and the page of the queue. [playlistIds] holds
 * the playlist of each entry when they do not all come from [playlistId], and [queuedByHandAt] when
 * each one was queued by hand, if any was.
 */
private class PlaybackQueue(
    val songs: List<Song>,
    val name: String,
    val playlistId: String? = null,
    val source: PlaybackQueueSource? = null,
    /** Where the song to start with is, for a queue that can hold it more than once. */
    val startIndex: Int? = null,
    private val playlistIds: List<String?>? = null,
    private val queuedByHandAt: List<Long?>? = null
) {
    fun itemAt(index: Int): MediaItem {
        val playlistId = if (playlistIds != null) playlistIds[index] else playlistId
        val item = MediaItemBuilder.withPlaylistId(MediaItemBuilder.build(songs[index]), playlistId)
        return MediaItemBuilder.withQueuedByHandAt(item, queuedByHandAt?.get(index))
    }
}

/** A [queue] to attach around its first song. While [load] is set, it holds only that song yet. */
private class QueueToAttach(
    val queue: PlaybackQueue,
    val load: (suspend () -> PlaybackQueue)? = null
)

/** The [content] of the `.lrc` file to write next to [song]. */
data class LyricsFileSave(
    val song: Song,
    val content: String
)

private data class ResolvedAlbumSelection(
    val albums: List<Album>,
    val songs: List<Song>,
    val wasTrimmed: Boolean
)

@androidx.annotation.OptIn(UnstableApi::class)
@SuppressLint("LogNotTimber")
@OptIn(coil.annotation.ExperimentalCoilApi::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val playlistContents: dagger.Lazy<PlaylistContents>,
    private val themePreferencesRepository: ThemePreferencesRepository,
    private val albumArtThemeDao: AlbumArtThemeDao,
    val syncManager: SyncManager,

    private val dualPlayerEngine: DualPlayerEngine,
    private val appShortcutManager: AppShortcutManager,
    private val listeningStatsTracker: ListeningStatsTracker,
    private val dailyMixStateHolder: DailyMixStateHolder,
    private val lyricsStateHolder: LyricsStateHolder,
    private val queueStateHolder: QueueStateHolder,
    private val queueUndoStateHolder: QueueUndoStateHolder,
    private val playlistDismissUndoStateHolder: PlaylistDismissUndoStateHolder,
    private val playbackStateHolder: PlaybackStateHolder,
    private val sleepTimerStateHolder: SleepTimerStateHolder,
    private val searchStateHolder: SearchStateHolder,
    private val libraryStateHolder: LibraryStateHolder,
    private val folderNavigationStateHolder: FolderNavigationStateHolder,
    private val libraryTabsStateHolder: LibraryTabsStateHolder,
    private val metadataEditStateHolder: MetadataEditStateHolder,
    private val bulkTagEditor: BulkTagEditor,
    private val songRemovalStateHolder: SongRemovalStateHolder,
    private val externalMediaStateHolder: ExternalMediaStateHolder,
    val themeStateHolder: ThemeStateHolder,
    val multiSelectionStateHolder: MultiSelectionStateHolder,
    val playlistSelectionStateHolder: PlaylistSelectionStateHolder,
    private val sessionToken: SessionToken,
    private val mediaControllerFactory: com.pixel.player.data.media.MediaControllerFactory,
    private val dispatchers: DispatcherProvider,
    private val cloudAccountCleanup: CloudAccountCleanup,
    private val songSharer: SongSharer,
    @param:AppScope private val appScope: CoroutineScope,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    // The open folder itself follows once the folder tree is loaded.
    private val _playerUiState = MutableStateFlow(
        PlayerUiState(currentFolderPath = savedStateHandle[SAVED_FOLDER_PATH])
    )
    val playerUiState: StateFlow<PlayerUiState> = _playerUiState.asStateFlow()

    val queueOrigin: StateFlow<QueueOrigin> = queueStateHolder.queueOrigin

    val queueFlow: StateFlow<ImmutableList<Song>> = _playerUiState
        .map { it.currentPlaybackQueue }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = persistentListOf()
        )

    val stablePlayerState: StateFlow<StablePlayerState> = playbackStateHolder.stablePlayerState
    val playbackHighlightState: StateFlow<PlaybackHighlightState> = playbackStateHolder.stablePlayerState
        .map { state ->
            PlaybackHighlightState(
                currentSongId = state.currentSong?.id,
                isPlaying = state.isPlaying,
                showPauseButton = state.showPauseButton
            )
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = PlaybackHighlightState(
                currentSongId = playbackStateHolder.stablePlayerState.value.currentSong?.id,
                isPlaying = playbackStateHolder.stablePlayerState.value.isPlaying,
                showPauseButton = playbackStateHolder.stablePlayerState.value.showPauseButton
            )
        )
    val hasCurrentSongState: StateFlow<Boolean> = playbackStateHolder.stablePlayerState
        .map { it.currentSong != null && it.currentSong != Song.emptySong() }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = playbackStateHolder.stablePlayerState.value.let {
                it.currentSong != null && it.currentSong != Song.emptySong()
            }
        )
    val isBufferingState: StateFlow<Boolean> = playbackStateHolder.stablePlayerState
        .map { it.isBuffering }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = playbackStateHolder.stablePlayerState.value.isBuffering
        )
    val albumArtPaletteStyle: StateFlow<AlbumArtPaletteStyle> = themePreferencesRepository
        .albumArtPaletteStyleFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AlbumArtPaletteStyle.default
        )
    /**
     * High-frequency playback position should not force global UI recomposition.
     * Keep a dedicated position flow for real-time UI elements (seek bars, lyrics timing).
     */
    val currentPlaybackPosition: StateFlow<Long> = playbackStateHolder.currentPosition
    val playbackHistory = listeningStatsTracker.playbackHistory
    /** [playbackHistory] without the plays recorded while it is collected. */
    val heldPlaybackHistory = playbackHistory.heldWhileCollected(listeningStatsTracker.historyLoads)

    /**
     * False while the main activity is stopped: what only it shows then waits for its next start.
     * Always true in an activity that does not report its stops.
     */
    private val isMainActivityStarted = MutableStateFlow(true)
    private var areLyricsDue = false

    private val lyricsLoadCallback = object : LyricsLoadCallback {
        override fun onLoadingStarted(songId: String) {
            playbackStateHolder.updateStablePlayerState { state ->
                if (state.currentSong?.id != songId) state
                else state.copy(isLoadingLyrics = true, lyrics = null)
            }
        }

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) {
            playbackStateHolder.updateStablePlayerState { state ->
                if (state.currentSong?.id != songId) state
                else state.copy(isLoadingLyrics = false, lyrics = lyrics)
            }
        }
    }



    private val _playlistPickerStorageFilter = MutableStateFlow(com.pixel.player.data.model.StorageFilter.OFFLINE)
    val playlistPickerStorageFilter: StateFlow<com.pixel.player.data.model.StorageFilter> = _playlistPickerStorageFilter.asStateFlow()

    val secondarySongSortOption = userPreferencesRepository.songsSecondarySortOptionFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setSecondarySongSortOption(option: SortOption?) {
        viewModelScope.launch {
            userPreferencesRepository.setSongsSecondarySortOption(option)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val playlistPickerFavoriteSongs: Flow<PagingData<Song>> = combine(
        libraryStateHolder.currentSongSortOption,
        _playlistPickerStorageFilter
    ) { sortOption, storageFilter ->
        sortOption to storageFilter
    }
        .flatMapLatest { (sortOption, storageFilter) ->
            musicRepository.getPaginatedFavoriteSongs(
                sortOption = sortOption,
                storageFilter = storageFilter
            )
        }
        .cachedIn(viewModelScope + dispatchers.default)

    @OptIn(ExperimentalCoroutinesApi::class)
    val playlistPickerSongs: Flow<PagingData<Song>> = combine(
        libraryStateHolder.currentSongSortOption,
        _playlistPickerStorageFilter
    ) { sortOption, storageFilter ->
        sortOption to storageFilter
    }
        .flatMapLatest { (sortOption, storageFilter) ->
            musicRepository.getPaginatedSongs(
                sortOption = sortOption,
                storageFilter = storageFilter
            )
        }
        .cachedIn(viewModelScope + dispatchers.default)

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentSongArtists: StateFlow<ImmutableList<Artist>> = stablePlayerState
        .map { it.currentSong?.id }
        .distinctUntilChanged()
        .flatMapLatest { songId ->
            val idLong = songId?.toLongOrNull()
            if (idLong == null) flowOf<ImmutableList<Artist>>(persistentListOf())
            else musicRepository.getArtistsForSong(idLong).map { it.toImmutableList() }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), persistentListOf())

    private val _sheetState = MutableStateFlow(PlayerSheetState.COLLAPSED)
    val sheetState: StateFlow<PlayerSheetState> = _sheetState.asStateFlow()
    private val _bottomBarHeight = MutableStateFlow(0)
    val bottomBarHeight: StateFlow<Int> = _bottomBarHeight.asStateFlow()
    private val _isQueueSheetVisible = MutableStateFlow(false)
    val isQueueSheetVisible: StateFlow<Boolean> = _isQueueSheetVisible.asStateFlow()
    internal val playerSheetBackCoordinator = PlayerSheetBackCoordinator()

    /** How far the player is open, from 0 to 1. Taps, drags and back gestures all move this one value. */
    val playerContentExpansionFraction = Animatable(0f)

    private var fullPlayerRequest: Job? = null

    private val _isMiniPlayerDismissing = MutableStateFlow(false)
    val isMiniPlayerDismissing: StateFlow<Boolean> = _isMiniPlayerDismissing.asStateFlow()

    fun setMiniPlayerDismissing(dismissing: Boolean) {
        _isMiniPlayerDismissing.value = dismissing
    }

    private val _selectedSongForInfo = MutableStateFlow<Song?>(null)
    val selectedSongForInfo: StateFlow<Song?> = _selectedSongForInfo.asStateFlow()

    val currentAlbumArtColorSchemePair: StateFlow<ColorSchemePair?> = themeStateHolder.currentAlbumArtColorSchemePair

    val playerThemePreference: StateFlow<String> = themePreferencesRepository.playerThemePreferenceFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ThemePreference.ALBUM_ART
        )

    val blurPreferences: StateFlow<BlurPreferences> = themePreferencesRepository.blurPreferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = BlurPreferences()
        )

    val navBarCornerRadius: StateFlow<Int> = userPreferencesRepository.navBarCornerRadiusFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DEFAULT_NAV_BAR_CORNER_RADIUS)

    val navBarStyle: StateFlow<String> = userPreferencesRepository.navBarStyleFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = NavBarStyle.DEFAULT
        )

    val swipeToQueueAction: StateFlow<SwipeToQueueAction> = userPreferencesRepository.swipeToQueueActionFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SwipeToQueueAction.OFF
        )

    // Eagerly: the tap decision reads this value synchronously, with no UI subscriber guaranteed.
    val songTapAction: StateFlow<SongTapAction> = userPreferencesRepository.songTapActionFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SongTapAction.DEFAULT
        )

    // Eagerly: the song menu would otherwise open in its default order and then change.
    val songMenu: StateFlow<SongMenu> = userPreferencesRepository.songMenuFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SongMenu.DEFAULT
        )

    /** A list tap waiting for the user to pick how to queue or play the song (ASK setting). */
    data class PendingSongTap(val song: Song, val playNow: () -> Unit)

    private val _pendingSongTap = MutableStateFlow<PendingSongTap?>(null)
    val pendingSongTap: StateFlow<PendingSongTap?> = _pendingSongTap.asStateFlow()

    val homeCollageSettings: StateFlow<HomeCollageSettings> = combine(
        userPreferencesRepository.collagePatternFlow,
        userPreferencesRepository.collageAutoRotateFlow,
        userPreferencesRepository.collageMotionFlow,
        userPreferencesRepository.collageSpacingFlow,
        userPreferencesRepository.collageLastRotationPatternFlow,
    ) { pattern, autoRotate, motion, spacing, lastRotationPattern ->
        HomeCollageSettings(
            pattern = pattern,
            autoRotate = autoRotate,
            motion = motion,
            spacing = spacing,
            lastRotationPattern = lastRotationPattern,
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HomeCollageSettings()
        )

    /** Remembers the pattern Home's auto-rotate shows, for the next visit to continue from. */
    fun setLastCollageRotationPattern(pattern: CollagePattern) {
        viewModelScope.launch { userPreferencesRepository.setCollageLastRotationPattern(pattern) }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            if (isSyncingStateFlow.value) return@launch
            syncManager.forceRefresh()
        }
    }

    val navBarCompactMode: StateFlow<Boolean> = userPreferencesRepository.navBarCompactModeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    /** Null until the saved mode has been read. */
    val libraryNavigationMode: StateFlow<String?> = userPreferencesRepository.libraryNavigationModeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    val carouselStyle: StateFlow<String> = userPreferencesRepository.carouselStyleFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CarouselStyle.NO_PEEK
        )

    val fullPlayerLoadingTweaks: StateFlow<FullPlayerLoadingTweaks> = userPreferencesRepository.fullPlayerLoadingTweaksFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = FullPlayerLoadingTweaks()
        )

    val nowPlayingControls: StateFlow<NowPlayingControlsPreferences> =
        userPreferencesRepository.nowPlayingControlsFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = NowPlayingControlsPreferences()
            )

    val showPlayerFileInfo: StateFlow<Boolean> = userPreferencesRepository.showPlayerFileInfoFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    /**
     * Whether tapping the background of the player sheet toggles its state.
     * When disabled, users must use gestures or buttons to expand/collapse.
     */
    val tapBackgroundClosesPlayer: StateFlow<Boolean> = userPreferencesRepository.tapBackgroundClosesPlayerFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val hapticsEnabled: StateFlow<Boolean> = userPreferencesRepository.hapticsEnabledFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    val currentSongLyricsSyncOffset: StateFlow<Int> = lyricsStateHolder.currentSongSyncOffset

    val lyricsSourcePreference: StateFlow<LyricsSourcePreference> = userPreferencesRepository.lyricsSourcePreferenceFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LyricsSourcePreference.EMBEDDED_FIRST
        )

    val immersiveLyricsEnabled: StateFlow<Boolean> = userPreferencesRepository.immersiveLyricsEnabledFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val immersiveLyricsTimeout: StateFlow<Long> = userPreferencesRepository.immersiveLyricsTimeoutFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 4000L
        )

    private val _isImmersiveTemporarilyDisabled = MutableStateFlow(false)
    val isImmersiveTemporarilyDisabled: StateFlow<Boolean> = _isImmersiveTemporarilyDisabled.asStateFlow()

    fun setImmersiveTemporarilyDisabled(disabled: Boolean) {
        _isImmersiveTemporarilyDisabled.value = disabled
    }

    val albumArtQuality: StateFlow<AlbumArtQuality> = userPreferencesRepository.albumArtQualityFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlbumArtQuality.HIGH)

    fun setLyricsSyncOffset(songId: String, offsetMs: Int) {
        lyricsStateHolder.setSyncOffset(songId, offsetMs)
    }

    val useSmoothCorners: StateFlow<Boolean> = userPreferencesRepository.useSmoothCornersFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )



    private val _isInitialThemePreloadComplete = MutableStateFlow(false)

    val isEndOfTrackTimerActive: StateFlow<Boolean> = sleepTimerStateHolder.isEndOfTrackTimerActive
    val activeTimerValueDisplay: StateFlow<String?> = sleepTimerStateHolder.activeTimerValueDisplay
    val activeDurationTimer: StateFlow<SleepTimerSession.Timer.Duration?> = sleepTimerStateHolder.activeDurationTimer
    val playCount: StateFlow<Float> = sleepTimerStateHolder.playCount

    val lyricsSearchUiState: StateFlow<LyricsSearchUiState> = lyricsStateHolder.searchUiState

    /** Non-null while the user is being asked what to do about a song's unreadable embedded lyrics. */
    val embeddedLyricsIssue: StateFlow<com.pixel.player.data.model.EmbeddedLyricsIssue?> =
        lyricsStateHolder.embeddedLyricsIssue

    fun useOnlineLyricsForUnreadableEmbedded() {
        lyricsStateHolder.answerEmbeddedLyricsIssue(
            com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy.GO_ONLINE
        )
    }

    fun keepEmbeddedLyricsOnly() {
        lyricsStateHolder.answerEmbeddedLyricsIssue(
            com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED
        )
    }

    fun dismissEmbeddedLyricsIssue() {
        lyricsStateHolder.dismissEmbeddedLyricsIssue()
    }

    private var bufferingDebounceJob: Job? = null



    private val _toastEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val toastEvents = _toastEvents.asSharedFlow()

    private val consentPrompt = SystemConsentPrompt()

    /** The system dialog to show now, which asks for write access to files or deletes them. */
    val consentRequest: StateFlow<android.content.IntentSender?> = consentPrompt.request

    /** [consentRequest] is on screen; its answer goes to [onConsentResult]. */
    fun onConsentRequestShown() = consentPrompt.onShown()

    fun onConsentResult(granted: Boolean) = consentPrompt.onAnswered(granted)

    /** The bulk tag edit that is running, or null. */
    val bulkTagEditProgress: StateFlow<BulkTagEditProgress?> = bulkTagEditor.progress

    private val _lyricsFileToReplace = MutableStateFlow<LyricsFileSave?>(null)
    /** Lyrics that were not saved because the file is already there, until the user decides. */
    val lyricsFileToReplace: StateFlow<LyricsFileSave?> = _lyricsFileToReplace.asStateFlow()
    private var lyricsSaveWithoutFolder: LyricsFileSave? = null
    private val _lyricsFileRequest = MutableSharedFlow<String>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /**
     * Asks where to save the lyrics of a song that has no folder of its own, with a name for the
     * file. The answer goes to [onLyricsFileChosen].
     */
    val lyricsFileRequest: SharedFlow<String> = _lyricsFileRequest.asSharedFlow()
    /** Cut-off songs already asked about, so a denied request is not repeated while this ViewModel lives. */
    private val askedInterruptedSaveRestoreUris = mutableSetOf<String>()

    private val _albumNavigationRequests = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val albumNavigationRequests = _albumNavigationRequests.asSharedFlow()
    private val _artistNavigationRequests = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val artistNavigationRequests = _artistNavigationRequests.asSharedFlow()
    private val _searchNavDoubleTapEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val searchNavDoubleTapEvents = _searchNavDoubleTapEvents.asSharedFlow()
    
    private val _scrollToIndexEvent = MutableSharedFlow<LocateScrollRequest>(extraBufferCapacity = 1)
    val scrollToIndexEvent = _scrollToIndexEvent.asSharedFlow()
    
    private var albumNavigationJob: Job? = null
    private var artistNavigationJob: Job? = null
    private var fullQueuePlaybackJob: Job? = null
    private var fullQueuePlaybackToken: Long = 0L
    private var directPlaybackJob: Job? = null
    private var directPlaybackToken: Long = 0L
    /**
     * Whether the song already shown plays as soon as the player has it: a cloud song can take a
     * while to resolve, and can be paused meanwhile. Null when no song is on its way.
     */
    private var startsOnceResolved: Boolean? = null
    /** The queue being attached; the job that does it is in [queueStateHolder]. */
    private var attachingQueue: QueueToAttach? = null
    /** Makes queue edits take effect one at a time, in the order they were asked for. */
    private val queueEditMutex = Mutex()
    /** Counts the queues started so far, so an edit can tell that its own was replaced. */
    private var queueGeneration = 0
    private var dismissCount = 0
    /** Counts the songs picked, so one that has to wait for its queue doesn't replace a later one. */
    private var songPickCount = 0
    /** Counts the syncs that ended. Songs loaded before one can have old tags or file names. */
    private var libraryRevision = 0
    /** The [libraryRevision] the queue was started at, or null when this view model didn't start it. */
    private var queueLibraryRevision: Int? = null

    private val playbackSpeedScope = PlaybackSpeedScope()
    private val _currentSongPlaybackSpeed = MutableStateFlow<Float?>(null)
    private var songPlaybackSpeedToggleJob: Job? = null

    /** The playing song's own speed from "this song only", or null when it plays at the default speed. */
    val currentSongPlaybackSpeed: StateFlow<Float?> = _currentSongPlaybackSpeed.asStateFlow()

    /**
     * Finds the current song in [tab]'s list and emits its index on [scrollToIndexEvent].
     * Liked only holds favourites in its own sort, so its index comes from that order rather
     * than from the full Songs order.
     */
    fun requestLocateCurrentSong(tab: LibraryTabId) {
        val currentSong = stablePlayerState.value.currentSong ?: return

        viewModelScope.launch {
            try {
                val state = playerUiState.value
                val storageFilter = currentEffectiveLibraryStorageFilter(state)

                val sortedIds = if (tab == LibraryTabId.LIKED) {
                    musicRepository.getFavoriteSongIdsSorted(state.currentFavoriteSortOption, storageFilter)
                } else {
                    musicRepository.getSongIdsSorted(state.currentSongSortOption, storageFilter)
                }

                val unifiedId = currentSong.id.toLongOrNull()
                    ?: currentSong.contentUriString
                        .takeIf { it.isNotBlank() }
                        ?.let { musicRepository.getSongIdByContentUri(it) }

                val index = unifiedId?.let { sortedIds.indexOf(it) } ?: -1

                if (index != -1) {
                    _scrollToIndexEvent.emit(LocateScrollRequest(tab = tab, index = index))
                } else {
                    sendToast(context.getString(R.string.player_song_not_found_in_list))
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to locate current song")
                sendToast(context.getString(R.string.player_could_not_locate_song))
            }
        }
    }

    fun showAndPlaySongFromLibrary(
        song: Song,
        queueName: String = context.getString(R.string.tab_library),
        isVoluntaryPlay: Boolean = true
    ) {
        launchLatestFullQueuePlayback(
            song = song,
            queueName = queueName,
            isVoluntaryPlay = isVoluntaryPlay,
            failureMessage = "Failed to build full library queue for songId=%s"
        ) {
            val sortOption = playerUiState.value.currentSongSortOption
            val storageFilter = currentEffectiveLibraryStorageFilter()
            musicRepository.getSongIdsSorted(sortOption, storageFilter)
        }
    }

    fun showAndPlaySongFromFavorites(
        song: Song,
        queueName: String = context.getString(R.string.queue_name_liked_songs),
        isVoluntaryPlay: Boolean = true
    ) {
        launchLatestFullQueuePlayback(
            song = song,
            queueName = queueName,
            isVoluntaryPlay = isVoluntaryPlay,
            failureMessage = "Failed to build favorites queue for songId=%s"
        ) {
            val sortOption = playerUiState.value.currentFavoriteSortOption
            val storageFilter = currentEffectiveLibraryStorageFilter()
            musicRepository.getFavoriteSongIdsSorted(sortOption, storageFilter)
        }
    }

    suspend fun getSongsForCurrentLibrarySelection(): List<Song> {
        val state = playerUiState.value
        val sortedIds = musicRepository.getSongIdsSorted(
            state.currentSongSortOption,
            currentEffectiveLibraryStorageFilter(state),
        )
        return resolvePlaybackQueueFromSortedIds(sortedIds)
    }

    suspend fun getAlbumsForCurrentLibrarySelection(): List<Album> {
        val state = playerUiState.value
        val minTracks = userPreferencesRepository.minTracksPerAlbumFlow.first()
        return musicRepository.getAlbumsPage(
            limit = -1,
            offset = 0,
            sortOption = state.currentAlbumSortOption,
            storageFilter = currentEffectiveLibraryStorageFilter(state),
            minTracks = minTracks
        )
    }

    suspend fun getArtistsForCurrentLibrarySelection(): List<Artist> {
        val state = playerUiState.value
        return musicRepository.getArtistsPage(
            limit = -1,
            offset = 0,
            sortOption = state.currentArtistSortOption,
            storageFilter = currentEffectiveLibraryStorageFilter(state),
        )
    }

    /** Every song in the Liked list as it is sorted and filtered on screen, not just the loaded pages. */
    suspend fun getSongsForCurrentFavoriteSelection(): List<Song> {
        val state = playerUiState.value
        val sortedIds = musicRepository.getFavoriteSongIdsSorted(
            state.currentFavoriteSortOption,
            currentEffectiveLibraryStorageFilter(state),
        )
        return resolvePlaybackQueueFromSortedIds(sortedIds)
    }

    /** The liked songs the Liked list shows, in the user's own order, whatever it is sorted by. */
    suspend fun getFavoriteSongsInCustomOrder(): List<Song> = resolvePlaybackQueueFromSortedIds(
        musicRepository.getFavoriteSongIdsSorted(
            SortOption.LikedSongCustomOrder,
            currentEffectiveLibraryStorageFilter(),
        )
    )

    /** Saves the custom order of the liked songs; [songIds] are the ones the user sees. */
    fun reorderFavoriteSongs(songIds: List<String>) {
        viewModelScope.launch {
            try {
                musicRepository.reorderFavoriteSongs(songIds.mapNotNull(String::toLongOrNull))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.e(e, "Failed to save the order of the liked songs")
                sendToast(context.getString(R.string.custom_order_save_failed))
            }
        }
    }

    private fun currentEffectiveLibraryStorageFilter(
        state: PlayerUiState = playerUiState.value,
    ): com.pixel.player.data.model.StorageFilter {
        return effectiveLibraryStorageFilter(
            selected = state.currentStorageFilter,
            hideLocalMedia = state.hideLocalMedia,
        )
    }

    private fun launchLatestFullQueuePlayback(
        song: Song,
        queueName: String,
        isVoluntaryPlay: Boolean,
        failureMessage: String,
        sortedIdsProvider: suspend () -> List<Long>
    ) {
        loadThenPlay(
            load = {
                val sortedIds = sortedIdsProvider()
                val loadedQueue = _playerUiState.value.currentPlaybackQueue
                val isLoaded = isLoadedQueueCurrentFor(song.id) &&
                    withContext(dispatchers.default) { loadedQueue.holdsIds(sortedIds) }
                sortedIds to loadedQueue.takeIf { isLoaded }
            },
            onFailure = { error ->
                Timber.e(error, failureMessage, song.id)
                showAndPlaySong(
                    song = song,
                    contextSongs = listOf(song),
                    queueName = queueName,
                    isVoluntaryPlay = isVoluntaryPlay,
                    cancelPendingQueueBuild = false
                )
            }
        ) { (sortedIds, loadedQueue) ->
            if (loadedQueue != null) {
                showAndPlaySong(
                    song = song,
                    contextSongs = loadedQueue,
                    queueName = queueName,
                    isVoluntaryPlay = isVoluntaryPlay,
                    cancelPendingQueueBuild = false
                )
            } else {
                if (isVoluntaryPlay) incrementSongScore(song)
                playFromSortedIds(song, sortedIds, queueName)
            }
        }
    }

    /**
     * Whether [songId] can be played from the loaded queue. After a sync its entries can point to
     * renamed files, so the queue is started again, except for the song that plays already.
     */
    private fun isLoadedQueueCurrentFor(songId: String): Boolean =
        queueLibraryRevision == libraryRevision || mediaController?.currentMediaItem?.mediaId == songId

    private fun List<Song>.holdsIds(sortedIds: List<Long>): Boolean =
        isNotEmpty() && size == sortedIds.size && indices.all { this[it].id.toLongOrNull() == sortedIds[it] }

    /**
     * Runs [load] and hands what it loaded to [play], unless something else was asked to play or
     * the player was dismissed meanwhile: the latest request wins, not the one that loads fastest.
     */
    private fun <T> loadThenPlay(
        load: suspend () -> T,
        onFailure: (Exception) -> Unit = { Timber.e(it, "Could not load what to play") },
        play: (T) -> Unit
    ) {
        cancelPendingFullQueuePlayback()
        cancelPendingDirectPlaybackBuild()
        val requestToken = fullQueuePlaybackToken

        fullQueuePlaybackJob = viewModelScope.launch {
            val loaded = try {
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                throwIfFullQueuePlaybackRequestIsStale(requestToken)
                onFailure(error)
                return@launch
            }
            throwIfFullQueuePlaybackRequestIsStale(requestToken)
            play(loaded)
        }
    }

    /**
     * Plays [song] at once and queues the songs of [sortedIds] around it as soon as they are
     * loaded, so a tap never waits for the whole library to be read.
     */
    private fun playFromSortedIds(song: Song, sortedIds: List<Long>, queueName: String) {
        playThenLoadQueue(song, queueName) {
            val isListed = song.id.toLongOrNull()?.let { it in sortedIds } == true
            if (isListed) resolvePlaybackQueueFromSortedIds(sortedIds) else emptyList()
        }
    }

    /** Plays [song] at once and queues what [loadSongs] returns around it, if [song] is in there. */
    private fun playThenLoadQueue(song: Song, queueName: String, loadSongs: suspend () -> List<Song>) {
        startPlayback {
            val keepsShuffle = keepsShuffleForNewQueue()
            queueStateHolder.setOriginalQueueOrder(listOf(song), listOf(null))
            internalPlaySongs(
                queue = PlaybackQueue(listOf(song), queueName),
                startSong = song,
                loadQueue = {
                    val songs = loadSongs()
                    orderPlaybackQueue(
                        songs = if (songs.any { it.id == song.id }) songs else listOf(song),
                        startSong = song,
                        queueName = queueName,
                        shuffled = keepsShuffle
                    )
                }
            )
        }
    }

    private fun cancelPendingFullQueuePlayback() {
        fullQueuePlaybackToken += 1L
        fullQueuePlaybackJob?.cancel()
        fullQueuePlaybackJob = null
    }

    private fun throwIfFullQueuePlaybackRequestIsStale(requestToken: Long) {
        if (requestToken != fullQueuePlaybackToken) {
            throw CancellationException("Stale full-queue playback request")
        }
    }

    private fun beginDirectPlaybackRequest(): Long {
        queueGeneration++
        queueLibraryRevision = libraryRevision
        cancelPendingDirectPlayback()
        return directPlaybackToken
    }

    private fun cancelPendingDirectPlayback() {
        cancelPendingDirectPlaybackBuild()
        queueStateHolder.cancelQueueAttach()
        attachingQueue = null
    }

    private fun cancelPendingDirectPlaybackBuild() {
        directPlaybackToken += 1L
        directPlaybackJob?.cancel()
        directPlaybackJob = null
        pendingPlaybackAction = null
        startsOnceResolved = null
    }

    private fun throwIfDirectPlaybackRequestIsStale(requestToken: Long) {
        if (requestToken != directPlaybackToken) {
            throw CancellationException("Stale direct playback request")
        }
    }

    /**
     * Runs [start] as the request that decides what plays: it replaces every earlier one that is
     * still loading or attaching its queue, and the next one replaces it.
     */
    private fun startPlayback(start: suspend (requestToken: Long) -> Unit) {
        cancelPendingFullQueuePlayback()
        val requestToken = beginDirectPlaybackRequest()
        directPlaybackJob = viewModelScope.launch {
            start(requestToken)
            if (requestToken == directPlaybackToken) {
                directPlaybackJob = null
            }
        }
    }

    /**
     * Waits until the player holds the whole queue and the controller knows it. A new queue starts
     * with one song, and a restored one with the songs around it, before the rest is attached.
     * Everything is checked again after each wait, so all of it holds when this returns.
     */
    private suspend fun awaitWholeQueue() {
        var needsSync = false
        while (true) {
            val starting = fullQueuePlaybackJob?.takeIf { it.isActive }
                ?: directPlaybackJob?.takeIf { it.isActive }
            if (starting != null) {
                starting.join()
                needsSync = true
            } else if (queueStateHolder.awaitRestoredQueue()) {
                needsSync = true
            } else if (playbackStateHolder.stablePlayerState.value.isShuffleTransitionInProgress) {
                // It replaces the queue with one that lacks the edit.
                playbackStateHolder.stablePlayerState.first { !it.isShuffleTransitionInProgress }
            } else if (needsSync) {
                awaitControllerQueueSync()
                needsSync = false
            } else {
                return
            }
        }
    }

    private suspend fun awaitControllerQueueSync() {
        withTimeoutOrNull(QUEUE_ATTACH_SYNC_TIMEOUT_MS) {
            while (mediaController?.mediaItemCount != dualPlayerEngine.presentedPlayer.mediaItemCount) delay(16)
        }
    }

    /**
     * Runs [edit] once the queue is whole and every edit asked for earlier is done. An edit made
     * while a new queue is still being built applies to that queue. It is dropped when yet another
     * queue was started or the player was dismissed meanwhile.
     */
    private fun editQueue(edit: (MediaController) -> Unit): Job {
        val generationBefore = queueGeneration
        return viewModelScope.launch {
            queueEditMutex.withLock {
                awaitWholeQueue()
                if (queueGeneration == generationBefore) mediaController?.let(edit)
            }
        }
    }

    /**
     * The library songs of [sortedIds], in that order. They are read from the database rather than
     * from the recently played ones, which can still have the tags from before a sync.
     */
    private suspend fun resolvePlaybackQueueFromSortedIds(sortedIds: List<Long>): List<Song> {
        if (sortedIds.isEmpty()) return emptyList()

        return withContext(dispatchers.default) {
            val orderedIds = sortedIds.map(Long::toString)
            val songs = getSongsByIdsChunked(orderedIds)
            libraryStateHolder.cacheSongs(songs)
            val songsById = songs.associateBy { it.id }
            orderedIds.mapNotNull(songsById::get)
        }
    }

    private suspend fun getSongsByIdsChunked(songIds: List<String>): List<Song> {
        if (songIds.isEmpty()) return emptyList()
        if (songIds.size <= SONG_ID_QUERY_CHUNK_SIZE) {
            return musicRepository.getSongsByIds(songIds).first()
        }

        return withContext(dispatchers.io) {
            buildList(songIds.size) {
                songIds.chunked(SONG_ID_QUERY_CHUNK_SIZE).forEach { chunk ->
                    addAll(musicRepository.getSongsByIds(chunk).first())
                }
            }
        }
    }


    @Inject
    lateinit var mediaMapper: com.pixel.player.data.media.MediaMapper

    init {
        viewModelScope.launch { offerToRestoreInterruptedSaves() }
        listeningStatsTracker.initialize(viewModelScope)
        dailyMixStateHolder.initialize(viewModelScope)
        lyricsStateHolder.initialize(viewModelScope, lyricsLoadCallback, playbackStateHolder.stablePlayerState)
        viewModelScope.launch {
            // The playing song follows a new source order too. After a cold start the saved order
            // can also arrive here only once the first song has loaded with the default one.
            lyricsSourcePreference.drop(1).collect {
                loadLyricsForCurrentSong()
                LyricsWidgetUpdater.requestRefresh()
            }
        }
        playbackStateHolder.initialize(coroutineScope = viewModelScope)
        themeStateHolder.initialize(viewModelScope)

        viewModelScope.launch {
            val snapshot = runCatching {
                userPreferencesRepository.getPlaybackQueueSnapshotOnce()
            }.getOrNull() ?: return@launch

            val currentItem = if (snapshot.currentMediaId != null) {
                snapshot.items.find { it.mediaId == snapshot.currentMediaId }
            } else {
                snapshot.items.getOrNull(snapshot.currentIndex)
            } ?: return@launch

            val artworkUri = currentItem.artworkUri?.takeIf { it.isNotBlank() } ?: return@launch

            // Only fills the cache: the colors are shown once the restored song is the current one.
            themeStateHolder.getOrGenerateColorScheme(artworkUri)
        }

        // The only place that says whose colors the player shows. Every change of the current
        // song's cover comes through here.
        stablePlayerState
            .map { it.currentSong?.albumArtUriString?.takeIf { uri -> uri.isNotBlank() } }
            .distinctUntilChanged()
            // mapLatest cancels the in-flight extraction for songs skipped over during a rapid
            // next/previous burst, so only the latest song's palette is computed. With the
            // neighbour preload below, that song is usually a cache hit already.
            .mapLatest(themeStateHolder::showColorsOf)
            .launchIn(viewModelScope)

        // Preload the ±1 queue neighbours' palettes so a skip lands on a cached color scheme and
        // the color animation starts with the carousel instead of trailing it. The debounce
        // (mapLatest restarts the delay on every index change) keeps a skip burst from
        // quantizing every song flicked past. The queue slice is read from _playerUiState rather
        // than queueFlow so this permanent collector doesn't keep queueFlow subscribed.
        combine(
            stablePlayerState.map { it.currentMediaItemIndex }.distinctUntilChanged(),
            _playerUiState.map { it.currentPlaybackQueue }.distinctUntilChanged(),
            isMainActivityStarted
        ) { index, queue, isStarted -> if (isStarted) index to queue else null }
            .mapLatest { indexAndQueue ->
                delay(PALETTE_NEIGHBOR_PRELOAD_DEBOUNCE_MS)
                indexAndQueue
            }
            .filterNotNull()
            .onEach { (index, queue) ->
                QueueUtils.neighborArtworkUris(queue, index)
                    .forEach(themeStateHolder::ensureAlbumColorScheme)
            }
            .launchIn(viewModelScope)

        viewModelScope.launch { followSourcePlaylist() }
        viewModelScope.launch { followLastPlaylistShortcut() }
        viewModelScope.launch { followPauseFades() }

        viewModelScope.launch {
            lyricsStateHolder.songUpdates.collect { update: Pair<com.pixel.player.data.model.Song, com.pixel.player.data.model.Lyrics?> ->
                val song = update.first
                val lyrics = update.second
                if (playbackStateHolder.stablePlayerState.value.currentSong?.id == song.id) {
                    val currentSong = playbackStateHolder.stablePlayerState.value.currentSong
                    val safeSong = if (song.title.isEmpty() && currentSong != null) {
                        currentSong.copy(lyrics = "")
                    } else {
                        song
                    }
                    updateSongInStates(safeSong, lyrics)
                }
                if (_selectedSongForInfo.value?.id == song.id) {
                    val currentSelected = _selectedSongForInfo.value
                    if (song.title.isEmpty() && currentSelected != null) {
                        _selectedSongForInfo.value = currentSelected.copy(lyrics = "")
                    } else {
                        _selectedSongForInfo.value = song
                    }
                }
            }
        }

        lyricsStateHolder.messageEvents
            .onEach { msg: String -> _toastEvents.emit(msg) }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            stablePlayerState
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .collect { songId ->
                    // MusicService drops a song's own speed when another song starts, so only a
                    // song coming back to its saved speed needs telling.
                    val songSpeed = playbackSpeedScope.onCurrentSongChanged(songId)
                    _currentSongPlaybackSpeed.value = songSpeed
                    if (songId != null && songSpeed != null) sendSongPlaybackSpeed(songId, songSpeed)
                }
        }

        viewModelScope.launch {
            stablePlayerState
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .flatMapLatest { songId ->
                    if (songId.isNullOrBlank()) flowOf(null)
                    else musicRepository.getSong(songId)
                }
                .collect { repositorySong ->
                    val currentState = playbackStateHolder.stablePlayerState.value
                    val currentSong = currentState.currentSong ?: return@collect
                    if (repositorySong == null || repositorySong.id != currentSong.id) {
                        return@collect
                    }

                    val hydratedSong = currentSong.withRepositoryHydration(repositorySong)
                    val shouldReloadLyrics = hydratedSong.improvesLyricsLookupComparedTo(
                        previousSong = currentSong,
                        hasLyrics = currentState.lyrics != null,
                        isLookupRunning = currentState.isLoadingLyrics
                    )

                    if (hydratedSong != currentSong) {
                        updateSongInStates(hydratedSong)

                        if (_selectedSongForInfo.value?.id == hydratedSong.id) {
                            _selectedSongForInfo.value = hydratedSong
                        }
                    }

                    if (shouldReloadLyrics) loadLyrics(hydratedSong)
                }
        }
    }

    /**
     * A pause is reported when its fade starts, but the song plays on until the fade ends. The
     * controller tells nobody about that, so the place it stopped at is read from the engine.
     */
    private suspend fun followPauseFades() {
        dualPlayerEngine.sessionFade
            .map { it?.toPause == true }
            .distinctUntilChanged()
            .drop(1)
            .collect { isFadingToPause ->
                if (isFadingToPause || dualPlayerEngine.masterPlayerOrNull == null) return@collect
                val player = dualPlayerEngine.presentedPlayer
                val mediaId = player.currentMediaItem?.mediaId ?: return@collect
                if (player.playWhenReady || mediaId != stablePlayerState.value.currentSong?.id) return@collect
                syncPlaybackPositionFromPlayer(mediaId, player.currentPosition)
            }
    }

    /** Keeps the name and the link of "Playing from" right while the playlist it names changes. */
    private suspend fun followSourcePlaylist() {
        queueOrigin
            .map { (it.source as? PlaybackQueueSource.Playlist)?.playlistId }
            .distinctUntilChanged()
            .collectLatest { playlistId ->
                if (playlistId == null) return@collectLatest
                // Folders played like a playlist are not stored and never have a name here.
                var knownName: String? = null
                playlistPreferencesRepository.observePlaylistName(playlistId).collect { name ->
                    val previousName = knownName ?: name
                    knownName = name
                    if (name == previousName) return@collect
                    queueStateHolder.updateQueueOrigin { origin ->
                        when {
                            origin.source != PlaybackQueueSource.Playlist(playlistId) -> origin
                            name == null -> origin.copy(source = null)
                            origin.name == previousName -> origin.copy(name = name)
                            else -> origin
                        }
                    }
                }
            }
    }

    /** Keeps the shortcut to the last played playlist right while that playlist changes. */
    private suspend fun followLastPlaylistShortcut() {
        userPreferencesRepository.lastPlaylistIdFlow.collectLatest { playlistId ->
            if (playlistId == null) return@collectLatest
            var isKnown = false
            playlistPreferencesRepository.observePlaylistName(playlistId).collect { name ->
                if (name != null) {
                    isKnown = true
                    if (name != userPreferencesRepository.lastPlaylistNameFlow.first()) {
                        appShortcutManager.updateLastPlaylistShortcut(playlistId, name)
                    }
                } else if (isKnown) {
                    isKnown = false
                    appShortcutManager.removeLastPlaylistShortcut()
                }
            }
        }
    }

    fun sendToast(message: String) {
        viewModelScope.launch {
            _toastEvents.emit(message)
        }
    }

    fun onSearchNavIconDoubleTapped() {
        _searchNavDoubleTapEvents.tryEmit(Unit)
    }


    val lastLibraryTabIndexFlow: StateFlow<Int> =
        userPreferencesRepository.lastLibraryTabIndexFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    private val defaultLibraryTabs: ImmutableList<String> =
        LibraryTabId.entries.map { it.storageKey }.toImmutableList()

    val libraryTabsFlow: StateFlow<ImmutableList<String>> = userPreferencesRepository.libraryTabsOrderFlow
        .map { orderJson ->
            if (orderJson != null) {
                try {
                    // An empty saved order (hand-edited or restored) would leave the library without pages.
                    Json.decodeFromString<List<String>>(orderJson).toImmutableList()
                        .ifEmpty { defaultLibraryTabs }
                } catch (e: Exception) {
                    defaultLibraryTabs
                }
            } else {
                defaultLibraryTabs
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), defaultLibraryTabs)

    private val _loadedTabs = MutableStateFlow(emptySet<String>())

    private val _currentLibraryTabId = MutableStateFlow(LibraryTabId.SONGS)
    val currentLibraryTabId: StateFlow<LibraryTabId> = _currentLibraryTabId.asStateFlow()

    private val _isSortingSheetVisible = MutableStateFlow(false)
    val isSortingSheetVisible: StateFlow<Boolean> = _isSortingSheetVisible.asStateFlow()

    val availableSortOptions: StateFlow<List<SortOption>> =
        currentLibraryTabId.map { tabId ->
            Trace.beginSection("PlayerViewModel.availableSortOptionsMapping")
            try {
                when (tabId) {
                    LibraryTabId.SONGS -> SortOption.SONGS
                    LibraryTabId.ALBUMS -> SortOption.ALBUMS
                    LibraryTabId.ARTISTS -> SortOption.ARTISTS
                    LibraryTabId.PLAYLISTS -> SortOption.PLAYLISTS
                    LibraryTabId.FOLDERS -> SortOption.FOLDERS
                    LibraryTabId.LIKED -> SortOption.LIKED
                    LibraryTabId.GENRES -> SortOption.GENRES
                }
            } finally {
                Trace.endSection()
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SortOption.SONGS
        )

    val showQueueHistory: StateFlow<Boolean> = userPreferencesRepository.showQueueHistoryFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    val defaultPlaybackSpeed: StateFlow<Float> = userPreferencesRepository.playbackSpeedFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 1.0f
        )

    val isSyncingStateFlow: StateFlow<Boolean> = syncManager.isSyncing
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    private val _isInitialDataLoaded = MutableStateFlow(false)

    /** The current search runs only while this is collected. */
    val searchResults: StateFlow<SearchResults> = searchStateHolder.searchResults

    /** Null until the first genre list arrives, so a screen can tell loading from empty. */
    val loadedGenres: StateFlow<ImmutableList<Genre>?> = libraryStateHolder.genres
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val currentGenreSortOption: StateFlow<SortOption> = libraryStateHolder.currentGenreSortOption

    /** The Library's Genres tab: [loadedGenres] in the chosen sort, or null while still loading. */
    val libraryGenres: StateFlow<LibraryGenresState?> =
        combine(loadedGenres, currentGenreSortOption) { genres, sortOption ->
            genres?.let {
                LibraryGenresState(
                    genres = sortGenresList(it, sortOption).toImmutableList(),
                    sortOption = sortOption
                )
            }
        }
            .flowOn(dispatchers.default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null
            )

    /** How many covers have colors of their own. */
    val paletteCoverCount: Flow<Int> get() = musicRepository.getDistinctAlbumArtCount()

    /** One song for each of those covers. */
    suspend fun paletteRegenerationTargets(): List<Song> = musicRepository.getDistinctAlbumArtSongs()

    val homeMixPreviewSongs: StateFlow<ImmutableList<Song>> = musicRepository.getHomeMixPreviewSongs(
        limit = HOME_MIX_PREVIEW_LIMIT
    ).map { it.toImmutableList() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = persistentListOf()
        )

    val songCountFlow: StateFlow<Int> = musicRepository.getSongCountFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val hasCloudSongsFlow: StateFlow<Boolean?> = musicRepository.getCloudSongCountFlow()
        .map<Int, Boolean?> { it > 0 }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    var searchQuery by mutableStateOf("")
        private set

    fun updateSearchQuery(query: String) {
        searchQuery = query
    }

    private var mediaController: MediaController? = null
    private var mediaControllerPlaybackListener: Player.Listener? = null

    /** True once the session has said that it restored no queue, so no song comes up on its own. */
    private val _nothingRestored = MutableStateFlow(false)
    val nothingRestored: StateFlow<Boolean> = _nothingRestored.asStateFlow()

    private val mediaControllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (mediaController === controller) {
                mediaControllerPlaybackListener?.let(controller::removeListener)
                mediaControllerPlaybackListener = null
                playbackStateHolder.clearMediaController(controller)
                mediaController = null
                sessionShuffleEnabled = null
            }
        }

        override fun onCustomCommand(
            controller: MediaController,
            command: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (command.customAction == MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE) {
                val enabled = args.getBoolean(
                    MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                    false
                )
                sessionShuffleEnabled = enabled
                if (args.getBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_APPLIED, false)) {
                    playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = enabled) }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                viewModelScope.launch {
                    if (enabled != playbackStateHolder.stablePlayerState.value.isShuffleEnabled) {
                        toggleShuffle()
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction == MusicNotificationProvider.CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED) {
                val songId = args.getString(MusicNotificationProvider.EXTRA_SONG_ID)
                val speed = if (args.containsKey(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED)) {
                    PlaybackSpeedUtils.normalize(
                        args.getFloat(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED)
                    )
                } else {
                    null
                }
                val currentSongId = playbackStateHolder.stablePlayerState.value.currentSong?.id
                _currentSongPlaybackSpeed.value = playbackSpeedScope.syncFromService(
                    serviceSongId = songId,
                    serviceSpeed = speed,
                    currentSongId = currentSongId,
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
    }
    /** Null until [connectToSession]. */
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    /** The shuffle state the session is known to have, or null until it has told. */
    private var sessionShuffleEnabled: Boolean? = null

    private var pendingPlaybackAction: (() -> Unit)? = null
    private var metadataProbeJob: Job? = null
    private var metadataProbeMediaId: String? = null
    private val playbackAudioMetadataResolver = PlaybackAudioMetadataResolver()

    private val _playbackAudioMetadata = MutableStateFlow(PlaybackAudioMetadata())
    val playbackAudioMetadata: StateFlow<PlaybackAudioMetadata> = _playbackAudioMetadata.asStateFlow()

    val favoriteSongIds: StateFlow<Set<String>> = musicRepository
        .getFavoriteSongIdsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val isCurrentSongFavorite: StateFlow<Boolean> = combine(
        stablePlayerState
            .map { it.currentSong }
            .distinctUntilChanged { old, new ->
                old?.id == new?.id &&
                    old?.contentUriString == new?.contentUriString &&
                    old?.path == new?.path
            }
            .flatMapLatest { song ->
                kotlinx.coroutines.flow.flow {
                    emit(resolveLibrarySongId(song))
                }
            },
        favoriteSongIds
    ) { favoriteSongId, ids ->
        favoriteSongId?.let { ids.contains(it) } ?: false
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    data class FullPlayerSlice(
        val currentSongArtists: ImmutableList<Artist> = persistentListOf(),
        val lyricsSyncOffset: Int = 0,
        val albumArtQuality: AlbumArtQuality = AlbumArtQuality.HIGH,
        val audioMetadata: PlaybackAudioMetadata = PlaybackAudioMetadata(),
        val showPlayerFileInfo: Boolean = true,
        val immersiveLyricsEnabled: Boolean = false,
        val immersiveLyricsTimeout: Long = 4000L,
        val isImmersiveTemporarilyDisabled: Boolean = false
    )

    private val fullPlayerSlicePart1 = combine(
        currentSongArtists,
        currentSongLyricsSyncOffset,
        albumArtQuality,
        playbackAudioMetadata,
        showPlayerFileInfo
    ) { artists: ImmutableList<Artist>, syncOffset: Int, artQuality: AlbumArtQuality,
        audioMeta: PlaybackAudioMetadata, showFileInfo: Boolean ->
        FullPlayerSlicePart1(artists, syncOffset, artQuality, audioMeta, showFileInfo)
    }

    private val fullPlayerSlicePart2 = combine(
        immersiveLyricsEnabled,
        immersiveLyricsTimeout,
        isImmersiveTemporarilyDisabled
    ) { immersive: Boolean, immersiveTimeout: Long, immersiveDisabled: Boolean ->
        FullPlayerSlicePart2(immersive, immersiveTimeout, immersiveDisabled)
    }

    private data class FullPlayerSlicePart1(
        val currentSongArtists: ImmutableList<Artist>,
        val lyricsSyncOffset: Int,
        val albumArtQuality: AlbumArtQuality,
        val audioMetadata: PlaybackAudioMetadata,
        val showPlayerFileInfo: Boolean
    )

    private data class FullPlayerSlicePart2(
        val immersiveLyricsEnabled: Boolean,
        val immersiveLyricsTimeout: Long,
        val isImmersiveTemporarilyDisabled: Boolean
    )

    val fullPlayerSlice: StateFlow<FullPlayerSlice> = combine(
        fullPlayerSlicePart1,
        fullPlayerSlicePart2
    ) { p1, p2 ->
        FullPlayerSlice(
            currentSongArtists = p1.currentSongArtists,
            lyricsSyncOffset = p1.lyricsSyncOffset,
            albumArtQuality = p1.albumArtQuality,
            audioMetadata = p1.audioMetadata,
            showPlayerFileInfo = p1.showPlayerFileInfo,
            immersiveLyricsEnabled = p2.immersiveLyricsEnabled,
            immersiveLyricsTimeout = p2.immersiveLyricsTimeout,
            isImmersiveTemporarilyDisabled = p2.isImmersiveTemporarilyDisabled
        )
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FullPlayerSlice())

    data class PlayerConfigSlice(
        val navBarCornerRadius: Int = DEFAULT_NAV_BAR_CORNER_RADIUS,
        val navBarStyle: String = NavBarStyle.DEFAULT,
        val carouselStyle: String = CarouselStyle.NO_PEEK,
        val fullPlayerLoadingTweaks: FullPlayerLoadingTweaks = FullPlayerLoadingTweaks(),
        val tapBackgroundClosesPlayer: Boolean = false,
        val useSmoothCorners: Boolean = false,
        val playerThemePreference: String = ThemePreference.ALBUM_ART,
        val miniPlayerSwipeToSkip: Boolean = false
    )

    private val playerConfigSlicePart1 = combine(
        navBarCornerRadius,
        navBarStyle,
        carouselStyle,
        fullPlayerLoadingTweaks,
        tapBackgroundClosesPlayer
    ) { radius, style, carousel, tweaks, tapClose ->
        PlayerConfigSlicePart1(radius, style, carousel, tweaks, tapClose)
    }

    private data class PlayerConfigSlicePart1(
        val navBarCornerRadius: Int,
        val navBarStyle: String,
        val carouselStyle: String,
        val fullPlayerLoadingTweaks: FullPlayerLoadingTweaks,
        val tapBackgroundClosesPlayer: Boolean
    )

    val playerConfigSlice: StateFlow<PlayerConfigSlice> = combine(
        playerConfigSlicePart1,
        useSmoothCorners,
        playerThemePreference,
        userPreferencesRepository.miniPlayerSwipeToSkipFlow
    ) { p1, smoothCorners, themePref, swipeToSkip ->
        PlayerConfigSlice(
            navBarCornerRadius = p1.navBarCornerRadius,
            navBarStyle = p1.navBarStyle,
            carouselStyle = p1.carouselStyle,
            fullPlayerLoadingTweaks = p1.fullPlayerLoadingTweaks,
            tapBackgroundClosesPlayer = p1.tapBackgroundClosesPlayer,
            useSmoothCorners = smoothCorners,
            playerThemePreference = themePref,
            miniPlayerSwipeToSkip = swipeToSkip
        )
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlayerConfigSlice())

    val favoritesPagingFlow = libraryStateHolder.favoritesPagingFlow

    val dailyMixSongs: StateFlow<ImmutableList<Song>> = dailyMixStateHolder.dailyMixSongs
    val isDailyMixLoading: StateFlow<Boolean> = dailyMixStateHolder.isDailyMixLoading
    val yourMixSongs: StateFlow<ImmutableList<Song>> = dailyMixStateHolder.yourMixSongs

    fun removeFromDailyMix(songId: String) {
        dailyMixStateHolder.removeFromDailyMix(songId)
    }

    /**
     * Observes a song by ID from Room DB, combined with the latest favorite status.
     * Uses direct Room query instead of scanning the full in-memory list.
     */
    fun observeSong(songId: String?): Flow<Song?> {
        if (songId == null) return flowOf(null)
        return combine(
            musicRepository.getSong(songId),
            favoriteSongIds
        ) { song, favorites ->
            song?.copy(isFavorite = favorites.contains(songId))
        }.distinctUntilChanged()
    }

    /**
     * The library's copy of [song] as it changes, or [song] itself while the library has none. A
     * file opened from another app may be a library song: it is looked up by address and path.
     */
    fun observeLibrarySong(song: Song): Flow<Song> =
        kotlinx.coroutines.flow.flow { emit(resolveLibrarySongId(song)) }
            .flatMapLatest { librarySongId -> observeSong(librarySongId) }
            .map { it ?: song }



    /**
     * Your Mix shuffle: plays the shown mix, or a random library sample when Home falls back to
     * the library ([fromLibrary]), never songs or albums excluded from mixes.
     */
    fun shuffleYourMix(songs: List<Song>, queueName: String, fromLibrary: Boolean) {
        loadThenPlay(
            load = {
                val source = if (fromLibrary) {
                    musicRepository.getRandomSongs(limit = QueueStateHolder.SHUFFLE_ALL_SONG_LIMIT)
                } else {
                    songs
                }
                dailyMixStateHolder.eligibleMixSongs(source)
            }
        ) { eligible -> playSongsShuffled(eligible, queueName, startAtZero = true) }
    }

    /**
     * The library songs a Shuffle All mixes, at most [QueueStateHolder.SHUFFLE_ALL_SONG_LIMIT] of
     * them, in the order of the Songs tab: that is the order shuffle off goes back to.
     */
    private suspend fun loadLibrarySongsToShuffle(
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Song> {
        val sortedIds = musicRepository.getSongIdsSorted(playerUiState.value.currentSongSortOption, storageFilter)
        val sampledIds = withContext(dispatchers.default) {
            QueueUtils.sampleInOrder(sortedIds, QueueStateHolder.SHUFFLE_ALL_SONG_LIMIT)
        }
        return resolvePlaybackQueueFromSortedIds(sampledIds)
    }

    fun shuffleAllSongs(queueName: String = context.getString(R.string.queue_name_all_songs_shuffled)) {
        Timber.tag("ShuffleDebug").d("shuffleAllSongs called.")

        loadThenPlay(
            load = { loadLibrarySongsToShuffle(currentEffectiveLibraryStorageFilter()) }
        ) { songs -> playSongsShuffled(songs, queueName, startAtZero = true, isWholeLibrary = true) }
    }

    /**
     * Called from Quick Settings tile. Unlike shuffleAllSongs(), this always starts
     * fresh playback regardless of current state, and correctly handles the case
     * where the MediaController isn't ready yet (cold start from tile). It mixes the whole
     * library, whatever the Library screen is filtered to.
     */
    fun triggerShuffleAllFromTile() {
        Timber.d("[TileDebug] triggerShuffleAllFromTile called. mediaController=${mediaController != null}")
        val action: () -> Unit = {
            Timber.d("[TileDebug] action() invoked")
            val wholeLibrary = com.pixel.player.data.model.StorageFilter.ALL
            loadThenPlay(
                load = {
                    var songs = loadLibrarySongsToShuffle(wholeLibrary)
                    Timber.d("[TileDebug] Repository returned ${songs.size} songs immediately")

                    if (songs.isEmpty()) {
                        Timber.d("[TileDebug] No songs available yet, triggering sync and retrying")
                        syncManager.sync()
                        songs = withTimeoutOrNull(30_000L) {
                            var refreshedSongs = emptyList<Song>()
                            while (refreshedSongs.isEmpty()) {
                                refreshedSongs = loadLibrarySongsToShuffle(wholeLibrary)
                                if (refreshedSongs.isEmpty()) {
                                    delay(500L)
                                }
                            }
                            refreshedSongs
                        }
                            ?: emptyList()
                        Timber.d("[TileDebug] After retry, repository returned ${songs.size} songs")
                    }
                    songs
                }
            ) { songs ->
                if (songs.isNotEmpty()) {
                    Timber.d("[TileDebug] Calling playSongsShuffled with ${songs.size} songs")
                    playSongsShuffled(
                        songs,
                        context.getString(R.string.queue_name_all_songs_shuffled),
                        startAtZero = true,
                        isWholeLibrary = true
                    )
                } else {
                    Timber.w("[TileDebug] No songs found even after sync - library may be empty")
                    sendToast(context.getString(R.string.player_no_songs_in_library_toast))
                }
            }
        }

        if (mediaController == null) {
            Timber.d("[TileDebug] mediaController null, queuing as pendingPlaybackAction")
            pendingPlaybackAction = action
            connectToSession()
        } else {
            Timber.d("[TileDebug] mediaController ready, calling action immediately")
            action()
        }
    }

    fun playRandomSong() = shuffleAllSongs()

    fun shuffleFavoriteSongs() {
        Timber.tag("ShuffleDebug").d("shuffleFavoriteSongs called.")

        loadThenPlay(load = { getSongsForCurrentFavoriteSelection() }) { songs ->
            playSongsShuffled(
                songs,
                context.getString(R.string.queue_name_liked_songs_shuffled),
                startAtZero = true
            )
        }
    }

    /** Only the album pick is random; its tracks play in album order. */
    fun playRandomAlbum() {
        loadThenPlay(load = { getAlbumsForCurrentLibrarySelection().randomOrNull() }) { album ->
            album?.let(::playAlbum)
        }
    }

    fun shuffleRandomGenre() {
        loadThenPlay(
            load = {
                val allGenres = loadedGenres.value ?: libraryStateHolder.genres.first()
                // Unknown is the bucket of untagged songs, so it is only picked when nothing else is.
                allGenres
                    .filterNot { it.id == UNKNOWN_GENRE_ID }
                    .ifEmpty { allGenres }
                    .randomOrNull()
                    ?.let { genre -> genre.name to musicRepository.getMusicByGenre(genre.name).first() }
            }
        ) { picked -> picked?.let { (genreName, songs) -> playSongsShuffled(songs, genreName, startAtZero = true) } }
    }

    fun shuffleRandomArtist() {
        loadThenPlay(
            load = {
                getArtistsForCurrentLibrarySelection().randomOrNull()
                    ?.let { artist -> artist.name to musicRepository.getSongsForArtist(artist.id).first() }
            }
        ) { picked -> picked?.let { (artistName, songs) -> playSongsShuffled(songs, artistName, startAtZero = true) } }
    }

    /** Shuffles one of [playlistIds] with the songs its page would show, so a smart one is up to date. */
    fun shuffleRandomPlaylist(playlistIds: List<String>) {
        loadThenPlay(
            load = { playlistIds.randomOrNull()?.let { playlistContents.get().songsOf(it) } }
        ) { picked ->
            picked?.let { (playlist, songs) ->
                playSongsShuffled(songs, playlist.name, playlistId = playlist.id, startAtZero = true)
            }
        }
    }


    private fun loadPersistedDailyMix() {
        dailyMixStateHolder.loadPersistedDailyMix()
    }

    fun forceUpdateDailyMix() {
        dailyMixStateHolder.forceUpdate()
    }

    private var transitionSchedulerJob: Job? = null

    private fun incrementSongScore(song: Song) {
        listeningStatsTracker.onVoluntarySelection(song.id)
    }

    fun updateQueueSheetVisibility(visible: Boolean) {
        _isQueueSheetVisible.value = visible
    }

    private fun resolveSortOption(
        optionKey: String?,
        allowed: Collection<SortOption>,
        fallback: SortOption
    ): SortOption {
        return SortOption.fromStorageKey(optionKey, allowed, fallback)
    }

    private data class FolderSourceState(
        val source: FolderSource,
        val rootPath: String,
        val isSdCardAvailable: Boolean
    )

    private fun resolveFolderSourceState(preferredSource: FolderSource): FolderSourceState {
        val storages = StorageUtils.getAvailableStorages(context)
        val internalPath = storages
            .firstOrNull { it.storageType == StorageType.INTERNAL }
            ?.path
            ?.path
            ?: android.os.Environment.getExternalStorageDirectory().path
        val sdPath = storages
            .firstOrNull { it.storageType == StorageType.SD_CARD }
            ?.path
            ?.path

        val effectiveSource = if (!ENABLE_FOLDERS_SOURCE_SWITCHING) {
            FolderSource.INTERNAL
        } else if (preferredSource == FolderSource.SD_CARD && sdPath == null) {
            FolderSource.INTERNAL
        } else {
            preferredSource
        }

        val resolvedRootPath = if (effectiveSource == FolderSource.SD_CARD) sdPath!! else internalPath
        return FolderSourceState(
            source = effectiveSource,
            rootPath = resolvedRootPath,
            isSdCardAvailable = sdPath != null
        )
    }

    init {
        traceSection("PlayerViewModel.init") {
            Timber.tag("PlayerViewModel").i("init started.")


            viewModelScope.launch {
                userPreferencesRepository.migrateTabOrder()
                userPreferencesRepository.migrateGenresTab()
            }

            viewModelScope.launch {
                userPreferencesRepository.ensureLibrarySortDefaults()
            }

            viewModelScope.launch {
                val legacyFavoriteIds = userPreferencesRepository.favoriteSongIdsFlow.first()
                if (legacyFavoriteIds.isNotEmpty()) {
                    val roomFavoriteIds = musicRepository.getFavoriteSongIdsOnce()
                    if (roomFavoriteIds.isEmpty()) {
                        legacyFavoriteIds.forEach { songId ->
                            musicRepository.setFavoriteStatus(songId, true)
                        }
                    }
                    userPreferencesRepository.clearFavoriteSongIds()
                }
            }

            viewModelScope.launch {
                userPreferencesRepository.isFoldersPlaylistViewFlow.collect { isPlaylistView ->
                    folderNavigationStateHolder.setFoldersPlaylistViewState(
                        isPlaylistView = isPlaylistView,
                        updateUiState = { mutation -> _playerUiState.update(mutation) }
                    )
                }
            }

            viewModelScope.launch {
                userPreferencesRepository.foldersSourceFlow.collect { preferredSource ->
                    val resolved = withContext(dispatchers.io) {
                        resolveFolderSourceState(preferredSource)
                    }
                    if (resolved.source != preferredSource) {
                        userPreferencesRepository.setFoldersSource(resolved.source)
                    }

                    _playerUiState.update { currentState ->
                        // Without a root path this is the first value, not a change.
                        val sourceChanged = currentState.folderSourceRootPath.isNotEmpty() &&
                            (currentState.folderSource != resolved.source ||
                                currentState.folderSourceRootPath != resolved.rootPath)
                        currentState.copy(
                            folderSource = resolved.source,
                            folderSourceRootPath = resolved.rootPath,
                            isSdCardAvailable = resolved.isSdCardAvailable,
                            currentFolderPath = if (sourceChanged) null else currentState.currentFolderPath,
                            currentFolder = if (sourceChanged) null else currentState.currentFolder
                        )
                    }
                }
            }

            viewModelScope.launch {
                combine(
                    userPreferencesRepository.folderBackGestureNavigationFlow,
                    userPreferencesRepository.isAlbumsListViewFlow,
                    userPreferencesRepository.isPlaylistsGridViewFlow,
                ) { gestureNav, albumsList, playlistsGrid ->
                    Triple(gestureNav, albumsList, playlistsGrid)
                }.collect { (gestureNav, albumsList, playlistsGrid) ->
                    _playerUiState.update {
                        it.copy(
                            folderBackGestureNavigationEnabled = gestureNav,
                            isAlbumsListView = albumsList,
                            isPlaylistsGridView = playlistsGrid,
                        )
                    }
                }
            }

            viewModelScope.launch {
                userPreferencesRepository.albumCardStyleFlow.collect { style ->
                    _playerUiState.update { it.copy(albumCardStyle = style) }
                }
            }

            viewModelScope.launch {
                combine(libraryTabsFlow, lastLibraryTabIndexFlow) { tabs, index ->
                    // Wrap a saved index that outlived a shorter tab list, as LibraryScreen does.
                    tabs.getOrNull(index.mod(tabs.size.coerceAtLeast(1)))?.toLibraryTabIdOrNull()
                        ?: LibraryTabId.SONGS
                }.collect { tabId ->
                    _currentLibraryTabId.value = tabId
                }
            }

            // LibraryStateHolder.initialize() below loads all persisted sort options once and
            // feeds them into _playerUiState via the sort-option collectors, avoiding duplicate
            // DataStore reads and empty-list sorts during cold start.

            viewModelScope.launch {
                val isPersistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
                if (isPersistent) {
                    val savedShuffle = userPreferencesRepository.isShuffleOnFlow.first()
                    if (sessionShuffleEnabled == null) {
                        playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = savedShuffle) }
                    }
                }
            }

            loadPersistedDailyMix()

            // The library follows the excluded folders at once; the mixes must not wait for the
            // sync that comes later, which may also fail.
            musicRepository.hiddenFolders
                .drop(1)
                .onEach { checkAndUpdateDailyMixIfNeeded() }
                .launchIn(viewModelScope)

            // Hiding a song takes it out of the library without a sync.
            musicRepository.hiddenSongs
                .drop(1)
                .onEach { checkAndUpdateDailyMixIfNeeded() }
                .launchIn(viewModelScope)

            // Nor may they offer songs of a server that was switched off or removed.
            cloudAccountCleanup.removals
                .onEach { checkAndUpdateDailyMixIfNeeded() }
                .launchIn(viewModelScope)

            viewModelScope.launch {
                isSyncingStateFlow.collect { isSyncing ->
                    val oldSyncingLibraryState = _playerUiState.value.isSyncingLibrary
                    _playerUiState.update { it.copy(isSyncingLibrary = isSyncing) }

                    if (oldSyncingLibraryState && !isSyncing) {
                        libraryRevision++
                        libraryStateHolder.clearCachedSongs()
                        Timber.tag("PlayerViewModel").i("Sync completed. Calling resetAndLoadInitialData from isSyncingStateFlow observer.")
                        resetAndLoadInitialData("isSyncingStateFlow observer")
                    }
                }
            }

            viewModelScope.launch {
                if (!isSyncingStateFlow.value && !_isInitialDataLoaded.value) {
                    Timber.tag("PlayerViewModel").i("Initial check: Sync not active and initial data not loaded. Calling resetAndLoadInitialData.")
                    resetAndLoadInitialData("Initial Check")
                }
            }

            // Reopened while the service runs: there is nothing left to build, and the mini player
            // belongs in the first frame.
            if (isPlayerBuilt) connectToSession()


            sleepTimerStateHolder.initialize(
                scope = viewModelScope,
                toastEmitter = { msg -> _toastEvents.emit(msg) },
                mediaControllerProvider = { mediaController },
                songTitleResolver = { songId ->
                    songId?.let { id ->
                        libraryStateHolder.lookupCachedSong(id)?.title
                            ?: _playerUiState.value.currentPlaybackQueue.find { it.id == id }?.title
                    }
                }
            )

            searchStateHolder.initialize(viewModelScope)

            viewModelScope.launch {
                combine(
                    searchStateHolder.selectedSearchFilter,
                    searchStateHolder.searchHistory,
                    ::Pair
                ).collect { (filter, history) ->
                    _playerUiState.update {
                        it.copy(
                            selectedSearchFilter = filter,
                            searchHistory = history,
                        )
                    }
                }
            }

            libraryStateHolder.initialize(viewModelScope)

            viewModelScope.launch {
                combine(
                    libraryStateHolder.musicFolders,
                    libraryStateHolder.isLoadingCategories,
                ) { folders, loadingCategories ->
                    folders to loadingCategories
                }.collect { (folders, loadingCategories) ->
                    _playerUiState.update {
                        val updated = it.copy(
                            musicFolders = folders,
                            isLoadingLibraryCategories = loadingCategories,
                        )
                        if (libraryStateHolder.areFoldersLoaded) {
                            folderNavigationStateHolder.followTree(updated)
                        } else {
                            updated
                        }
                    }
                }
            }

            viewModelScope.launch {
                folderNavigationStateHolder
                    .openFolderSongs(_playerUiState, loadSongs = musicRepository::getSongsByIds)
                    .flowOn(dispatchers.default)
                    .collect { loaded ->
                        _playerUiState.update { folderNavigationStateHolder.withLoadedSongs(it, loaded) }
                    }
            }

            restoreAndSaveOpenScreens()

            viewModelScope.launch {
                combine(
                    libraryStateHolder.currentSongSortOption,
                    libraryStateHolder.currentAlbumSortOption,
                    libraryStateHolder.currentArtistSortOption,
                    libraryStateHolder.currentFolderSortOption,
                    libraryStateHolder.currentFavoriteSortOption,
                ) { songSort, albumSort, artistSort, folderSort, favoriteSort ->
                    SortOptionsSnapshot(songSort, albumSort, artistSort, folderSort, favoriteSort)
                }.collect { snapshot ->
                    _playerUiState.update {
                        it.copy(
                            currentSongSortOption = snapshot.songSort,
                            currentAlbumSortOption = snapshot.albumSort,
                            currentArtistSortOption = snapshot.artistSort,
                            currentFolderSortOption = snapshot.folderSort,
                            currentFavoriteSortOption = snapshot.favoriteSort,
                        )
                    }
                }
            }
            viewModelScope.launch {
                libraryStateHolder.currentFolderSongSortOption.collect { folderSongSort ->
                    _playerUiState.update { it.copy(currentFolderSongSortOption = folderSongSort) }
                }
            }
            viewModelScope.launch {
                libraryStateHolder.currentStorageFilter.collect { filter ->
                    _playerUiState.update { it.copy(currentStorageFilter = filter) }
                }
            }
            viewModelScope.launch {
                userPreferencesRepository.hideLocalMediaFlow.collect { hide ->
                    _playerUiState.update { it.copy(hideLocalMedia = hide) }
                }
            }


            viewModelScope.launch {
                stablePlayerState
                    .map { it.isShuffleEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        // Until the session has told its state, the one shown can be out of date.
                        if (sessionShuffleEnabled != null && enabled != sessionShuffleEnabled) {
                            syncShuffleStateWithSession(enabled)
                        }
                    }
            }

            playlistDismissUndoStateHolder.observeUndoStateAgainstPlayback(
                scope = viewModelScope,
                currentSongIdFlow = stablePlayerState.map { it.currentSong?.id },
                getUiState = { _playerUiState.value },
                onHideDismissUndoBar = { hideDismissUndoBar() }
            )
        }
    }

    /** Whether the service already runs with a player, for example started by a widget or a car. */
    val isPlayerBuilt: Boolean
        get() = dualPlayerEngine.masterPlayerOrNull != null

    /**
     * Binds MusicService and follows its session from then on. The service builds the player on the
     * main thread, so a cold launch calls this once its first frame is drawn. Starting playback
     * connects by itself. Does nothing while connecting or connected.
     */
    fun connectToSession() {
        if (mediaControllerFuture?.isDone == false) return
        mediaController?.let { current ->
            if (current.isConnected) return
            mediaControllerPlaybackListener?.let(current::removeListener)
            mediaControllerPlaybackListener = null
            playbackStateHolder.clearMediaController(current)
            runCatching { current.release() }
            mediaController = null
            sessionShuffleEnabled = null
        }
        val future = mediaControllerFactory.create(context, sessionToken, mediaControllerListener)
        mediaControllerFuture = future
        future.addListener({
            if (mediaControllerFuture !== future) {
                // Replaced meanwhile, or this view model was cleared.
                MediaController.releaseFuture(future)
                return@addListener
            }
            try {
                val controller = future.get()
                mediaController = controller
                playbackStateHolder.setMediaController(controller)

                setupMediaControllerListeners()
                if (isStartingPlayback()) {
                    // The queue about to start brings its own shuffle state.
                    syncShuffleStateWithSession(playbackStateHolder.stablePlayerState.value.isShuffleEnabled)
                } else {
                    followSession(controller)
                }
                pendingPlaybackAction?.invoke()
                pendingPlaybackAction = null
            } catch (e: Exception) {
                _playerUiState.update { it.copy(isLoadingLibraryCategories = false) }
                Timber.tag("PlayerViewModel").e(e, "Error setting up MediaController")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun isStartingPlayback(): Boolean = pendingPlaybackAction != null ||
        directPlaybackJob?.isActive == true || fullQueuePlaybackJob?.isActive == true

    /**
     * Shows the state of a session that was there before this view model, once it has restored its
     * saved queue. Shuffle can have been changed from the widget or a car since the app was last
     * open, and playback can have been closed. A queue started here meanwhile wins.
     */
    private fun followSession(controller: MediaController) {
        val generationBefore = queueGeneration
        val answer = controller.sendCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_GET_SHUFFLE_STATE, Bundle()),
            Bundle()
        )
        answer.addListener({
            if (mediaController !== controller) return@addListener
            val result = answer.get()
            if (result.resultCode != SessionResult.RESULT_SUCCESS || queueGeneration != generationBefore) {
                syncShuffleStateWithSession(playbackStateHolder.stablePlayerState.value.isShuffleEnabled)
                return@addListener
            }
            val enabled = result.extras.getBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED)
            sessionShuffleEnabled = enabled
            playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = enabled) }
            if (dualPlayerEngine.masterPlayer.mediaItemCount == 0 && !isStartingPlayback()) {
                clearShownPlayback()
                _nothingRestored.value = true
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Empties the player once the session has nothing to play. */
    private fun clearShownPlayback() {
        collapsePlayerSheet()
        clearPreparingSongIfMatching()
        lyricsStateHolder.cancelLoading()
        playbackStateHolder.updateStablePlayerState {
            it.withPlayState(playing = false).copy(
                currentSong = null,
                lyrics = null,
                isLoadingLyrics = false,
                totalDuration = 0L
            )
        }
        playbackStateHolder.clearCurrentPositionHints()
        playbackStateHolder.setCurrentPosition(0L)
        resetPlaybackAudioMetadata()
    }

    private fun syncPlaybackStateOnForeground() {
        // The first connection waits for the first frame.
        if (mediaControllerFuture != null) connectToSession()
        val player = mediaController?.takeIf { it.isConnected } ?: dualPlayerEngine.masterPlayerOrNull
        if (player == null || player.mediaItemCount <= 0) return

        syncDisplayedMediaItemIfChanged(player)
        val reportedPosition = player.currentPosition.coerceAtLeast(0L)
        val resolvedDuration = playbackStateHolder.resolveDurationForPlaybackState(
            song = playbackStateHolder.stablePlayerState.value.currentSong,
            reportedDurationMs = player.duration,
            currentPositionMs = reportedPosition
        )
        playbackStateHolder.updateStablePlayerState {
            it.withPlayStateOf(player)
                .copy(totalDuration = if (resolvedDuration > 0L) resolvedDuration else it.totalDuration)
        }
        syncPlaybackPositionFromPlayer(player.currentMediaItem?.mediaId, reportedPosition)
        if (playbackStateHolder.shouldSampleLocalProgress(player)) {
            playbackStateHolder.ensureProgressUpdatesRunning()
        }
    }

    fun onMainActivityStart() {
        Trace.beginSection("PlayerViewModel.onMainActivityStart")
        try {
            isMainActivityStarted.value = true
            syncPlaybackStateOnForeground()
            if (areLyricsDue) loadLyricsForCurrentSong()
            preloadThemesAndInitialData()
            checkAndUpdateDailyMixIfNeeded()
        } finally {
            Trace.endSection()
        }
    }


    fun onMainActivityStop() {
        isMainActivityStarted.value = false
    }

    private fun checkAndUpdateDailyMixIfNeeded() {
        dailyMixStateHolder.checkAndUpdateIfNeeded()
    }

    private fun preloadThemesAndInitialData() {
        Trace.beginSection("PlayerViewModel.preloadThemesAndInitialData")
        try {
            viewModelScope.launch {
                _isInitialThemePreloadComplete.value = false
                if (!isSyncingStateFlow.value && !_isInitialDataLoaded.value) {
                    resetAndLoadInitialData("preloadThemesAndInitialData")
                }
                _isInitialThemePreloadComplete.value = true
            }
        } finally {
            Trace.endSection()
        }
    }

    private fun loadInitialLibraryDataParallel() {
        // Songs, Albums, and Artists tabs are served lazily by Room Paging 3.
        // Only refresh the Folders observer if the user has already opened the Folders tab.
        if (libraryStateHolder.isObservingFolders()) {
            libraryStateHolder.startObservingFolders()
        }
        _isInitialDataLoaded.value = true
    }

    private fun resetAndLoadInitialData(caller: String = "Unknown") {
        Trace.beginSection("PlayerViewModel.resetAndLoadInitialData")
        try {
            Timber.tag("PlayerViewModel").d("resetAndLoadInitialData called by $caller")
            loadInitialLibraryDataParallel()
            checkAndUpdateDailyMixIfNeeded()
        } finally {
            Trace.endSection()
        }
    }

    fun setStorageFilter(filter: com.pixel.player.data.model.StorageFilter) {
        libraryStateHolder.setStorageFilter(filter)
    }

    fun setPlaylistPickerStorageFilter(filter: com.pixel.player.data.model.StorageFilter) {
        _playlistPickerStorageFilter.value = filter
    }

    fun setHideLocalMedia(hide: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setHideLocalMedia(hide)
        }
    }

    fun toggleStorageFilter() {
        val state = _playerUiState.value
        setStorageFilter(state.currentStorageFilter.next(state.hideLocalMedia))
    }

    fun showAndPlaySong(
        song: Song,
        contextSongs: List<Song>,
        queueName: String = "Current Context",
        isVoluntaryPlay: Boolean = true,
        cancelPendingQueueBuild: Boolean = true,
        playlistId: String? = null,
        indexInQueue: Int? = null,
        source: PlaybackQueueSource? = null,
        startUnshuffled: Boolean = false
    ) {
        if (cancelPendingQueueBuild) {
            cancelPendingFullQueuePlayback()
        }
        val pick = ++songPickCount
        val playbackContext =
            if (contextSongs.any { it.id == song.id }) contextSongs else listOf(song)
        val controller = mediaController?.takeIf { it.isConnected }
        val currentQueue = _playerUiState.value.currentPlaybackQueue
        val songIndexInQueue = indexInQueue ?: currentQueue.indexOfFirst { it.id == song.id }
        val isInCurrentQueue = songIndexInQueue != -1 && currentQueue.matchesSongOrder(playbackContext)
        // A player holding fewer songs than the queue shown only counts while the rest is on its way.
        val reusableTargetIndex = controller
            ?.takeIf {
                isInCurrentQueue &&
                    (indexInQueue != null || isLoadedQueueCurrentFor(song.id)) &&
                    (it.mediaItemCount >= currentQueue.size || queueStateHolder.isQueueIncomplete)
            }
            ?.resolveReusablePlaybackTargetIndex(
                songIndexInQueue = songIndexInQueue,
                songId = song.id,
                isExplicitQueueTarget = indexInQueue != null
            )

        if (isVoluntaryPlay) incrementSongScore(song)
        if (controller != null && reusableTargetIndex != null) {
            cancelPendingDirectPlaybackBuild()
            playLoadedControllerItem(controller, reusableTargetIndex)
            if (isVoluntaryPlay && playlistId != null && queueName != "None") {
                appShortcutManager.updateLastPlaylistShortcut(playlistId, queueName)
            }
        } else if (controller != null && isInCurrentQueue && indexInQueue != null) {
            // Picked from the queue before the player holds all of it. Starting the queue again
            // would turn shuffle off and forget where the songs came from.
            editQueue { playing ->
                if (pick != songPickCount) return@editQueue
                val index = playing.resolveReusablePlaybackTargetIndex(indexInQueue, song.id, isExplicitQueueTarget = true)
                    ?: (0 until playing.mediaItemCount).firstOrNull { playing.getMediaItemAt(it).mediaId == song.id }
                if (index != null) {
                    playLoadedControllerItem(playing, index)
                } else {
                    playSongs(playbackContext, song, queueName, playlistId, source = source)
                }
            }
        } else {
            playSongs(
                playbackContext,
                song,
                queueName,
                playlistId,
                source = source,
                startUnshuffled = startUnshuffled
            )
        }
    }

    fun showAndPlaySong(song: Song) {
        Timber.tag("ShuffleDebug").d("showAndPlaySong (single song overload) called for '${song.title}'")
        showAndPlaySong(song, listOf(song), context.getString(R.string.tab_library))
    }

    /**
     * Plays the library song [songId] from [startPositionMs], in the current queue when it is the
     * playing song. The player is left alone when the library doesn't have the song any more.
     */
    fun playSongAtPosition(songId: String, startPositionMs: Long) {
        songPickCount++
        val controller = mediaController
        if (controller != null && controller.currentMediaItem?.mediaId == songId) {
            playbackStateHolder.seekTo(startPositionMs)
            prepareAndPlay(controller)
            _sheetState.value = PlayerSheetState.EXPANDED
            return
        }
        loadThenPlay(load = { musicRepository.getSong(songId).first() }) { song ->
            if (song == null) {
                sendToast(context.getString(R.string.audio_bookmarks_file_not_found))
            } else {
                playSongs(listOf(song), song, startPositionMs = startPositionMs)
                _sheetState.value = PlayerSheetState.EXPANDED
            }
        }
    }

    /** Plays the loaded queue, from the place it was moved to while it was not prepared. */
    private fun prepareAndPlay(controller: MediaController) {
        if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
            playbackStateHolder.applyPendingIdleSeekBeforePrepare(controller)
            controller.prepare()
        }
        controller.play()
    }

    private fun List<Song>.matchesSongOrder(contextSongs: List<Song>): Boolean {
        if (this === contextSongs) return true
        if (size != contextSongs.size) return false
        return indices.all { this[it].id == contextSongs[it].id }
    }

    private fun MediaController.resolveReusablePlaybackTargetIndex(
        songIndexInQueue: Int,
        songId: String,
        isExplicitQueueTarget: Boolean = false
    ): Int? {
        if (!isExplicitQueueTarget) {
            currentMediaItem?.takeIf { it.mediaId == songId }?.let {
                return currentMediaItemIndex.takeIf { index -> index != C.INDEX_UNSET } ?: 0
            }
        }

        if (songIndexInQueue !in 0 until mediaItemCount) return null

        val mediaIdAtTarget = runCatching { getMediaItemAt(songIndexInQueue).mediaId }.getOrNull()
        return songIndexInQueue.takeIf { mediaIdAtTarget == songId }
    }

    private fun playLoadedControllerItem(controller: MediaController, targetIndex: Int) {
        val shouldSeekToStart =
            controller.currentMediaItemIndex != targetIndex ||
                controller.playbackState == Player.STATE_ENDED

        if (shouldSeekToStart) {
            controller.seekTo(targetIndex, 0L)
        }
        if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
            controller.prepare()
        }
        controller.play()
    }

    private fun Song.requiresHydration(): Boolean {
        return contentUriString.isBlank()
    }

    private suspend fun hydrateSongsIfNeeded(songs: List<Song>): List<Song> {
        if (songs.isEmpty() || songs.none { it.requiresHydration() }) return songs
        val hydratedSongs = getSongsByIdsChunked(songs.map { it.id })
        if (hydratedSongs.isEmpty()) return songs
        val hydratedById = hydratedSongs.associateBy { it.id }
        return songs.mapNotNull { original ->
            hydratedById[original.id] ?: original.takeIf { !original.requiresHydration() }
        }
    }

    fun playAlbum(album: Album) {
        Timber.tag("ShuffleDebug").d("playAlbum called for album: ${album.title}")
        loadThenPlay(
            load = {
                withContext(dispatchers.io) {
                    sortSongsForAlbumSelection(musicRepository.getSongsForAlbum(album.id).first())
                }
            },
            onFailure = { Timber.tag("PlayerViewModel").e(it, "Error playing album ${album.title}") }
        ) { songs ->
            if (songs.isNotEmpty()) {
                playSongs(
                    songs,
                    songs.first(),
                    album.title,
                    null,
                    source = PlaybackQueueSource.Album(album.id)
                )
            } else {
                Timber.tag("PlayerViewModel").w("Album '${album.title}' has no playable songs.")
            }
        }
    }

    fun playArtist(artist: Artist) {
        Timber.tag("ShuffleDebug").d("playArtist called for artist: ${artist.name}")
        loadThenPlay(
            load = {
                withContext(dispatchers.io) { musicRepository.getSongsForArtist(artist.id).first() }
            },
            onFailure = { Timber.tag("PlayerViewModel").e(it, "Error playing artist ${artist.name}") }
        ) { songs ->
            if (songs.isNotEmpty()) {
                playSongs(
                    songs,
                    songs.first(),
                    artist.name,
                    null,
                    source = PlaybackQueueSource.Artist(artist.id)
                )
            } else {
                Timber.tag("PlayerViewModel").w("Artist '${artist.name}' has no playable songs.")
            }
        }
    }

    /** Takes the copy of [songId] at or nearest to [queueIndex] out of the queue; see [QueueUndoStateHolder]. */
    fun removeSongFromQueue(songId: String, queueIndex: Int?) {
        editQueue { controller ->
            queueUndoStateHolder.removeSongFromQueue(
                scope = viewModelScope,
                mediaController = controller,
                songId = songId,
                queueIndex = queueIndex,
                getUiState = { _playerUiState.value },
                updateUiState = { mutation -> _playerUiState.update(mutation) }
            )
        }
    }

    fun undoRemoveSongFromQueue() {
        editQueue { controller ->
            queueUndoStateHolder.undoRemoveSongFromQueue(
                mediaController = controller,
                getUiState = { _playerUiState.value },
                updateUiState = { mutation -> _playerUiState.update(mutation) }
            )
        }
    }

    fun hideQueueItemUndoBar() {
        queueUndoStateHolder.hideQueueItemUndoBar { mutation ->
            _playerUiState.update(mutation)
        }
    }

    /**
     * Moves an entry of the queue as it is shown now, among those after the playing one. Like every
     * edit it can have to wait (see [editQueue]); the result tells whether the move was made.
     */
    fun reorderQueueItem(fromIndex: Int, toIndex: Int): Deferred<Boolean> {
        val isMoved = CompletableDeferred<Boolean>()
        val shownQueue = _playerUiState.value.currentPlaybackQueue
        val movedId = shownQueue.getOrNull(fromIndex)?.id
        val targetId = shownQueue.getOrNull(toIndex)?.id
        editQueue { controller ->
            if (movedId != null && targetId != null &&
                controller.moveUpcomingItem(fromIndex, movedId, toIndex, targetId)
            ) {
                _playerUiState.update { state ->
                    val updatedQueue = state.currentPlaybackQueue.moveSong(fromIndex, toIndex)
                    if (updatedQueue === state.currentPlaybackQueue) {
                        state
                    } else {
                        state.copy(currentPlaybackQueue = updatedQueue)
                    }
                }
                isMoved.complete(true)
            }
        }.invokeOnCompletion { isMoved.complete(false) }
        return isMoved
    }

    fun togglePlayerSheetState() {
        _sheetState.value = if (_sheetState.value == PlayerSheetState.COLLAPSED) {
            PlayerSheetState.EXPANDED
        } else {
            PlayerSheetState.COLLAPSED
        }
    }

    fun expandPlayerSheet() {
        _sheetState.value = PlayerSheetState.EXPANDED
    }

    /** Closes the full player, and keeps one that is still waiting for its song from opening. */
    fun collapsePlayerSheet() {
        _sheetState.value = PlayerSheetState.COLLAPSED
        cancelFullPlayerRequest()
    }

    internal suspend fun resolveIndexedAlbumId(albumId: Long, songId: String?): Long {
        if (songId == null || (songId.toLongOrNull() ?: 0L) <= 0L) return albumId
        return musicRepository.getSongsByIdsOnce(listOf(songId)).firstOrNull()?.albumId ?: albumId
    }

    fun triggerAlbumNavigationFromPlayer(albumId: Long, songId: String? = null) {
        if (albumId == -1L) {
            Timber.tag("AlbumDebug").d("triggerAlbumNavigationFromPlayer ignored invalid albumId=$albumId")
            return
        }

        val existingJob = albumNavigationJob
        if (existingJob != null && existingJob.isActive) {
            Timber.tag("AlbumDebug").d("triggerAlbumNavigationFromPlayer ignored; navigation already in progress for albumId=$albumId")
            return
        }

        albumNavigationJob?.cancel()
        albumNavigationJob = viewModelScope.launch {
            val indexedAlbumId = resolveIndexedAlbumId(albumId, songId)
            if (indexedAlbumId == -1L) return@launch
            val currentSong = playbackStateHolder.stablePlayerState.value.currentSong
            Timber.tag("AlbumDebug").d(
                "triggerAlbumNavigationFromPlayer: albumId=$indexedAlbumId, songId=${currentSong?.id}, title=${currentSong?.title}"
            )
            collapsePlayerSheet()

            withTimeoutOrNull(900) {
                awaitSheetState(PlayerSheetState.COLLAPSED)
                awaitPlayerCollapse()
            }

            _albumNavigationRequests.emit(indexedAlbumId)
        }
    }

    fun triggerArtistNavigationFromPlayer(artistId: Long) {
        if (artistId == 0L) {
            Timber.tag("ArtistDebug").d("triggerArtistNavigationFromPlayer ignored invalid artistId=$artistId")
            return
        }

        val existingJob = artistNavigationJob
        if (existingJob != null && existingJob.isActive) {
            Timber.tag("ArtistDebug").d("triggerArtistNavigationFromPlayer ignored; navigation already in progress for artistId=$artistId")
            return
        }

        artistNavigationJob?.cancel()
        artistNavigationJob = viewModelScope.launch {
            var resolvedId = artistId
            val currentSong = playbackStateHolder.stablePlayerState.value.currentSong
            
            if (resolvedId == -1L && currentSong != null) {
                val idFromName = musicRepository.getArtistIdByName(currentSong.artist)
                if (idFromName != null) {
                    resolvedId = idFromName
                }
            }

            if (resolvedId == 0L || resolvedId == -1L) {
                Timber.tag("ArtistDebug").d("triggerArtistNavigationFromPlayer: could not resolve artistId for name=${currentSong?.artist}")
                return@launch
            }

            Timber.tag("ArtistDebug").d(
                "triggerArtistNavigationFromPlayer: artistId=$resolvedId, songId=${currentSong?.id}, title=${currentSong?.title}"
            )
            collapsePlayerSheet()

            withTimeoutOrNull(900) {
                awaitSheetState(PlayerSheetState.COLLAPSED)
                awaitPlayerCollapse()
            }

            _artistNavigationRequests.emit(resolvedId)
        }
    }

    suspend fun awaitSheetState(target: PlayerSheetState) {
        sheetState.first { it == target }
    }

    suspend fun awaitPlayerCollapse(threshold: Float = 0.1f, timeoutMillis: Long = 800L) {
        withTimeoutOrNull(timeoutMillis) {
            snapshotFlow { playerContentExpansionFraction.value }
                .first { it <= threshold }
        }
    }

    private fun resolveSongFromMediaItem(
        mediaItem: MediaItem,
        allSongsById: Map<String, Song>? = null
    ): Song? {
        val resolvedSong =
            allSongsById?.get(mediaItem.mediaId)
                ?: libraryStateHolder.lookupCachedSong(mediaItem.mediaId)
                ?: _playerUiState.value.currentPlaybackQueue.find { it.id == mediaItem.mediaId }
                ?: mediaMapper.resolveSongFromMediaItem(mediaItem)

        return resolvedSong?.let { normalizeArtworkForResolvedSong(it, mediaItem) }
    }

    private fun normalizeArtworkForResolvedSong(song: Song, mediaItem: MediaItem): Song {
        val metadataArtwork =
            mediaItem.mediaMetadata.artworkUri?.toString()?.takeIf { it.isNotBlank() }
                ?: mediaItem.mediaMetadata.extras
                    ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
                    ?.takeIf { it.isNotBlank() }

        return song.withQueueItemArtwork(
            metadataArtwork?.let { SharedArtworkContentProvider.toInternalArtworkUri(it, context.packageName) }
        )
    }

    private var lastQueueUpdateRequestId = 0L
    private var lastQueueSignature: QueueTimelineSignature? = null
    private var lastQueueUpdateJob: Job? = null

    private fun updateCurrentPlaybackQueueFromPlayer(playerCtrl: MediaController?) {
        val currentMediaController = playerCtrl ?: mediaController ?: return
        val requestId = ++lastQueueUpdateRequestId
        lastQueueUpdateJob?.cancel()
        lastQueueUpdateJob = viewModelScope.launch {
            delay(100)

            // Playback publishes the full queue before attaching the rest of it to the player
            // in batches. Reading the timeline before that finishes would truncate the queue.
            // A long queue that is being shuffled goes in the same way.
            queueStateHolder.awaitRestoredQueue()
            stablePlayerState.first { !it.isShuffleTransitionInProgress }
            if (requestId != lastQueueUpdateRequestId) return@launch

            // A timeline never changes, so a long one can be read off the main thread.
            val timeline = currentMediaController.currentTimeline
            val (mediaItems, signature) = withContext(dispatchers.default) {
                val window = Timeline.Window()
                val items = List(timeline.windowCount) { timeline.getWindow(it, window).mediaItem }
                items to queueSignatureOf(items)
            }
            if (requestId != lastQueueUpdateRequestId) return@launch
            if (signature == lastQueueSignature) return@launch

            val queue = withContext(dispatchers.default) {
                val songsById = songsOfQueue(mediaItems)
                mediaItems.mapNotNull { resolveSongFromMediaItem(it, songsById) }.toPlaybackQueue()
            }
            if (requestId != lastQueueUpdateRequestId) return@launch

            lastQueueSignature = signature
            _playerUiState.update { it.copy(currentPlaybackQueue = queue) }
        }
    }

    private fun queueSignatureOf(mediaItems: List<MediaItem>) = QueueTimelineSignature(
        count = mediaItems.size,
        orderHash = mediaItems.fold(1125899906842597L) { hash, item -> hash * 31 + item.mediaId.hashCode() },
        firstMediaId = mediaItems.firstOrNull()?.mediaId,
        lastMediaId = mediaItems.lastOrNull()?.mediaId
    )

    /** The songs of [mediaItems] by id; library songs that are not at hand are read from the database. */
    private suspend fun songsOfQueue(mediaItems: List<MediaItem>): Map<String, Song> {
        val songsById = HashMap(libraryStateHolder.snapshotCachedSongsById())
        _playerUiState.value.currentPlaybackQueue.forEach { songsById.putIfAbsent(it.id, it) }
        val missingIds = mediaItems.mapNotNullTo(LinkedHashSet<String>()) { item ->
            item.mediaId.takeIf { it !in songsById && it.toLongOrNull() != null }
        }
        if (missingIds.isNotEmpty()) {
            val songs = runCatching { getSongsByIdsChunked(missingIds.toList()) }.getOrDefault(emptyList())
            libraryStateHolder.cacheSongs(songs)
            songs.associateByTo(songsById) { it.id }
        }
        return songsById
    }

    private fun resetPlaybackAudioMetadata() {
        metadataProbeJob?.cancel()
        metadataProbeJob = null
        metadataProbeMediaId = null
        playbackAudioMetadataResolver.reset()
        _playbackAudioMetadata.value = PlaybackAudioMetadata()
    }

    private fun preparePlaybackAudioMetadataForMedia(mediaId: String?) {
        // Queue-only changes (shuffle/unshuffle, reordering, repeat toggles) re-announce
        // the same media id while the same track keeps playing. No tracks-changed event
        // follows, so wiping here would blank the player file info until the next real
        // transition. Keep the already-resolved format info instead.
        if (mediaId != null && _playbackAudioMetadata.value.mediaId == mediaId) return
        metadataProbeJob?.cancel()
        metadataProbeJob = null
        metadataProbeMediaId = null
        _playbackAudioMetadata.value = PlaybackAudioMetadata(mediaId = mediaId)
    }

    /**
     * [tracksReported] marks [tracks] as reported for the current item (tracks-changed event or a
     * fresh controller snapshot). Other refreshes only reuse tracks already reported for that item.
     */
    private fun refreshPlaybackAudioMetadata(
        player: Player,
        tracks: Tracks = player.currentTracks,
        tracksReported: Boolean = false
    ) {
        runCatching {
            val mediaId = player.currentMediaItem?.mediaId
            if (mediaId == null) {
                resetPlaybackAudioMetadata()
                return@runCatching
            }
            if (tracksReported) playbackAudioMetadataResolver.onTracksReported(mediaId)

            val metadata = playbackAudioMetadataResolver.resolve(
                mediaId = mediaId,
                tracks = tracks,
                current = _playbackAudioMetadata.value
            )
            _playbackAudioMetadata.value = metadata
            maybeProbeMissingPlaybackAudioMetadata(player, metadata)
        }.onFailure { throwable ->
            Timber.w(throwable, "Failed to refresh playback audio metadata")
        }
    }

    private fun maybeProbeMissingPlaybackAudioMetadata(
        player: Player,
        metadata: PlaybackAudioMetadata
    ) {
        val shouldProbe = metadata.mimeType.isNullOrBlank() || metadata.bitrate == null || metadata.sampleRate == null
        if (!shouldProbe) return

        val mediaItem = player.currentMediaItem ?: return
        val mediaId = mediaItem.mediaId
        // Probing a live stream would open a second, endless connection to the station.
        if (RadioStationMedia.isStation(mediaId)) return
        val uri = mediaItem.localConfiguration?.uri ?: return

        if (metadataProbeMediaId == mediaId && metadataProbeJob?.isActive == true) return

        metadataProbeJob?.cancel()
        metadataProbeMediaId = mediaId
        metadataProbeJob = viewModelScope.launch(dispatchers.io) {
            val probedMetadata = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val mimeType = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                        ?.takeIf { it.isNotBlank() }
                        ?: context.contentResolver.getType(uri)
                    val bitrate = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()
                        ?.takeIf { it > 0 }
                    val sampleRate = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                            ?.toIntOrNull()
                            ?.takeIf { it > 0 }
                    } else null
                    PlaybackAudioMetadata(
                        mediaId = mediaId,
                        mimeType = mimeType,
                        bitrate = bitrate,
                        sampleRate = sampleRate
                    )
                } finally {
                    retriever.release()
                }
            }.getOrNull() ?: return@launch

            _playbackAudioMetadata.update { current ->
                val isSameMediaItem = current.mediaId == mediaId
                if (!isSameMediaItem) return@update current
                current.copy(
                    mimeType = current.mimeType ?: probedMetadata.mimeType,
                    bitrate = current.bitrate ?: probedMetadata.bitrate,
                    sampleRate = current.sampleRate ?: probedMetadata.sampleRate
                )
            }
        }
    }

    private fun syncPlaybackPositionFromPlayer(
        mediaId: String?,
        reportedPositionMs: Long
    ): Long {
        playbackStateHolder.syncCurrentPositionFromPlayer(mediaId, reportedPositionMs)
        return playbackStateHolder.currentPosition.value
    }

    private fun syncDisplayedMediaItemIfChanged(player: Player) {

        val mediaItem = player.currentMediaItem ?: return
        val currentSongId = playbackStateHolder.stablePlayerState.value.currentSong?.id
        val currentIndex = playbackStateHolder.stablePlayerState.value.currentMediaItemIndex
        val expectedIndex = player.currentMediaItemIndex
        if (currentSongId == mediaItem.mediaId) {
            // Songs added or removed before the playing one move it. It has not started again.
            if (currentIndex != expectedIndex) {
                playbackStateHolder.updateStablePlayerState { it.copy(currentMediaItemIndex = expectedIndex) }
            }
            return
        }

        playbackStateHolder.onPlaybackOccurrenceTransition(mediaItem.mediaId)
        preparePlaybackAudioMetadataForMedia(mediaItem.mediaId)
        transitionSchedulerJob?.cancel()
        lyricsStateHolder.cancelLoading()
        resetLyricsSearchState()

        val song = resolveSongFromMediaItem(mediaItem)
        val currentPosition = player.currentPosition.coerceAtLeast(0L)
        val resolvedDuration = if (song != null) {
            playbackStateHolder.resolveDurationForPlaybackState(
                song = song,
                reportedDurationMs = player.duration,
                currentPositionMs = currentPosition
            )
        } else {
            0L
        }

        playbackStateHolder.updateStablePlayerState {
            it.copy(
                currentSong = song,
                currentMediaItemIndex = expectedIndex,
                totalDuration = resolvedDuration,
                lyrics = null,
                isLoadingLyrics = song != null
            ).withPlayStateOf(player)
        }
        syncPlaybackPositionFromPlayer(mediaItem.mediaId, currentPosition)
        if (playbackStateHolder.shouldSampleLocalProgress(player)) {
            playbackStateHolder.ensureProgressUpdatesRunning()
        }

        if (song != null) loadLyricsForCurrentSong()
    }

    /**
     * A live station keeps its media id while the stream announces new songs; MusicService puts
     * the announced title and artist on the station's item, and the player shows them here.
     */
    private fun syncRadioNowPlaying(player: Player) {
        val mediaItem = player.currentMediaItem ?: return
        if (!RadioStationMedia.isStation(mediaItem.mediaId)) return
        val title = mediaItem.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return
        val artist = mediaItem.mediaMetadata.artist?.toString().orEmpty()
        playbackStateHolder.updateStablePlayerState { state ->
            val song = state.currentSong?.takeIf { it.id == mediaItem.mediaId } ?: return@updateStablePlayerState state
            val updated = RadioStationMedia.withNowPlaying(song, title, artist)
            if (updated === song) state else state.copy(currentSong = updated)
        }
    }

    /**
     * Shows whether [player] plays. A song can already be shown as playing while it loads; the
     * player decides once it has loaded, was paused or has failed. An error the engine recovers
     * from by itself changes nothing.
     */
    private fun syncPlayState(player: Player) {
        if (player.playerError?.let(dualPlayerEngine::isRecoveringFrom) == true) return
        val isLoading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        playbackStateHolder.updateStablePlayerState {
            val synced = it.withPlayStateOf(player)
            if (isLoading) synced.copy(isPlaying = it.isPlaying) else synced
        }
    }

    private fun setupMediaControllerListeners(): Unit = traceSection("PlayerViewModel.setupMediaControllerListeners") {
        val playerCtrl = mediaController ?: return
        playbackStateHolder.updateStablePlayerState {
            it.withPlayStateOf(playerCtrl).copy(repeatMode = playerCtrl.repeatMode)
        }
        preparePlaybackAudioMetadataForMedia(playerCtrl.currentMediaItem?.mediaId)
        refreshPlaybackAudioMetadata(playerCtrl, tracksReported = true)

        updateCurrentPlaybackQueueFromPlayer(playerCtrl)

        playerCtrl.currentMediaItem?.let { mediaItem ->
            playbackStateHolder.ensureCurrentPlaybackOccurrence(mediaItem.mediaId)
            val song = resolveSongFromMediaItem(mediaItem)

            if (song != null) {
                val initialPosition = playerCtrl.currentPosition.coerceAtLeast(0L)
                val resolvedDuration = playbackStateHolder.resolveDurationForPlaybackState(
                    song = song,
                    reportedDurationMs = playerCtrl.duration,
                    currentPositionMs = initialPosition
                )
                playbackStateHolder.updateStablePlayerState {
                    it.copy(
                        currentSong = song,
                        totalDuration = resolvedDuration
                    )
                }
                syncPlaybackPositionFromPlayer(mediaItem.mediaId, initialPosition)
                loadLyricsForCurrentSong()
                if (playbackStateHolder.shouldSampleLocalProgress(playerCtrl)) {
                    playbackStateHolder.ensureProgressUpdatesRunning()
                }
            } else {
                playbackStateHolder.updateStablePlayerState {
                    it.withPlayState(playing = false).copy(currentSong = null)
                }
                playbackStateHolder.clearCurrentPositionHints()
                playbackStateHolder.setCurrentPosition(0L)
                resetPlaybackAudioMetadata()
            }
        }

        mediaControllerPlaybackListener?.let(playerCtrl::removeListener)
        mediaControllerPlaybackListener = object : Player.Listener {
            /** Whether the events delivered together start a song: with a jump, or in an empty player. */
            private var isSongStarting = false
            private var hasQueue = playerCtrl.currentTimeline.windowCount > 0

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                isSongStarting = true
            }

            override fun onEvents(player: Player, events: Player.Events) {
                isSongStarting = false
            }

            /**
             * MediaController also reports a transition, with the reason of the last real one, when
             * only the metadata of the playing item changed: a new cover, or a station's next track.
             */
            private fun isSameSongPlayingOn(mediaItem: MediaItem?): Boolean {
                val shown = playbackStateHolder.stablePlayerState.value
                return !isSongStarting &&
                    !dualPlayerEngine.isTransitionRunning() &&
                    mediaItem != null &&
                    mediaItem.mediaId == shown.currentSong?.id &&
                    playerCtrl.currentMediaItemIndex == shown.currentMediaItemIndex
            }

            override fun onPlayerError(error: PlaybackException) {
                // A decoder fallback retries the same item, so nothing is skipped.
                if (dualPlayerEngine.isRecoveringFrom(error)) return
                // The service tells the user, and goes on with the next song if there is one.
                syncPlayState(playerCtrl)
                clearPreparingSongIfMatching(playerCtrl.currentMediaItem?.mediaId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncPlayState(playerCtrl)
                playbackStateHolder.updateStablePlayerState { it.copy(isPlaying = isPlaying) }
                if (playbackStateHolder.shouldSampleLocalProgress(playerCtrl)) {
                    if (isPlaying) {
                        clearPreparingSongIfMatching(playerCtrl.currentMediaItem?.mediaId)
                    }
                    startProgressUpdates()
                } else {
                    stopProgressUpdates()
                    val pausedPosition = playerCtrl.currentPosition.coerceAtLeast(0L)
                    syncPlaybackPositionFromPlayer(playerCtrl.currentMediaItem?.mediaId, pausedPosition)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                syncPlayState(playerCtrl)
                if (
                    playWhenReady &&
                    playerCtrl.playbackState != Player.STATE_IDLE &&
                    playerCtrl.playbackState != Player.STATE_ENDED
                ) {
                    startProgressUpdates()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (isSameSongPlayingOn(mediaItem)) return
                playbackStateHolder.onPlaybackOccurrenceTransition(mediaItem?.mediaId)
                // An automatic move to the first entry means a repeat-all queue started over. A
                // crossfade gets there by swapping players, which Media3 reports as a repeat.
                val isAutomatic = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && dualPlayerEngine.isTransitionRunning())
                if (
                    isAutomatic &&
                    playerCtrl.repeatMode == Player.REPEAT_MODE_ALL &&
                    playerCtrl.currentMediaItemIndex == 0
                ) {
                    reshuffleForRepeat(mediaItem?.mediaId)
                }
                preparePlaybackAudioMetadataForMedia(mediaItem?.mediaId)
                transitionSchedulerJob?.cancel()
                lyricsStateHolder.cancelLoading()
                transitionSchedulerJob = viewModelScope.launch {
                    mediaItem?.let { transitionedItem ->
                        val song = resolveSongFromMediaItem(transitionedItem)
                        
                        val resolvedDuration = if (song != null) {
                            playbackStateHolder.resolveDurationForPlaybackState(
                                song = song,
                                reportedDurationMs = playerCtrl.duration,
                                currentPositionMs = playerCtrl.currentPosition.coerceAtLeast(0L)
                            )
                        } else {
                            0L
                        }
                        resetLyricsSearchState()
                        playbackStateHolder.updateStablePlayerState {
                            it.copy(
                                currentSong = song,
                                currentMediaItemIndex = playerCtrl.currentMediaItemIndex,
                                totalDuration = resolvedDuration,
                                lyrics = null,
                                isLoadingLyrics = song != null,
                                playWhenReady = playerCtrl.playWhenReady
                            )
                        }
                        val transitionPosition = syncPlaybackPositionFromPlayer(
                            transitionedItem.mediaId,
                            playerCtrl.currentPosition.coerceAtLeast(0L)
                        )

                        if (song != null) loadLyricsForCurrentSong()
                    } ?: run {
                        // An open player would open again by itself with the next song.
                        if (playerCtrl.mediaItemCount == 0) collapsePlayerSheet()
                        lyricsStateHolder.cancelLoading()
                        playbackStateHolder.updateStablePlayerState {
                            it.withPlayState(playing = false).copy(
                                currentSong = null,
                                lyrics = null,
                                isLoadingLyrics = false,
                                totalDuration = 0L
                            )
                        }
                        playbackStateHolder.clearCurrentPositionHints()
                        resetPlaybackAudioMetadata()
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshPlaybackAudioMetadata(playerCtrl)
                syncDisplayedMediaItemIfChanged(playerCtrl)
                syncPlayState(playerCtrl)

                bufferingDebounceJob?.cancel()
                if (playbackState == Player.STATE_BUFFERING) {
                    bufferingDebounceJob = viewModelScope.launch {
                        delay(500)
                        playbackStateHolder.updateStablePlayerState { state ->
                            state.copy(isBuffering = true)
                        }
                    }
                } else {
                    playbackStateHolder.updateStablePlayerState { state ->
                        state.copy(isBuffering = false)
                    }
                }

                if (playbackState == Player.STATE_READY) {
                    clearPreparingSongIfMatching(playerCtrl.currentMediaItem?.mediaId)
                    val appliedPendingSeek = playbackStateHolder.consumePendingIdleSeekIfNeeded(playerCtrl)
                    val readyPosition = if (appliedPendingSeek) {
                        playbackStateHolder.currentPosition.value
                    } else {
                        playerCtrl.currentPosition.coerceAtLeast(0L)
                    }
                    val resolvedDuration = playbackStateHolder.resolveDurationForPlaybackState(
                        song = playbackStateHolder.stablePlayerState.value.currentSong,
                        reportedDurationMs = playerCtrl.duration,
                        currentPositionMs = readyPosition
                    )
                    if (!appliedPendingSeek) {
                        syncPlaybackPositionFromPlayer(playerCtrl.currentMediaItem?.mediaId, readyPosition)
                    }
                    playbackStateHolder.updateStablePlayerState { it.copy(totalDuration = resolvedDuration) }
                    if (playbackStateHolder.shouldSampleLocalProgress(playerCtrl)) startProgressUpdates()
                }
                if (playbackState == Player.STATE_IDLE && playerCtrl.mediaItemCount == 0) {
                    clearShownPlayback()
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                refreshPlaybackAudioMetadata(playerCtrl, tracks, tracksReported = true)
            }
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                syncDisplayedMediaItemIfChanged(playerCtrl)
                syncRadioNowPlaying(playerCtrl)
            }
            override fun onRepeatModeChanged(repeatMode: Int) {
                playbackStateHolder.updateStablePlayerState { it.copy(repeatMode = repeatMode) }
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                // The first song of an empty player starts without a jump.
                val hadQueue = hasQueue
                hasQueue = timeline.windowCount > 0
                if (hasQueue && !hadQueue) isSongStarting = true
                syncDisplayedMediaItemIfChanged(playerCtrl)
                if (dualPlayerEngine.isTransitionRunning()) {
                    // Nothing changes the timeline again once the crossfade is over, so an edit
                    // made during it has to reach the queue now.
                    if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                        updateCurrentPlaybackQueueFromPlayer(mediaController)
                    }
                    return
                }

                transitionSchedulerJob?.cancel()
                
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED ||
                    reason == Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE) {
                    updateCurrentPlaybackQueueFromPlayer(mediaController)
                    dualPlayerEngine.triggerAdjacentPreResolution()
                }
            }
        }
        playerCtrl.addListener(checkNotNull(mediaControllerPlaybackListener))
    }


    val searchContinuousPlayback: StateFlow<Boolean> = userPreferencesRepository.searchContinuousPlaybackFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setSearchContinuousPlayback(enabled: Boolean) {
        viewModelScope.launch { userPreferencesRepository.setSearchContinuousPlayback(enabled) }
    }

    /**
     * Plays a search result. With continuous search playback on, the results are followed by
     * the rest of the library, each song once; otherwise only the results are queued.
     */
    fun showAndPlaySearchSong(song: Song, results: List<Song>, queueName: String) {
        playSongs(results, song, queueName, searchPlayback = true)
    }

    /**
     * Plays [songsToPlay] from [startSong]. With persistent shuffle on, shuffle stays as it is for
     * the new queue. [startUnshuffled] turns it off, for a Play button next to a Shuffle button.
     * Without [mixWithLibrary] the whole-library shuffle mode only mixes the songs themselves, as
     * for a radio, which goes on with songs of its own. A long song without [startPositionMs] may
     * continue where it was left, see LongAudioResumeController.
     */
    fun playSongs(
        songsToPlay: List<Song>,
        startSong: Song,
        queueName: String = "None",
        playlistId: String? = null,
        searchPlayback: Boolean = false,
        source: PlaybackQueueSource? = null,
        startPositionMs: Long? = null,
        startUnshuffled: Boolean = false,
        mixWithLibrary: Boolean = true,
        /** Where [startSong] is in [songsToPlay], for a list that can hold it more than once. */
        startIndex: Int? = null
    ) {
        if (songsToPlay.isEmpty()) {
            sendToast(context.getString(R.string.no_valid_songs))
            return
        }
        startPlayback { requestToken ->
            val continueIntoLibrary = searchPlayback &&
                userPreferencesRepository.searchContinuousPlaybackFlow.first()
            throwIfDirectPlaybackRequestIsStale(requestToken)
            if (searchPlayback && !continueIntoLibrary) {
                // Without continuation a search plays like any other list, reusing the loaded
                // queue when it already holds the results.
                showAndPlaySong(startSong, songsToPlay, queueName)
                return@startPlayback
            }
            if (searchPlayback) {
                incrementSongScore(startSong)
            }

            val searchSongs = hydrateSongsIfNeeded(songsToPlay)
            throwIfDirectPlaybackRequestIsStale(requestToken)
            val validSongs = if (continueIntoLibrary && searchSongs.isNotEmpty()) {
                val library = try {
                    val state = playerUiState.value
                    val sortedIds = musicRepository.getSongIdsSorted(
                        state.currentSongSortOption,
                        currentEffectiveLibraryStorageFilter(state)
                    )
                    val libraryBudget = (QueueStateHolder.SHUFFLE_ALL_SONG_LIMIT - searchSongs.size).coerceAtLeast(0)
                    val boundedIds = if (sortedIds.size > libraryBudget) {
                        sortedIds.take(libraryBudget)
                    } else {
                        sortedIds
                    }
                    throwIfDirectPlaybackRequestIsStale(requestToken)
                    resolvePlaybackQueueFromSortedIds(boundedIds)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Timber.e(error, "Failed to load the library to continue search playback")
                    sendToast(context.getString(R.string.search_continuous_playback_unavailable))
                    emptyList()
                }
                throwIfDirectPlaybackRequestIsStale(requestToken)
                withContext(dispatchers.default) { SearchPlaybackQueue.build(searchSongs, library) }
            } else {
                searchSongs
            }

            if (validSongs.isEmpty()) {
                _toastEvents.emit(context.getString(R.string.no_valid_songs))
                return@startPlayback
            }

            val validStartSong =
                validSongs.firstOrNull { it.id == startSong.id } ?: validSongs.first()

            // A continued search plays its results before the library, so it is never shuffled.
            val keepsShuffle = keepsShuffleForNewQueue(allowed = !continueIntoLibrary && !startUnshuffled)
            if (startUnshuffled) {
                viewModelScope.launch {
                    if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
                        userPreferencesRepository.setShuffleOn(false)
                    }
                }
            }
            val queue = orderPlaybackQueue(
                songs = validSongs,
                startSong = validStartSong,
                queueName = queueName,
                playlistId = playlistId,
                source = source,
                shuffled = keepsShuffle,
                mixWithLibrary = mixWithLibrary,
                startIndex = startIndex
            )
            internalPlaySongs(queue, validStartSong, startPositionMs = startPositionMs)
        }
    }

    /**
     * Whether shuffle stays on for a queue that is about to start, which takes the persistent
     * shuffle setting. Otherwise it is turned off here.
     */
    private suspend fun keepsShuffleForNewQueue(allowed: Boolean = true): Boolean {
        val isPersistent = allowed && userPreferencesRepository.persistentShuffleEnabledFlow.first()
        currentCoroutineContext().ensureActive()
        if (isPersistent) return playbackStateHolder.stablePlayerState.value.isShuffleEnabled
        playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = false) }
        return false
    }

    /**
     * The queue that plays [songs] from [startSong], mixed when [shuffled]. Remembers the order
     * shuffle off goes back to.
     */
    private suspend fun orderPlaybackQueue(
        songs: List<Song>,
        startSong: Song,
        queueName: String,
        shuffled: Boolean,
        playlistId: String? = null,
        source: PlaybackQueueSource? = null,
        mixWithLibrary: Boolean = true,
        startIndex: Int? = null
    ): PlaybackQueue {
        // Shuffle that stays on with the whole-library mode mixes the library after the song.
        val librarySource = if (
            shuffled && mixWithLibrary &&
            userPreferencesRepository.shuffleModeFlow.first() == ShuffleMode.WHOLE_LIBRARY
        ) {
            loadLibraryShuffleSource(startSong, currentEffectiveLibraryStorageFilter())
        } else {
            null
        }
        val sourceSongs = (librarySource ?: songs).toPlaybackQueue()
        val orderedSongs = if (shuffled) {
            val rules = queueStateHolder.shuffleRules()
            withContext(dispatchers.default) {
                QueueUtils.buildAnchoredShuffleQueueSuspending(
                    sourceSongs,
                    resolvePlaybackStartIndex(sourceSongs, startSong.id, startIndex.takeIf { librarySource == null }),
                    startAtZero = librarySource != null,
                    rules = rules
                ).toPlaybackQueue()
            }
        } else {
            sourceSongs
        }
        currentCoroutineContext().ensureActive()

        // Every entry is queued from the same playlist, so shuffle off can put each tag back in place.
        val queuePlaylistId = playlistId.takeIf { librarySource == null }
        queueStateHolder.setOriginalQueueOrder(sourceSongs, List(sourceSongs.size) { queuePlaylistId })
        return PlaybackQueue(
            songs = orderedSongs,
            name = if (librarySource != null) {
                context.getString(R.string.shuffle_mode_library_queue_name)
            } else {
                queueName
            },
            playlistId = queuePlaylistId,
            source = queueSourceFor(librarySource != null, source, playlistId),
            // Shuffled around the start, the song keeps its place.
            startIndex = startIndex.takeIf { librarySource == null }
        )
    }

    /**
     * The whole-library shuffle mode adds the library to [songsToPlay], unless they already are
     * the [isWholeLibrary].
     */
    fun playSongsShuffled(
        songsToPlay: List<Song>, 
        queueName: String = "None", 
        playlistId: String? = null,
        startAtZero: Boolean = false,
        source: PlaybackQueueSource? = null,
        isWholeLibrary: Boolean = false
    ) {
        if (songsToPlay.isEmpty()) {
            sendToast(context.getString(R.string.player_no_songs_to_shuffle))
            return
        }
        startPlayback { requestToken ->
            // With the whole-library mode a random song of the list leads and the library follows.
            val libraryStart = songsToPlay.random().takeIf {
                !isWholeLibrary && userPreferencesRepository.shuffleModeFlow.first() == ShuffleMode.WHOLE_LIBRARY
            }
            val librarySource = libraryStart?.let {
                loadLibraryShuffleSource(it, currentEffectiveLibraryStorageFilter())
            }
            throwIfDirectPlaybackRequestIsStale(requestToken)
            val effectiveQueueName =
                if (librarySource != null) context.getString(R.string.shuffle_mode_library_queue_name) else queueName
            val effectivePlaylistId = if (librarySource != null) null else playlistId
            val result = queueStateHolder.prepareShuffledQueueSuspending(
                librarySource ?: songsToPlay,
                startAtZero || librarySource != null,
                effectivePlaylistId,
                startSong = if (librarySource != null) libraryStart else null
            )
            throwIfDirectPlaybackRequestIsStale(requestToken)
            val (shuffledQueue, startSong) = result ?: return@startPlayback

            playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }
            viewModelScope.launch { userPreferencesRepository.setShuffleOn(true) }

            internalPlaySongs(
                PlaybackQueue(
                    songs = shuffledQueue,
                    name = effectiveQueueName,
                    playlistId = effectivePlaylistId,
                    source = queueSourceFor(librarySource != null, source, playlistId)
                ),
                startSong
            )
        }
    }

    /**
     * Sets the playback speed from the player. With "this song only" on for the playing song it
     * changes that song's speed; otherwise it changes the persisted default speed.
     */
    fun setPlaybackSpeed(speed: Float) {
        val normalized = PlaybackSpeedUtils.normalize(speed)
        val songId = stablePlayerState.value.currentSong?.id
        if (songId != null && playbackSpeedScope.onSpeedChanged(songId, normalized)) {
            songPlaybackSpeedToggleJob?.cancel()
            _currentSongPlaybackSpeed.value = normalized
            sendSongPlaybackSpeed(songId, normalized)
        } else {
            viewModelScope.launch { userPreferencesRepository.setPlaybackSpeed(normalized) }
        }
    }

    /**
     * Turns "this song only" on or off for the playing song at [currentSpeed]. Off keeps the
     * speed playing by making it the default for every song.
     */
    fun setPlaybackSpeedCurrentSongOnly(enabled: Boolean, currentSpeed: Float) {
        val songId = stablePlayerState.value.currentSong?.id ?: return
        val normalized = PlaybackSpeedUtils.normalize(currentSpeed)
        songPlaybackSpeedToggleJob?.cancel()
        val songSpeed = playbackSpeedScope.setCurrentSongOnlyEnabled(enabled, songId, normalized)
        _currentSongPlaybackSpeed.value = songSpeed
        if (songSpeed != null) {
            sendSongPlaybackSpeed(songId, songSpeed)
        } else {
            // Tell MusicService the new default speed atomically alongside dropping the override
            // so playback never jumps while DataStore propagates the persisted default.
            sendSongPlaybackSpeed(songId, speed = null, defaultSpeed = normalized)
            songPlaybackSpeedToggleJob = viewModelScope.launch {
                userPreferencesRepository.setPlaybackSpeed(normalized)
            }
        }
    }

    private fun sendSongPlaybackSpeed(
        songId: String,
        speed: Float?,
        defaultSpeed: Float? = null,
    ) {
        val controller = mediaController ?: return
        val args = Bundle().apply {
            putString(MusicNotificationProvider.EXTRA_SONG_ID, songId)
            speed?.let { putFloat(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED, it) }
            defaultSpeed?.let { putFloat(MusicNotificationProvider.EXTRA_DEFAULT_PLAYBACK_SPEED, it) }
        }
        controller.sendCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SONG_PLAYBACK_SPEED, Bundle.EMPTY),
            args
        )
    }

    /** The library to shuffle around [anchor], or null when it cannot be loaded. */
    private suspend fun loadLibraryShuffleSource(
        anchor: Song,
        storageFilter: com.pixel.player.data.model.StorageFilter
    ): List<Song>? = try {
        queueStateHolder.libraryShuffleSource(anchor, storageFilter)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Timber.e(error, "Could not load the library to shuffle")
        null
    }

    private val _externalFileState = MutableStateFlow<ExternalFileState>(ExternalFileState.Idle)
    val externalFileState: StateFlow<ExternalFileState> = _externalFileState.asStateFlow()

    /** Plays the file at [uri], which another app opened, and queues the rest of its folder after it. */
    fun playExternalUri(uri: Uri) {
        cancelFullPlayerRequest()
        val opening = ExternalFileState.Opening()
        _externalFileState.value = opening
        loadThenPlay(
            // Nothing is shown or changed before the player can start, so closing the card until
            // then leaves no trace.
            load = { externalMediaStateHolder.openSong(uri)?.also { awaitSession() } },
            onFailure = { error ->
                Timber.e(error, "Could not open %s", uri)
                reportUnplayableExternalFile()
            }
        ) { opened ->
            if (opened == null) {
                reportUnplayableExternalFile()
                return@loadThenPlay
            }
            hideDismissUndoBar()
            collapsePlayerSheet()
            playThenLoadQueue(opened.song, context.getString(R.string.external_queue_label)) {
                externalMediaStateHolder.deleteOldCopies(playing = opened.song)
                listOf(opened.song) + externalMediaStateHolder.loadFollowingSongs(opened)
            }
        }
        val loading = fullQueuePlaybackJob
        viewModelScope.launch {
            // Ends once the song is the current one, or something else was asked to play instead.
            loading?.join()
            directPlaybackJob?.join()
            _externalFileState.compareAndSet(opening, ExternalFileState.Idle)
        }
    }

    /** Drops the file still being opened when its card is closed. A song that started goes on. */
    fun cancelOpeningExternalFile() {
        if (_externalFileState.value !is ExternalFileState.Opening) return
        cancelPendingFullQueuePlayback()
        cancelPendingDirectPlaybackBuild()
    }

    /** Connects to the session if needed and waits for it. */
    private suspend fun awaitSession() {
        connectToSession()
        if (mediaController != null) return
        suspendCancellableCoroutine<Unit> { connected ->
            pendingPlaybackAction = { connected.resume(Unit) }
        }
    }

    private fun reportUnplayableExternalFile() {
        _externalFileState.value = ExternalFileState.Failed
        viewModelScope.launch {
            // The file can fail before its activity shows messages, and nothing keeps them until then.
            _toastEvents.subscriptionCount.first { it > 0 }
            _toastEvents.emit(context.getString(R.string.external_playback_error))
        }
    }

    /**
     * Opens the full player for a tap outside the app. After a cold start the song is not known
     * yet, so the request waits for it until [cancelFullPlayerRequest] or an empty session ends it.
     */
    fun requestFullPlayer() {
        fullPlayerRequest?.cancel()
        fullPlayerRequest = viewModelScope.launch {
            stablePlayerState.first { it.currentSong != null }
            expandPlayerSheet()
        }
    }

    fun cancelFullPlayerRequest() {
        val request = fullPlayerRequest ?: return
        request.cancel()
        fullPlayerRequest = null
        // A player that never came back leaves no change of the sheet state to save.
        savedStateHandle[SAVED_PLAYER_EXPANDED] = _sheetState.value == PlayerSheetState.EXPANDED
    }

    private fun setPreparingSong(songId: String?) {
        _playerUiState.update { state ->
            if (state.preparingSongId == songId) state else state.copy(preparingSongId = songId)
        }
    }

    private fun beginPreparingSong(song: Song) {
        if (!isLocalPlaybackSong(song)) {
            setPreparingSong(song.id)
        } else {
            setPreparingSong(null)
        }
        // Only fills the cache: the colors are shown once the song is the current one.
        val albumArtUri = song.albumArtUriString
        if (!albumArtUri.isNullOrBlank()) {
            viewModelScope.launch { themeStateHolder.getOrGenerateColorScheme(albumArtUri) }
        }
    }

    private fun isLocalPlaybackSong(song: Song): Boolean {
        val scheme = MediaItemBuilder.playbackUri(song).scheme?.lowercase()
        return scheme == null || scheme in LOCAL_PLAYBACK_SCHEMES
    }

    private fun clearPreparingSongIfMatching(mediaId: String? = null) {
        val preparingSongId = _playerUiState.value.preparingSongId ?: return
        if (mediaId == null || preparingSongId == mediaId) {
            setPreparingSong(null)
        }
    }

    private suspend fun preparePlaybackQueueSegments(
        queue: PlaybackQueue,
        startSongId: String
    ): PreparedPlaybackQueueSegments = withContext(dispatchers.default) {
        val currentIndex = resolvePlaybackStartIndex(queue.songs, startSongId, queue.startIndex)
        PreparedPlaybackQueueSegments(
            beforeCurrent = List(currentIndex) { queue.itemAt(it) },
            afterCurrent = List((queue.songs.size - currentIndex - 1).coerceAtLeast(0)) { queue.itemAt(currentIndex + 1 + it) }
        )
    }

    private suspend fun attachPreparedQueueSegmentsIfCurrent(
        player: Player,
        startSongId: String,
        preparedSegments: PreparedPlaybackQueueSegments,
        playWhenReady: Boolean
    ) {
        // Something other than this view model, such as a car, can have replaced the queue.
        if (player.currentMediaItem?.mediaId != startSongId) return
        if (player.mediaItemCount < 1 || player.getMediaItemAt(0).mediaId != startSongId) return

        player.addMediaItemsInBatches(0, preparedSegments.beforeCurrent)
        player.addMediaItemsInBatches(preparedSegments.beforeCurrent.size + 1, preparedSegments.afterCurrent)

        // The song failed while it was alone in the player, so there was nothing to go on with.
        if (player.playbackState == Player.STATE_IDLE && player.playerError != null &&
            player.currentMediaItem?.mediaId == startSongId && player.hasNextMediaItem()
        ) {
            player.seekToNextMediaItem()
            player.prepare()
            if (playWhenReady) player.play()
        }

        // Another song of the queue can have been picked while the rest was attached.
        playbackStateHolder.updateStablePlayerState {
            it.copy(currentMediaItemIndex = player.currentMediaItemIndex)
        }
    }



    /**
     * Replaces the queue with [songs] and plays from [startIndex] at [positionMs], unshuffled:
     * "Continue from server" for a play queue saved on a Navidrome/Subsonic server.
     */
    fun resumeQueue(songs: List<Song>, startIndex: Int, positionMs: Long, queueName: String) {
        val startSong = songs.getOrNull(startIndex) ?: return
        startPlayback {
            playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = false) }
            queueStateHolder.setOriginalQueueOrder(songs, List(songs.size) { null })
            internalPlaySongs(
                queue = PlaybackQueue(songs, queueName, startIndex = startIndex),
                startSong = startSong,
                startPositionMs = positionMs
            )
        }
    }

    /** A queue padded with the whole library no longer comes from one page. */
    private fun queueSourceFor(
        mixedWithLibrary: Boolean,
        source: PlaybackQueueSource?,
        playlistId: String?
    ): PlaybackQueueSource? = when {
        mixedWithLibrary -> null
        source != null -> source
        else -> playlistId?.let(PlaybackQueueSource::Playlist)
    }

    /**
     * Replaces the queue with [queue] and starts at [startSong]. The player gets that song alone
     * at first, so it starts at once, and the rest of the queue around it afterwards. When the
     * rest still has to be loaded, [loadQueue] does that and returns the whole queue.
     */
    private suspend fun internalPlaySongs(
        queue: PlaybackQueue,
        startSong: Song,
        startPositionMs: Long? = null,
        playWhenReady: Boolean = true,
        loadQueue: (suspend () -> PlaybackQueue)? = null
    ) {
        if (queue.songs.isEmpty()) {
            clearPreparingSongIfMatching()
            return
        }
        transitionSchedulerJob?.cancel()
        // The removed song belongs to the queue this one replaces.
        hideQueueItemUndoBar()
        val resolvedStartIndex = resolvePlaybackStartIndex(queue.songs, startSong.id, queue.startIndex)
        val effectiveStartSong = queue.songs[resolvedStartIndex]
        val positionMs = startPositionMs?.coerceAtLeast(0L) ?: 0L

        if (queue.playlistId != null && queue.name != "None") {
            appShortcutManager.updateLastPlaylistShortcut(queue.playlistId, queue.name)
        }

        beginPreparingSong(effectiveStartSong)
        showPlaybackQueue(queue)
        val isOtherSong = stablePlayerState.value.currentSong?.id != effectiveStartSong.id
        // The lyrics of the new song load once the player has it.
        if (isOtherSong) lyricsStateHolder.cancelLoading()
        playbackStateHolder.updateStablePlayerState {
            it.withPlayState(playing = playWhenReady).copy(
                currentSong = effectiveStartSong,
                currentMediaItemIndex = 0,
                totalDuration = effectiveStartSong.duration.coerceAtLeast(0L),
                lyrics = it.lyrics.takeUnless { isOtherSong },
                isLoadingLyrics = isOtherSong || it.isLoadingLyrics
            )
        }
        if (isOtherSong || positionMs > 0L) playbackStateHolder.setCurrentPosition(positionMs)
        startsOnceResolved = playWhenReady

        val startMediaItem = dualPlayerEngine.resolveMediaItem(queue.itemAt(resolvedStartIndex))

        val playSongsAction = {
            val starts = startsOnceResolved ?: playWhenReady
            startsOnceResolved = null
            dualPlayerEngine.cancelNext()
            dualPlayerEngine.cancelPauseFade()
            val enginePlayer = dualPlayerEngine.masterPlayer

            // A player that was stopped while playing would start any song it is given.
            if (!starts) enginePlayer.pause()
            dualPlayerEngine.songWithOwnPosition = startMediaItem.mediaId.takeIf { startPositionMs != null }
            enginePlayer.setMediaItem(startMediaItem, positionMs)
            enginePlayer.prepare()
            if (starts) enginePlayer.play()

            if (queue.songs.size > 1 || loadQueue != null) {
                val toAttach = QueueToAttach(queue, loadQueue)
                attachingQueue = toAttach
                queueStateHolder.cancelQueueAttach()
                // The song goes on playing when the activity closes, so its queue is completed too.
                queueStateHolder.trackQueueAttach(
                    appScope.launch(dispatchers.main) {
                        attachRestOfQueue(toAttach, effectiveStartSong.id, playWhenReady = starts)
                    }
                )
            }
        }

        if (mediaController == null) {
            Timber.w("MediaController not available. Queuing playback action.")
            pendingPlaybackAction = playSongsAction
            connectToSession()
        } else {
            playSongsAction()
        }
    }

    private suspend fun attachRestOfQueue(started: QueueToAttach, startSongId: String, playWhenReady: Boolean) {
        val queue = if (started.load == null) {
            started.queue
        } else {
            try {
                started.load.invoke()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Could not load the queue around songId=%s", startSongId)
                attachingQueue = null
                return
            }.also {
                showPlaybackQueue(it)
                attachingQueue = QueueToAttach(it)
            }
        }
        val segments = preparePlaybackQueueSegments(queue, startSongId)
        attachPreparedQueueSegmentsIfCurrent(dualPlayerEngine.masterPlayer, startSongId, segments, playWhenReady)
        attachingQueue = null
    }

    private fun showPlaybackQueue(queue: PlaybackQueue) {
        queueStateHolder.updateQueueOrigin { QueueOrigin(queue.name, queue.source) }
        _playerUiState.update { it.copy(currentPlaybackQueue = queue.songs.toPlaybackQueue()) }
    }

    private fun syncShuffleStateWithSession(enabled: Boolean) {
        val controller = mediaController ?: return
        sessionShuffleEnabled = enabled
        val args = Bundle().apply {
            putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
        }
        controller.sendCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle()),
            args
        )
    }

    /**
     * Mixes a repeat-all queue again for its next pass, which starts with the song [firstSongId].
     * A crossfade into that song ends first: until then two players hold the queue.
     */
    private fun reshuffleForRepeat(firstSongId: String?) {
        val passStartedAtMs = System.currentTimeMillis()
        viewModelScope.launch {
            while (dualPlayerEngine.isTransitionRunning()) delay(TRANSITION_END_POLL_MS)
            if (mediaController?.currentMediaItem?.mediaId != firstSongId) return@launch
            playbackStateHolder.reshuffleForRepeat(
                currentSongs = _playerUiState.value.currentPlaybackQueue.toList(),
                resolveSong = { mediaItem -> resolveSongFromMediaItem(mediaItem) },
                passStartedAtMs = passStartedAtMs,
                updateQueueCallback = { newQueue ->
                    _playerUiState.update { it.copy(currentPlaybackQueue = newQueue.toPlaybackQueue()) }
                }
            )
        }
    }

    fun toggleShuffle() {
        val generationBefore = queueGeneration
        viewModelScope.launch {
            // Until the rest of a queue is attached, the player looks as if it had been removed.
            queueStateHolder.awaitRestoredQueue()
            awaitControllerQueueSync()
            // Another queue was started meanwhile. The toggle was meant for the one it replaced.
            if (queueGeneration != generationBefore) {
                syncShuffleStateWithSession(playbackStateHolder.stablePlayerState.value.isShuffleEnabled)
                return@launch
            }
            awaitShownQueueSync()
            toggleShuffleOfAttachedQueue()
        }
    }

    /**
     * Waits until the shown queue, which shuffle mixes, has caught up with the player: songs it
     * does not show yet would be dropped.
     */
    private suspend fun awaitShownQueueSync() {
        val controller = mediaController ?: return
        withTimeoutOrNull(QUEUE_ATTACH_SYNC_TIMEOUT_MS) {
            while (_playerUiState.value.currentPlaybackQueue.size != controller.mediaItemCount) delay(16)
        }
    }

    private fun toggleShuffleOfAttachedQueue() {
        playbackStateHolder.toggleShuffle(
            currentSongs = _playerUiState.value.currentPlaybackQueue,
            updateQueueNameCallback = { name ->
                queueStateHolder.updateQueueOrigin { it.copy(name = name) }
            },
            resolveSong = { mediaItem -> resolveSongFromMediaItem(mediaItem) },
            // A notification or widget toggle has already changed the state the session shows.
            onShuffleUnchanged = {
                syncShuffleStateWithSession(playbackStateHolder.stablePlayerState.value.isShuffleEnabled)
            },
            libraryFilter = currentEffectiveLibraryStorageFilter(),
            updateQueueCallback = { newQueue ->
                _playerUiState.update { it.copy(currentPlaybackQueue = newQueue.toPlaybackQueue()) }
            }
        )
    }

    fun cycleRepeatMode() {
        playbackStateHolder.cycleRepeatMode()
    }

    private suspend fun setFavoriteStatusEverywhere(songId: String, isFavorite: Boolean) {
        musicRepository.setFavoriteStatus(songId, isFavorite)
    }

    fun toggleFavorite() {
        val currentSong = playbackStateHolder.stablePlayerState.value.currentSong ?: return
        viewModelScope.launch {
            val favoriteSongId = resolveLibrarySongId(currentSong)
            if (favoriteSongId == null) {
                _toastEvents.emit(context.getString(R.string.song_like_needs_library))
                return@launch
            }
            val currentlyFavorite = favoriteSongIds.value.contains(favoriteSongId)
            setFavoriteStatusEverywhere(favoriteSongId, !currentlyFavorite)
        }
    }

    fun toggleFavoriteSpecificSong(song: Song, removing: Boolean = false) {
        viewModelScope.launch {
            val favoriteSongId = resolveLibrarySongId(song) ?: return@launch
            val currentlyFavorite = favoriteSongIds.value.contains(favoriteSongId)
            val targetFavoriteState = if (removing) false else !currentlyFavorite
            setFavoriteStatusEverywhere(favoriteSongId, targetFavoriteState)
        }
    }

    /** The id likes and library rows of [song] go by, or null when it isn't a song of the library. */
    private suspend fun resolveLibrarySongId(song: Song?): String? {
        song ?: return null
        if (SongSource.of(song) == SongSource.RADIO) return null
        if (song.id.toLongOrNull() != null) {
            return song.id
        }

        val contentUriCandidates = buildList {
            if (song.id.startsWith(SongSource.EXTERNAL_ID_PREFIX)) {
                add(song.id.removePrefix(SongSource.EXTERNAL_ID_PREFIX))
            }
            add(song.contentUriString)
        }.filter { it.isNotBlank() }.distinct()

        for (candidate in contentUriCandidates) {
            musicRepository.getSongIdByContentUri(candidate)?.let { return it.toString() }
            // MediaStore also has files that the library leaves out.
            mediaStoreAudioId(candidate)?.toString()
                ?.takeIf { musicRepository.getSong(it).first() != null }
                ?.let { return it }
        }

        val pathCandidates = buildList {
            add(song.path)
            contentUriCandidates.forEach { candidate ->
                parseFileUriPath(candidate)?.let(::add)
            }
        }.filter { it.isNotBlank() }.distinct()

        for (candidate in pathCandidates) {
            musicRepository.getSongByPath(candidate)?.id?.takeIf { it.toLongOrNull() != null }?.let {
                return it
            }
        }

        return null
    }

    private fun parseFileUriPath(uriString: String): String? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        return uri.takeIf { it.scheme == "file" }?.path?.takeIf { it.isNotBlank() }
    }

    /**
     * Entry point for tapping a song in a list. When another song is loaded
     * (playing or paused) the Song tap action setting decides; otherwise, and
     * when tapping the current song, [playNow] runs exactly as before.
     * Play all/Shuffle, the song menu Play button and the player queue do not
     * come through here and stay unchanged.
     */
    private fun handleSongListTap(song: Song, playNow: () -> Unit) {
        // A finished or idle queue still reports its last song as current, but
        // there is no session left to protect: play the tap as before.
        val playbackState = mediaController?.playbackState
        val hasActiveSession = playbackState != null &&
            playbackState != Player.STATE_ENDED &&
            playbackState != Player.STATE_IDLE
        val action = songTapAction.value.effectiveFor(
            tappedSongId = song.id,
            currentSongId = stablePlayerState.value.currentSong?.id,
            hasActiveSession = hasActiveSession
        )
        performSongTapAction(action, song, playNow)
    }

    private fun performSongTapAction(action: SongTapAction, song: Song, playNow: () -> Unit) {
        when (action) {
            SongTapAction.PLAY_NOW -> playNow()
            SongTapAction.PLAY_NEXT -> queueSongWithToast(song, QueuePlacement.NEXT)
            SongTapAction.ADD_TO_QUEUE -> queueSongWithToast(song, QueuePlacement.AFTER_ADDED)
            SongTapAction.PLAY_LAST -> queueSongWithToast(song, QueuePlacement.LAST)
            SongTapAction.ASK -> _pendingSongTap.value = PendingSongTap(song, playNow)
        }
    }

    fun onSongListTap(
        song: Song,
        contextSongs: List<Song>,
        queueName: String = "Current Context",
        isVoluntaryPlay: Boolean = true,
        playlistId: String? = null,
        source: PlaybackQueueSource? = null
    ) {
        handleSongListTap(song) {
            showAndPlaySong(
                song,
                contextSongs,
                queueName,
                isVoluntaryPlay,
                playlistId = playlistId,
                source = source
            )
        }
    }

    /** Library list tap: decides before the full queue is built asynchronously. */
    fun onSongListTapFromLibrary(
        song: Song,
        queueName: String = context.getString(R.string.tab_library),
        isVoluntaryPlay: Boolean = true
    ) {
        handleSongListTap(song) { showAndPlaySongFromLibrary(song, queueName, isVoluntaryPlay) }
    }

    /** Favorites list tap: decides before the full queue is built asynchronously. */
    fun onSongListTapFromFavorites(
        song: Song,
        queueName: String = context.getString(R.string.queue_name_liked_songs),
        isVoluntaryPlay: Boolean = true
    ) {
        handleSongListTap(song) { showAndPlaySongFromFavorites(song, queueName, isVoluntaryPlay) }
    }

    /** List tap on surfaces that call [playSongs] directly (Playlist, Recently Played, Home). */
    fun onSongListTapPlaySongs(
        songsToPlay: List<Song>,
        startSong: Song,
        queueName: String = "None",
        playlistId: String? = null,
        startIndex: Int? = null
    ) {
        handleSongListTap(startSong) {
            playSongs(songsToPlay, startSong, queueName, playlistId, startIndex = startIndex)
        }
    }

    /** Search result tap: Play now keeps continuous search playback ([showAndPlaySearchSong]). */
    fun onSearchSongTap(song: Song, results: List<Song>, queueName: String) {
        handleSongListTap(song) { showAndPlaySearchSong(song, results, queueName) }
    }

    fun resolvePendingSongTap(action: SongTapAction) {
        val pending = _pendingSongTap.value ?: return
        _pendingSongTap.value = null
        if (action != SongTapAction.ASK) performSongTapAction(action, pending.song, pending.playNow)
    }

    fun dismissPendingSongTap() {
        _pendingSongTap.value = null
    }

    /** Queues [song] the way the swipe-to-queue setting says, and confirms it with a toast. */
    fun queueSongFromSwipe(song: Song) {
        when (swipeToQueueAction.value) {
            SwipeToQueueAction.OFF -> return
            SwipeToQueueAction.ADD_TO_QUEUE -> queueSongWithToast(song, QueuePlacement.AFTER_ADDED)
            SwipeToQueueAction.PLAY_NEXT -> queueSongWithToast(song, QueuePlacement.NEXT)
            SwipeToQueueAction.PLAY_LAST -> queueSongWithToast(song, QueuePlacement.LAST)
        }
    }

    private fun queueSongWithToast(song: Song, placement: QueuePlacement) = addSongsToQueue(listOf(song), placement) {
        sendToast(
            context.getString(
                when (placement) {
                    QueuePlacement.NEXT -> R.string.toast_playing_next
                    QueuePlacement.AFTER_ADDED -> R.string.toast_added_to_queue
                    QueuePlacement.LAST -> R.string.toast_playing_last
                }
            )
        )
    }

    /** Queues [song] behind the songs queued by hand before it, ahead of the rest of the queue. */
    fun addSongToQueue(song: Song) = addSongsToQueue(listOf(song), QueuePlacement.AFTER_ADDED)

    fun addSongNextToQueue(song: Song) = addSongsToQueue(listOf(song), QueuePlacement.NEXT)

    /** Queues [song] at the end and confirms it with a toast. */
    fun playSongLast(song: Song) = queueSongWithToast(song, QueuePlacement.LAST)

    private fun addSongsToQueue(songs: List<Song>, placement: QueuePlacement, onAdded: () -> Unit = {}) =
        loadSongsIntoQueue(placement, onAdded) { songs }

    /**
     * Queues the songs [loadSongs] returns, in their order, at their [placement], and calls
     * [onAdded] once they are in. When another queue starts meanwhile they go to that one; a
     * player dismissed after this call doesn't get them.
     */
    private fun loadSongsIntoQueue(
        placement: QueuePlacement,
        onAdded: () -> Unit,
        loadSongs: suspend () -> List<Song>
    ) {
        val dismissCountBefore = dismissCount
        viewModelScope.launch {
            queueEditMutex.withLock {
                val songs = loadSongs()
                if (songs.isEmpty()) return@withLock
                val queuedAtMs = if (placement == QueuePlacement.LAST) null else System.currentTimeMillis()
                val mediaItems = withContext(dispatchers.default) {
                    songs.map { MediaItemBuilder.withQueuedByHandAt(MediaItemBuilder.build(it), queuedAtMs) }
                }
                do {
                    // Nothing may suspend between this and the insertion, or the place read here
                    // could belong to a queue that is just being replaced.
                    awaitWholeQueue()
                    val controller = mediaController
                    if (controller == null || dismissCount != dismissCountBefore) return@withLock
                    val insertionIndex = controller.insertionIndexFor(placement)
                    val generation = queueGeneration
                    val isComplete =
                        controller.addMediaItemsInBatches(insertionIndex, mediaItems) { queueGeneration == generation }
                } while (!isComplete)
                onAdded()
            }
        }
    }

    /**
     * Queues the songs of a selection. [load] looks them up and returns them with the message
     * that confirms them.
     */
    private fun addSelectionToQueue(
        placement: QueuePlacement,
        @androidx.annotation.StringRes emptyMessage: Int,
        @androidx.annotation.StringRes failureMessage: Int,
        load: suspend () -> Pair<List<Song>, String>
    ) {
        var confirmation = ""
        loadSongsIntoQueue(placement, onAdded = { sendToast(confirmation) }) {
            try {
                val (songs, message) = load()
                if (songs.isEmpty()) sendToast(context.getString(emptyMessage))
                confirmation = message
                songs
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag("PlayerViewModel").e(error, "Error adding a selection to the queue")
                sendToast(context.getString(failureMessage))
                emptyList()
            }
        }
    }

    /**
     * Plays all selected songs, preserving their selection order.
     * Clears selection after starting playback.
     */
    fun playSelectedSongs(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        if (songs.isEmpty()) return
        playSongs(songs, songs.first(), context.getString(R.string.queue_name_selected_songs))
        onSelectionFinished()
    }

    /**
     * Adds all selected songs behind those queued by hand before, ahead of the rest of the queue.
     * Clears selection after adding.
     */
    fun addSelectedToQueue(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        addSongsToQueue(songs, QueuePlacement.AFTER_ADDED) {
            sendToast(context.resources.getQuantityString(R.plurals.n_songs_added_to_queue, songs.size, songs.size))
        }
        onSelectionFinished()
    }

    /**
     * Adds all selected songs to the end of the queue.
     * Clears selection after adding.
     */
    fun addSelectedLast(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        addSongsToQueue(songs, QueuePlacement.LAST) {
            sendToast(context.resources.getQuantityString(R.plurals.n_songs_will_play_last, songs.size, songs.size))
        }
        onSelectionFinished()
    }

    /**
     * Adds all selected songs to play next, preserving selection order.
     * Clears selection after adding.
     */
    fun addSelectedAsNext(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        addSongsToQueue(songs, QueuePlacement.NEXT) {
            sendToast(context.resources.getQuantityString(R.plurals.n_songs_will_play_next, songs.size, songs.size))
        }
        onSelectionFinished()
    }

    fun playSelectedAlbums(albums: List<Album>) {
        if (albums.isEmpty()) return
        loadThenPlay(
            load = { resolveSelectedAlbumSongs(albums) },
            onFailure = {
                Timber.tag("PlayerViewModel").e(it, "Error playing selected albums")
                sendToast(context.getString(R.string.player_could_not_queue_albums))
            }
        ) { resolvedSelection ->
            if (resolvedSelection.songs.isEmpty()) {
                sendToast(context.getString(R.string.player_no_playable_songs_in_albums))
                return@loadThenPlay
            }

            val queueName = if (resolvedSelection.albums.size == 1) {
                resolvedSelection.albums.first().title
            } else {
                context.getString(R.string.player_queue_name_selected_albums)
            }

            playSongs(resolvedSelection.songs, resolvedSelection.songs.first(), queueName, null)

            sendToast(
                if (resolvedSelection.wasTrimmed) {
                    context.getString(R.string.player_only_first_n_albums_queued, MAX_ALBUM_BATCH_SELECTION)
                } else {
                    context.getString(
                        R.string.player_albums_queued_format,
                        resolvedSelection.albums.size,
                        resolvedSelection.songs.size,
                    )
                }
            )
        }
    }

    fun addSelectedAlbumsAsNext(albums: List<Album>) {
        if (albums.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.NEXT,
            emptyMessage = R.string.player_no_playable_songs_in_albums,
            failureMessage = R.string.player_could_not_add_albums_next
        ) {
            val selection = resolveSelectedAlbumSongs(albums)
            selection.songs to if (selection.wasTrimmed) {
                context.getString(R.string.player_only_first_n_albums_next, MAX_ALBUM_BATCH_SELECTION)
            } else {
                context.getString(R.string.player_albums_will_play_next_format, selection.albums.size)
            }
        }
    }

    fun addSelectedAlbumsLast(albums: List<Album>) {
        if (albums.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.LAST,
            emptyMessage = R.string.player_no_playable_songs_in_albums,
            failureMessage = R.string.player_could_not_add_albums_queue
        ) {
            val selection = resolveSelectedAlbumSongs(albums)
            selection.songs to if (selection.wasTrimmed) {
                context.getString(R.string.player_only_first_n_albums_last, MAX_ALBUM_BATCH_SELECTION)
            } else {
                context.getString(R.string.player_albums_will_play_last_format, selection.albums.size)
            }
        }
    }

    fun addSelectedAlbumsToQueue(albums: List<Album>) {
        if (albums.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.AFTER_ADDED,
            emptyMessage = R.string.player_no_playable_songs_in_albums,
            failureMessage = R.string.player_could_not_add_albums_queue
        ) {
            val selection = resolveSelectedAlbumSongs(albums)
            selection.songs to if (selection.wasTrimmed) {
                context.getString(R.string.player_only_first_n_albums_added_queue, MAX_ALBUM_BATCH_SELECTION)
            } else {
                context.getString(R.string.player_albums_added_to_queue_format, selection.albums.size)
            }
        }
    }

    suspend fun getSongsForAlbums(albums: List<Album>): List<Song> {
        return resolveSelectedAlbumSongs(albums).songs
    }

    /** Resolves the selected genres to their songs, in selection order and without duplicates. */
    suspend fun getSongsForGenres(genres: List<Genre>): List<Song> {
        return withContext(dispatchers.io) {
            genres.flatMap { genre ->
                musicRepository.getMusicByGenre(genre.name).first()
            }.distinctBy { it.id }
        }
    }

    fun playSelectedGenres(genres: List<Genre>) {
        if (genres.isEmpty()) return
        loadThenPlay(
            load = { getSongsForGenres(genres) },
            onFailure = {
                Timber.tag("PlayerViewModel").e(it, "Error playing selected genres")
                sendToast(context.getString(R.string.player_could_not_queue_genres))
            }
        ) { songs ->
            if (songs.isNotEmpty()) {
                playSongs(songs, songs.first(), context.getString(R.string.player_queue_name_selected_genres))
            } else {
                sendToast(context.getString(R.string.player_no_playable_songs_in_genres))
            }
        }
    }

    fun addSelectedGenresLast(genres: List<Genre>) {
        if (genres.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.LAST,
            emptyMessage = R.string.player_no_playable_songs_in_genres,
            failureMessage = R.string.player_could_not_queue_genres
        ) {
            val songs = getSongsForGenres(genres)
            songs to context.resources.getQuantityString(R.plurals.n_songs_will_play_last, songs.size, songs.size)
        }
    }

    fun addSelectedGenresToQueue(genres: List<Genre>) {
        if (genres.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.AFTER_ADDED,
            emptyMessage = R.string.player_no_playable_songs_in_genres,
            failureMessage = R.string.player_could_not_queue_genres
        ) {
            val songs = getSongsForGenres(genres)
            songs to context.resources.getQuantityString(R.plurals.n_songs_added_to_queue, songs.size, songs.size)
        }
    }

    fun addSelectedGenresAsNext(genres: List<Genre>) {
        if (genres.isEmpty()) return
        addSelectionToQueue(
            placement = QueuePlacement.NEXT,
            emptyMessage = R.string.player_no_playable_songs_in_genres,
            failureMessage = R.string.player_could_not_queue_genres
        ) {
            val songs = getSongsForGenres(genres)
            songs to context.resources.getQuantityString(R.plurals.n_songs_will_play_next, songs.size, songs.size)
        }
    }

    /**
     * Adds all selected songs to favorites.
     * Clears selection after liking.
     */
    fun likeSelectedSongs(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        viewModelScope.launch {
            val likedIds = songs.mapTo(LinkedHashSet()) { it.id } - favoriteSongIds.value
            musicRepository.setFavoriteStatuses(likedIds, true)
            val likedCount = likedIds.size
            if (likedCount > 0) {
                _toastEvents.emit(
                    context.resources.getQuantityString(R.plurals.n_songs_added_to_favorites, likedCount, likedCount),
                )
            } else {
                _toastEvents.emit(context.getString(R.string.player_all_songs_already_in_favorites))
            }
            onSelectionFinished()
        }
    }

    /**
     * Removes all selected songs from favorites.
     * Clears selection after unliking.
     */
    fun unlikeSelectedSongs(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        viewModelScope.launch {
            val favoriteIds = favoriteSongIds.value
            val unlikedIds = songs.map { it.id }.filterTo(LinkedHashSet()) { it in favoriteIds }
            musicRepository.setFavoriteStatuses(unlikedIds, false)
            val unlikedCount = unlikedIds.size
            if (unlikedCount > 0) {
                _toastEvents.emit(
                    context.resources.getQuantityString(
                        R.plurals.n_songs_removed_from_favorites,
                        unlikedCount,
                        unlikedCount,
                    ),
                )
            } else {
                _toastEvents.emit(context.getString(R.string.player_no_songs_were_in_favorites))
            }
            onSelectionFinished()
        }
    }

    /**
     * Shares the selected songs as a ZIP file and says how many could not be put into it.
     * Clears selection after initiating share.
     */
    fun shareSelectedAsZip(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        viewModelScope.launch {
            _toastEvents.emit(context.getString(R.string.player_creating_zip))

            val archive = try {
                songSharer.archive(songs)?.also(::openShareSheet)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("PlayerViewModel").e(e, "Failed to share selection as zip")
                _toastEvents.emit(
                    context.getString(R.string.player_share_zip_failed_format, e.localizedMessage ?: ""),
                )
                return@launch
            }
            if (archive != null) onSelectionFinished()
            val skippedCount = archive?.skippedCount ?: songs.size
            // Downloading, which the other message asks for, would not help these.
            val cueTrackCount = songs.count { it.isCueTrack }
            val message = listOf(
                R.plurals.songs_left_out_of_zip to skippedCount - cueTrackCount,
                R.plurals.cue_tracks_left_out_of_zip to cueTrackCount
            ).filter { (_, count) -> count > 0 }
                .joinToString("\n") { (text, count) -> context.resources.getQuantityString(text, count, count) }
            if (message.isNotEmpty()) _toastEvents.emit(message)
        }
    }

    private fun openShareSheet(archive: SongArchive) {
        val songCount = context.resources.getQuantityString(R.plurals.song_count, archive.songCount, archive.songCount)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, archive.uri)
            putExtra(Intent.EXTRA_SUBJECT, "PixelPlayer: $songCount")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, context.getString(R.string.share_songs_chooser_title))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private suspend fun resolveSelectedAlbumSongs(albums: List<Album>): ResolvedAlbumSelection {
        val albumsToProcess = albums.take(MAX_ALBUM_BATCH_SELECTION)
        val wasTrimmed = albums.size > albumsToProcess.size

        val songs = withContext(dispatchers.io) {
            buildList {
                albumsToProcess.forEach { album ->
                    val albumSongs = musicRepository.getSongsForAlbum(album.id).first()
                    if (albumSongs.isNotEmpty()) {
                        addAll(sortSongsForAlbumSelection(albumSongs))
                    }
                }
            }
        }

        return ResolvedAlbumSelection(
            albums = albumsToProcess,
            songs = songs,
            wasTrimmed = wasTrimmed
        )
    }

    /** Resolves whole albums to the currently visible songs consumed by the batch-action sheet. */
    suspend fun resolveAlbumSongsForBatchActions(albums: List<Album>): List<Song> {
        if (albums.isEmpty()) return emptyList()
        val visibleSongIds = currentLibrarySelectionSongIds()
        return withContext(dispatchers.io) {
            flattenDistinctGroups(
                groups = albums.map { album ->
                    sortSongsForAlbumSelection(musicRepository.getSongsForAlbum(album.id).first())
                        .filter { it.id in visibleSongIds }
                },
                keyOf = Song::id
            )
        }
    }

    /**
     * Resolves whole artists to songs and removes overlaps from multi-artist tracks so delete,
     * edit, queue and playlist actions are each applied once per file.
     */
    suspend fun resolveArtistSongsForBatchActions(artists: List<Artist>): List<Song> {
        if (artists.isEmpty()) return emptyList()
        val visibleSongIds = currentLibrarySelectionSongIds()
        return withContext(dispatchers.io) {
            flattenDistinctGroups(
                groups = artists.map { artist ->
                    musicRepository.getSongsForArtist(artist.id).first()
                        .filter { it.id in visibleSongIds }
                },
                keyOf = Song::id
            )
        }
    }

    private suspend fun currentLibrarySelectionSongIds(): Set<String> {
        val state = playerUiState.value
        return musicRepository.getSongIdsSorted(
            sortOption = state.currentSongSortOption,
            storageFilter = currentEffectiveLibraryStorageFilter(state),
        ).mapTo(hashSetOf()) { it.toString() }
    }

    private fun sortSongsForAlbumSelection(songs: List<Song>): List<Song> {
        return songs.sortedWith(
            compareBy<Song> { it.discNumber ?: 1 }
                .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase(Locale.getDefault()) }
        )
    }

    /**
     * Asks for access to the files of [songs], in as few dialogs as the system allows; [uris] has
     * their MediaStore addresses and [createRequest] makes the dialog for a group of them.
     */
    private suspend fun askForFiles(
        songs: List<Song>,
        uris: Map<String, Uri>,
        createRequest: (Context, List<Uri>) -> android.content.IntentSender?,
        onGranted: suspend (List<Song>) -> Unit = {}
    ): FileAccess<Song> {
        val (known, unknown) = songs.partition { it.id in uris }
        val access = askForAccess(known, MediaStorePermissionHelper.MAX_FILES_PER_REQUEST, onGranted) { group ->
            consentPrompt.ask {
                withContext(dispatchers.io) { createRequest(context, group.map { uris.getValue(it.id) }) }
            }
        }
        return FileAccess(access.granted, access.refused, access.unavailable + unknown)
    }

    private suspend fun findAudioUris(songs: List<Song>, findMoved: Boolean): Map<String, Uri> =
        withContext(dispatchers.io) { MediaStorePermissionHelper.findAudioUris(context, songs, findMoved) }

    private class FileDeletion(val deletedCount: Int, val isCancelled: Boolean)

    /**
     * Deletes the files of [songs] from the device and takes them out of the library. The system
     * asks the user about the files it knows. For the others, which are usually gone already,
     * [confirm] asks, unless the user has just agreed to a system dialog.
     */
    private suspend fun deleteFiles(songs: List<Song>, confirm: suspend () -> Boolean): FileDeletion {
        var deletedCount = 0
        val access = askForFiles(
            songs = songs,
            uris = findAudioUris(songs, findMoved = true),
            createRequest = MediaStorePermissionHelper::createDeleteRequestIntentSender,
            // The system has deleted them by the time it reports the answer.
            onGranted = { deleted ->
                removeSongs(deleted)
                deletedCount += deleted.size
            }
        )
        val needsAppDeletion = access.refused.isEmpty() && access.unavailable.isNotEmpty()
        if (!needsAppDeletion) return FileDeletion(deletedCount, isCancelled = access.refused.isNotEmpty())
        if (deletedCount == 0 && !confirm()) return FileDeletion(deletedCount, isCancelled = true)

        val deleted = access.unavailable.filter { metadataEditStateHolder.deleteSong(it) }
        removeSongs(deleted)
        return FileDeletion(deletedCount + deleted.size, isCancelled = false)
    }

    /**
     * The ids of the playing song, whose file must stay: a file another app opened can also be a
     * song of the library.
     */
    private suspend fun playingSongIds(): Set<String> {
        val playing = playbackStateHolder.stablePlayerState.value.currentSong ?: return emptySet()
        return setOfNotNull(playing.id, resolveLibrarySongId(playing))
    }

    /**
     * Deletes the files of the selected [songs]. The playing song and songs that are not files on
     * this device are skipped. As long as nothing was deleted, because the user said no or it
     * failed, the selection stays; [onResult] tells whether anything was.
     */
    fun deleteSelectedFromDevice(
        activity: Activity,
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection,
        onResult: (deleted: Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val playingIds = playingSongIds()
            val deletable = songs.filter { song ->
                song.id !in playingIds && SongAction.DELETE_FILE in song.actionsIn(context.dataDir)
            }
            if (deletable.isEmpty()) {
                val message = if (songs.any { it.id in playingIds }) {
                    R.string.player_cannot_delete_currently_playing
                } else {
                    R.string.player_delete_files_failed
                }
                _toastEvents.emit(context.getString(message))
                onResult(false)
                return@launch
            }

            val deletion = deleteFiles(deletable) { showMultiDeleteConfirmation(activity, deletable.size) }
            if (deletion.deletedCount > 0) onSelectionFinished()
            _toastEvents.emit(
                deletionMessage(deletion, requestedCount = deletable.size, skippedCount = songs.size - deletable.size)
            )
            onResult(deletion.deletedCount > 0)
        }
    }

    /** Hides the local ones of [songs] from the library. What plays now goes on. */
    fun hideSongs(
        songs: List<Song>,
        onSelectionFinished: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        viewModelScope.launch {
            val hideable = songs.filter { SongAction.HIDE in it.actionsIn(context.dataDir) }
                .mapTo(LinkedHashSet()) { it.id }
            if (hideable.isEmpty()) return@launch
            musicRepository.hideSongs(hideable)
            onSelectionFinished()
            _toastEvents.emit(
                context.resources.getQuantityString(
                    R.plurals.n_songs_hidden_from_library, hideable.size, hideable.size
                )
            )
        }
    }

    private fun deletionMessage(deletion: FileDeletion, requestedCount: Int, skippedCount: Int): String {
        val deletedCount = deletion.deletedCount
        return when {
            deletedCount == 0 && deletion.isCancelled -> context.getString(R.string.player_deletion_cancelled)
            deletedCount == 0 -> context.getString(R.string.player_delete_files_failed)
            deletedCount < requestedCount ->
                context.getString(R.string.player_batch_delete_partial_format, deletedCount, requestedCount)
            skippedCount > 0 -> context.getString(
                R.string.player_batch_delete_files_deleted_skipped_format, deletedCount, skippedCount
            )
            else -> context.resources.getQuantityString(R.plurals.n_files_deleted, deletedCount, deletedCount)
        }
    }

    private suspend fun showMultiDeleteConfirmation(activity: Activity, count: Int): Boolean {
        return withContext(Dispatchers.Main) {
            try {
                if (activity.isFinishing || activity.isDestroyed) {
                    return@withContext false
                }

                val userChoice = CompletableDeferred<Boolean>()

                val dialog = MaterialAlertDialogBuilder(activity)
                    .setTitle(
                        context.resources.getQuantityString(
                            R.plurals.delete_songs_confirmation_title,
                            count,
                            count,
                        ),
                    )
                    .setMessage(context.getString(R.string.delete_songs_permanent_message))
                    .setPositiveButton(context.getString(R.string.delete_action)) { _, _ ->
                        userChoice.complete(true)
                    }
                    .setNegativeButton(context.getString(R.string.cancel)) { _, _ ->
                        userChoice.complete(false)
                    }
                    .setOnCancelListener {
                        userChoice.complete(false)
                    }
                    .setCancelable(true)
                    .create()

                dialog.show()
                userChoice.await()
            } catch (e: Exception) {
                false
            }
        }
    }

    fun deleteFromDevice(activity: Activity, song: Song, onResult: (Boolean) -> Unit = {}){
        viewModelScope.launch {
            if (song.id in playingSongIds()) {
                _toastEvents.emit(context.getString(R.string.player_cannot_delete_currently_playing))
                onResult(false)
                return@launch
            }

            val deletion = deleteFiles(listOf(song)) { songRemovalStateHolder.showDeleteConfirmation(activity, song) }
            val isDeleted = deletion.deletedCount > 0
            if (isDeleted) {
                _toastEvents.emit(context.getString(R.string.player_file_deleted))
            } else if (!deletion.isCancelled) {
                _toastEvents.emit(context.getString(R.string.player_delete_file_not_found))
            }
            onResult(isDeleted)
        }
    }

    /** Takes [songs], whose files are gone, out of the queue, the library and every playlist. */
    suspend fun removeSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        // The like of a library song goes with its row. A file opened from another app may be
        // liked under the id of the library song it is.
        songs.filter { it.id.toLongOrNull() == null }
            .forEach { toggleFavoriteSpecificSong(it, removing = true) }
        val songIds = songs.mapTo(HashSet()) { it.id }
        removeFromPlayerQueue(songIds)
        _playerUiState.update { currentState ->
            currentState.copy(currentPlaybackQueue = currentState.currentPlaybackQueue.withoutSongs(songIds))
        }
        songRemovalStateHolder.removeSongsFromLibrary(songs)
    }

    private fun removeFromPlayerQueue(songIds: Set<String>) {
        if (dualPlayerEngine.masterPlayerOrNull == null) return
        ShuffleQueuePlayerOps.removeItems(dualPlayerEngine.presentedPlayer) { it.mediaId in songIds }
    }

    /**
     * Signal from the player sheet whether the slider-bearing UI is currently
     * rendered. Drives the position-ticker's resolution (250 ms vs 1 s).
     */
    fun setPlayerSliderVisible(visible: Boolean) {
        playbackStateHolder.setPlayerSliderVisible(visible)
    }

    fun playPause() {
        startsOnceResolved?.let { starts ->
            startsOnceResolved = !starts
            playbackStateHolder.updateStablePlayerState { it.withPlayState(playing = !starts) }
            // The song before plays on until the new one is there.
            if (starts) mediaController?.pause()
            return
        }

        val controller = mediaController
        if (controller == null || !controller.isConnected) {
            playbackStateHolder.playPause()
            return
        }

        if (!Util.shouldShowPlayButton(controller)) {
            controller.pause()
        } else {
            if (controller.currentMediaItem == null) {
                val uiState = _playerUiState.value
                val currentQueue = uiState.currentPlaybackQueue
                val currentSong = playbackStateHolder.stablePlayerState.value.currentSong
                when {
                    currentQueue.isNotEmpty() && currentSong != null -> startPlayback {
                        internalPlaySongs(
                            PlaybackQueue(
                                songs = currentQueue,
                                name = queueOrigin.value.name,
                                source = queueOrigin.value.source
                            ),
                            currentSong
                        )
                    }
                    currentSong != null -> playSongs(listOf(currentSong), currentSong)
                    else -> loadThenPlay(load = { musicRepository.getFirstPlayableSong() }) { fallbackSong ->
                        if (fallbackSong != null) {
                            playSongs(listOf(fallbackSong), fallbackSong)
                        } else {
                            controller.play()
                        }
                    }
                }
            } else {
                prepareAndPlay(controller)
            }
        }
    }

    fun seekTo(position: Long) {
        playbackStateHolder.seekTo(position)
    }

    fun nextSong() {
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "next_requested",
        )
        songPickCount++
        playbackStateHolder.nextSong()
    }

    fun previousSong() {
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "previous_requested",
        )
        songPickCount++
        playbackStateHolder.previousSong()
    }

    /**
     * Whether [previousSong] at [positionMs] stays in the song [songId]: it restarts it under the
     * "Previous button" preference, ignoring queue bounds, or moves inside its chapters. Read at
     * event time, so it adds no UI state.
     */
    fun previousStaysInSong(songId: String, positionMs: Long): Boolean =
        playbackStateHolder.previousChapterStartMs(songId, positionMs) != null ||
            playbackStateHolder.currentPreviousButtonBehavior().restartsAtPosition(positionMs)

    /** Whether [nextSong] at [positionMs] only moves to another chapter of the song [songId]. */
    fun nextStaysInSong(songId: String, positionMs: Long): Boolean =
        playbackStateHolder.nextChapterStartMs(songId, positionMs) != null

    /** Moves on to the next song even when the current one has more chapters. */
    fun forceNextSong() {
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "next_requested",
        )
        songPickCount++
        playbackStateHolder.forceNextSong()
    }

    /** Steps back to the previous track even past the restart threshold of [previousSong]. */
    fun forcePreviousSong() {
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "previous_requested",
        )
        songPickCount++
        playbackStateHolder.forcePreviousSong()
    }

    private fun startProgressUpdates() {
        playbackStateHolder.startProgressUpdates()
    }

    private fun stopProgressUpdates() {
        playbackStateHolder.stopProgressUpdates()
    }

    fun observeSongs(songIds: List<String>): Flow<List<Song>> {
        return musicRepository.getSongsByIds(songIds)
    }

    fun searchSongs(
        query: String,
        storageFilter: StorageFilter = StorageFilter.ALL,
        favoritesOnly: Boolean = false
    ): Flow<List<Song>> = musicRepository.searchSongs(query, storageFilter, favoritesOnly)

    suspend fun getSongs(songIds: List<String>) : List<Song>{
        return musicRepository.getSongsByIds(songIds).first()
    }

    fun sortSongs(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortSongs(sortOption, persist)
    }

    fun sortAlbums(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortAlbums(sortOption, persist)
    }

    fun sortArtists(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortArtists(sortOption, persist)
    }

    fun sortFavoriteSongs(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortFavoriteSongs(sortOption, persist)
    }

    fun sortFolders(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortFolders(sortOption, persist)
    }

    fun sortFolderSongs(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortFolderSongs(sortOption, persist)
    }

    fun sortGenres(sortOption: SortOption, persist: Boolean = true) {
        libraryStateHolder.sortGenres(sortOption, persist)
    }

    fun setFoldersPlaylistView(isPlaylistView: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setFoldersPlaylistView(isPlaylistView)
            folderNavigationStateHolder.setFoldersPlaylistViewState(
                isPlaylistView = isPlaylistView,
                updateUiState = { mutation -> _playerUiState.update(mutation) }
            )
        }
    }

    fun setFoldersSource(source: FolderSource) {
        if (!ENABLE_FOLDERS_SOURCE_SWITCHING) return
        viewModelScope.launch {
            userPreferencesRepository.setFoldersSource(source)
        }
    }

    fun navigateToFolder(path: String) {
        val cachedSongs = libraryStateHolder.snapshotCachedSongsById()
        _playerUiState.update { folderNavigationStateHolder.open(it, path, cachedSongs) }
    }

    fun navigateToFolderRoot() {
        _playerUiState.update(folderNavigationStateHolder::openRoot)
    }

    fun navigateBackFolder() {
        val cachedSongs = libraryStateHolder.snapshotCachedSongsById()
        _playerUiState.update { folderNavigationStateHolder.goBack(it, cachedSongs) }
    }

    /** Plays the open folder with its subfolders, in the order the Folders tab lists them. */
    fun playOpenFolder() {
        val state = _playerUiState.value
        val folder = state.currentFolder ?: return
        loadThenPlay(
            load = {
                val ids = withContext(dispatchers.default) { folder.allSongs().map { it.id }.distinct() }
                val songs = getSongsByIdsChunked(ids)
                withContext(dispatchers.default) {
                    folderPlaybackQueue(
                        folder = folder,
                        songsById = songs.associateBy { it.id },
                        folderSort = state.currentFolderSortOption,
                        songSort = state.currentFolderSongSortOption
                    )
                }
            }
        ) { songs ->
            val first = songs.firstOrNull()
            if (first == null) {
                sendToast(context.getString(R.string.no_valid_songs))
            } else {
                playSongs(songs, first, folder.name, source = PlaybackQueueSource.Folder(folder.path))
            }
        }
    }

    /**
     * Android can end the process in the background and later bring the app back to where it was.
     * The open folder and the open player come from here; the player opens once its song is back,
     * unless something else was asked for meanwhile.
     */
    private fun restoreAndSaveOpenScreens() {
        if (savedStateHandle.get<Boolean>(SAVED_PLAYER_EXPANDED) == true) {
            fullPlayerRequest = viewModelScope.launch {
                withTimeoutOrNull(PLAYER_RESTORE_TIMEOUT_MS) { hasCurrentSongState.first { it } } ?: return@launch
                expandPlayerSheet()
            }
        }
        _sheetState.drop(1)
            .onEach { savedStateHandle[SAVED_PLAYER_EXPANDED] = it == PlayerSheetState.EXPANDED }
            .launchIn(viewModelScope)
        _playerUiState.map { it.currentFolderPath }
            .distinctUntilChanged()
            .onEach { savedStateHandle[SAVED_FOLDER_PATH] = it }
            .launchIn(viewModelScope)
    }

    fun setAlbumsListView(isList: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAlbumsListView(isList)
        }
    }

    fun setAlbumCardStyle(style: AlbumCardStyle) {
        viewModelScope.launch {
            userPreferencesRepository.setAlbumCardStyle(style)
        }
    }

    fun setPlaylistsGridView(isGrid: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setPlaylistsGridView(isGrid)
        }
    }

    val isPlaylistsGridCompact: StateFlow<Boolean> = userPreferencesRepository.isPlaylistsGridCompactFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    fun setPlaylistsGridCompact(isCompact: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setPlaylistsGridCompact(isCompact)
        }
    }

    val isPlaylistPickerGridView: StateFlow<Boolean> = userPreferencesRepository.isPlaylistPickerGridViewFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    fun setPlaylistPickerGridView(isGrid: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setPlaylistPickerGridView(isGrid)
        }
    }

    fun updateSearchFilter(filterType: SearchFilterType) {
        searchStateHolder.updateSearchFilter(filterType)
    }

    fun loadSearchHistory(limit: Int = 15) {
        searchStateHolder.loadSearchHistory(limit)
    }

    fun onSearchQuerySubmitted(query: String) {
        searchStateHolder.onSearchQuerySubmitted(query)
    }

    fun performSearch(query: String) {
        searchStateHolder.performSearch(query)
    }

    fun deleteSearchHistoryItem(query: String) {
        searchStateHolder.deleteSearchHistoryItem(query)
    }

    fun clearSearchHistory() {
        searchStateHolder.clearSearchHistory()
    }

    fun clearQueueExceptCurrent() {
        editQueue { controller ->
            val currentSongIndex = controller.currentMediaItemIndex
            val totalCount = controller.mediaItemCount
            if (currentSongIndex == C.INDEX_UNSET || totalCount <= 1) return@editQueue

            if (currentSongIndex + 1 < totalCount) {
                controller.removeMediaItems(currentSongIndex + 1, totalCount)
            }

            if (currentSongIndex > 0) {
                controller.removeMediaItems(0, currentSongIndex)
            }
        }
    }


    override fun onCleared() {
        // Captured before super.onCleared() so the owner checks below compare against the
        // exact scope this instance bound the singleton holders to.
        val ownerScope = viewModelScope
        val controllerToRelease = mediaController
        mediaControllerPlaybackListener?.let { listener ->
            controllerToRelease?.removeListener(listener)
            mediaControllerPlaybackListener = null
        }
        playbackStateHolder.clearMediaController(controllerToRelease)
        controllerToRelease?.release()
        mediaController = null
        mediaControllerFuture?.cancel(true)
        mediaControllerFuture = null
        super.onCleared()
        // The holder moves progress updates to the PlayerViewModel left bound, or stops them when
        // none is; stopping them here would freeze the seek bar of the surviving instance.
        playbackStateHolder.onCleared(ownerScope)
        // The listening session belongs to MusicService, which finalizes it on track end,
        // stop/unload and onDestroy. Finalizing here would split a session that keeps
        // playing in the background after the activity finishes.
        dailyMixStateHolder.onCleared(ownerScope)
        lyricsStateHolder.onCleared(ownerScope)
        themeStateHolder.onCleared(ownerScope)
        searchStateHolder.onCleared(ownerScope)
        libraryStateHolder.onCleared(ownerScope)
        sleepTimerStateHolder.onCleared(ownerScope)
        queueUndoStateHolder.onCleared()
        playlistDismissUndoStateHolder.onCleared()
    }

    fun setSleepTimer(durationMinutes: Int) {
        sleepTimerStateHolder.setSleepTimer(durationMinutes)
    }

    fun pauseSleepTimer() {
        sleepTimerStateHolder.pauseSleepTimer()
    }

    fun resumeSleepTimer() {
        sleepTimerStateHolder.resumeSleepTimer()
    }

    fun extendSleepTimer(minutes: Int) {
        sleepTimerStateHolder.extendSleepTimer(minutes)
    }

    fun playCounted(count: Int) {
        sleepTimerStateHolder.playCounted(count)
    }

    fun cancelCountedPlay() {
        sleepTimerStateHolder.cancelCountedPlay()
    }

    fun setEndOfTrackTimer(enable: Boolean) {
        val currentSongId = stablePlayerState.value.currentSong?.id
        sleepTimerStateHolder.setEndOfTrackTimer(enable, currentSongId)
    }

    fun cancelSleepTimer(overrideToastMessage: String? = null, suppressDefaultToast: Boolean = false) {
        sleepTimerStateHolder.cancelSleepTimer(overrideToastMessage, suppressDefaultToast)
    }

    fun dismissPlaylistAndShowUndo() {
        setMiniPlayerDismissing(false)
        collapsePlayerSheet()
        val dismissed = captureDismissedPlayback()
        queueStateHolder.updateQueueOrigin { QueueOrigin() }
        // Nothing that is still loading, attaching or waiting may bring the player back.
        dismissCount++
        queueGeneration++
        cancelPendingFullQueuePlayback()
        cancelPendingDirectPlayback()
        setPreparingSong(null)
        hideQueueItemUndoBar()
        playlistDismissUndoStateHolder.dismissPlaylistAndShowUndo(
            scope = viewModelScope,
            dismissed = dismissed,
            getUiState = { _playerUiState.value },
            updateUiState = { mutation -> _playerUiState.update(mutation) },
            clearPlayback = {
                mediaController?.stop()
                mediaController?.clearMediaItems()
            },
            clearStablePlaybackState = {
                playbackStateHolder.updateStablePlayerState {
                    it.withPlayState(playing = false).copy(currentSong = null, totalDuration = 0L)
                }
            },
            setCurrentPosition = { playbackStateHolder.setCurrentPosition(it) }
        )
    }

    private fun captureDismissedPlayback(): DismissedPlayback? {
        val playerState = playbackStateHolder.stablePlayerState.value
        val currentSong = playerState.currentSong ?: return null
        val queue = captureWholeQueue(currentSong)
        // A live stream has no position to come back to.
        val positionMs =
            if (RadioStationMedia.isStation(currentSong.id)) 0L else playbackStateHolder.currentPosition.value
        val originalQueue = queueStateHolder.originalQueueOrder
        val originalPlaylistIds = queueStateHolder.originalQueuePlaylistIds
        val songsRevision = queueLibraryRevision
        return DismissedPlayback(currentSong.id) {
            startPlayback {
                playbackStateHolder.updateStablePlayerState { it.copy(isShuffleEnabled = playerState.isShuffleEnabled) }
                queueStateHolder.setOriginalQueueOrder(originalQueue, originalPlaylistIds)
                internalPlaySongs(
                    queue = queue.queue,
                    startSong = currentSong,
                    startPositionMs = positionMs,
                    playWhenReady = playerState.playWhenReady,
                    loadQueue = queue.load
                )
            }
            queueLibraryRevision = songsRevision
        }
    }

    /**
     * The queue [currentSong] plays from, with the songs the player still lacks. It is read from
     * the player, because the queue shown follows an edit or a restored queue only a moment later.
     */
    private fun captureWholeQueue(currentSong: Song): QueueToAttach {
        attachingQueue?.takeIf { started -> started.queue.songs.any { it.id == currentSong.id } }?.let { return it }

        val uiState = _playerUiState.value
        val (name, source) = queueOrigin.value
        val shownQueue = uiState.currentPlaybackQueue
        val player = dualPlayerEngine.presentedPlayer
        val items = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val completeQueue = queueStateHolder.restoringQueue
        val currentIndex = player.currentMediaItemIndex
        val currentItem = items.getOrNull(currentIndex)?.takeIf { it.mediaId == currentSong.id }
            ?: return QueueToAttach(
                PlaybackQueue(
                    songs = shownQueue.takeIf { songs -> songs.any { it.id == currentSong.id } } ?: listOf(currentSong),
                    name = name,
                    source = source
                )
            )

        val isShown = completeQueue == null && items.size == shownQueue.size &&
            items.indices.all { items[it].mediaId == shownQueue[it].id }
        if (isShown) {
            return QueueToAttach(
                PlaybackQueue(
                    songs = shownQueue,
                    name = name,
                    source = source,
                    startIndex = currentIndex,
                    playlistIds = items.map(MediaItemBuilder::playlistIdOf),
                    queuedByHandAt = items.map(MediaItemBuilder::queuedByHandAtOf)
                )
            )
        }
        return QueueToAttach(
            queue = PlaybackQueue(
                songs = listOf(currentSong),
                name = name,
                source = source,
                playlistIds = listOf(MediaItemBuilder.playlistIdOf(currentItem)),
                queuedByHandAt = listOf(MediaItemBuilder.queuedByHandAtOf(currentItem))
            ),
            load = {
                val wholeQueue = completeQueue?.invoke(items) ?: items
                withContext(dispatchers.default) {
                    val songsById = songsOfQueue(wholeQueue)
                    val entries = wholeQueue.mapNotNull { item ->
                        val song = if (item === currentItem) currentSong else resolveSongFromMediaItem(item, songsById)
                        song?.let { item to it }
                    }
                    PlaybackQueue(
                        songs = entries.map { (_, song) -> song },
                        name = name,
                        source = source,
                        startIndex = entries.indexOfFirst { (item, _) -> item === currentItem },
                        playlistIds = entries.map { (item, _) -> MediaItemBuilder.playlistIdOf(item) },
                        queuedByHandAt = entries.map { (item, _) -> MediaItemBuilder.queuedByHandAtOf(item) }
                    )
                }
            }
        )
    }

    fun hideDismissUndoBar() {
        playlistDismissUndoStateHolder.hideDismissUndoBar { mutation ->
            _playerUiState.update(mutation)
        }
    }

    fun undoDismissPlaylist() {
        setMiniPlayerDismissing(false)
        playlistDismissUndoStateHolder.undoDismissPlaylist(
            scope = viewModelScope,
            getUiState = { _playerUiState.value },
            updateUiState = { mutation -> _playerUiState.update(mutation) },
            setSheetCollapsed = ::collapsePlayerSheet,
            emitToast = { message -> _toastEvents.emit(message) }
        )
    }

    fun getSongUrisForGenre(genreId: String): Flow<List<String>> {
        return musicRepository.getMusicByGenre(genreId).map { songs ->
            songs.take(4).mapNotNull { it.albumArtUriString?.takeIf { uri -> uri.isNotBlank() } }
        }
    }

    fun showSortingSheet() {
        libraryTabsStateHolder.showSortingSheet(_isSortingSheetVisible)
    }

    fun hideSortingSheet() {
        libraryTabsStateHolder.hideSortingSheet(_isSortingSheetVisible)
    }

    fun onLibraryTabSelected(tabIndex: Int) {
        libraryTabsStateHolder.onLibraryTabSelected(
            tabIndex = tabIndex,
            libraryTabs = libraryTabsFlow.value,
            loadedTabs = _loadedTabs,
            currentLibraryTabId = _currentLibraryTabId,
            saveLastTabIndex = { index -> userPreferencesRepository.saveLastLibraryTabIndex(index) },
            scope = viewModelScope,
            loadFolders = libraryStateHolder::startObservingFolders
        )
    }

    fun saveLibraryTabsOrder(tabs: List<String>) {
        viewModelScope.launch {
            val orderJson = Json.encodeToString(tabs)
            userPreferencesRepository.saveLibraryTabsOrder(orderJson)
        }
    }

    fun resetLibraryTabsOrder() {
        viewModelScope.launch {
            userPreferencesRepository.resetLibraryTabsOrder()
        }
    }

    fun selectSongForInfo(song: Song) {
        _selectedSongForInfo.value = song
        viewModelScope.launch {
            val hydrated = withContext(dispatchers.io) {
                musicRepository.getSong(song.id).first()
            } ?: return@launch
            if (_selectedSongForInfo.value?.id == song.id) {
                _selectedSongForInfo.value = hydrated
            }
        }
    }

    private fun loadLyricsForCurrentSong() {
        loadLyrics(playbackStateHolder.stablePlayerState.value.currentSong ?: return)
    }

    private fun loadLyrics(song: Song) {
        // Loading them can ask an online service, so songs that play while nobody looks go without.
        areLyricsDue = !isMainActivityStarted.value
        if (!areLyricsDue) lyricsStateHolder.loadLyricsForSong(song, lyricsSourcePreference.value)
    }

    /**
     * Writes [changes] to the files of [songs] while [bulkTagEditProgress] counts them. [onStarted]
     * runs once the user has given access to the files; until then the form and the selection are
     * still needed. A refusal after some of several dialogs leaves the remaining songs unedited.
     */
    fun saveBatchMetadata(
        songs: List<Song>,
        changes: SongTagChanges,
        onStarted: () -> Unit = multiSelectionStateHolder::clearSelection
    ) {
        viewModelScope.launch {
            val editableSongs = songs.withEditableTags(context.dataDir)
            if (editableSongs.isEmpty()) {
                _toastEvents.emit(context.getString(R.string.metadata_error_unsupported_source))
                return@launch
            }
            // Every song would refuse them, after the form with what the user typed is gone.
            changes.validated().exceptionOrNull()?.let { error ->
                _toastEvents.emit(
                    (error as? InvalidTagsException)?.text(context) ?: context.getString(R.string.batch_edit_failed)
                )
                return@launch
            }

            var heldUris = emptyList<Uri>()
            val isAccepted = bulkTagEditor.edit(
                changes = changes,
                prepare = {
                    val uris = findAudioUris(editableSongs, findMoved = false)
                    val access = askForFiles(
                        editableSongs, uris, MediaStorePermissionHelper::createWriteRequestIntentSender
                    )
                    if (access.granted.isEmpty() && access.refused.isNotEmpty()) {
                        _toastEvents.emit(context.getString(R.string.player_permission_denied_edit_files))
                        null
                    } else {
                        // The edit goes on when the app is closed, and the access has to as well.
                        heldUris = access.granted.map { uris.getValue(it.id) }
                        withContext(dispatchers.io) { MediaStorePermissionHelper.holdWriteAccess(context, heldUris) }
                        onStarted()
                        // Files nobody could ask about may still be writable. If not, they count as failed.
                        access.granted + access.unavailable
                    }
                },
                onFinished = { result ->
                    withContext(dispatchers.io) { MediaStorePermissionHelper.releaseWriteAccess(context, heldUris) }
                    showEditedSongs(withLatestTags(result.edited), hasLyrics = false)
                    if (result.isLibraryOutdated) syncManager.incrementalSync()
                    _toastEvents.emit(
                        bulkEditMessage(editedCount = result.edited.size, requestedCount = editableSongs.size)
                    )
                }
            )
            // While the other edit still waits for its dialog, this is a second tap on Save.
            if (!isAccepted && bulkTagEditProgress.value != null) {
                _toastEvents.emit(context.getString(R.string.bulk_tag_edit_already_running))
            }
        }
    }

    private fun bulkEditMessage(editedCount: Int, requestedCount: Int): String = when (editedCount) {
        0 -> context.getString(R.string.batch_edit_failed)
        requestedCount ->
            context.resources.getQuantityString(R.plurals.bulk_tag_edit_done, editedCount, editedCount)
        else -> context.getString(R.string.batch_edit_partial_success, editedCount, requestedCount)
    }

    /**
     * [edited] with the tags the library has now, but without lyrics. A song can have been edited on
     * its own after the bulk edit was done with it.
     */
    private suspend fun withLatestTags(edited: List<EditedSong>): List<EditedSong> {
        val latest = musicRepository.getSongsByIdsOnce(edited.map { it.after.id }).associateBy { it.id }
        return edited.map { edit -> EditedSong(edit.before, latest[edit.after.id] ?: edit.after) }
    }

    /**
     * Shows the new tags of [edited] songs in the library, the queue and the player. Without
     * [hasLyrics] the lyrics did not change and are not known here.
     */
    private suspend fun showEditedSongs(edited: List<EditedSong>, hasLyrics: Boolean) {
        if (edited.isEmpty()) return
        val songs = edited.associate { it.after.id to it.after }
        fun updated(song: Song?): Song? =
            songs[song?.id]?.let { if (hasLyrics) it else it.copy(lyrics = song?.lyrics) }

        libraryStateHolder.updateSongs(songs)
        // The queue shows no lyrics; see updateSongInStates.
        val queueSongs = songs.mapValues { (_, song) -> song.copy(lyrics = null) }
        _playerUiState.update { it.copy(currentPlaybackQueue = it.currentPlaybackQueue.replaceSongs(queueSongs)) }
        playbackStateHolder.updateStablePlayerState { state ->
            updated(state.currentSong)?.let { state.copy(currentSong = it) } ?: state
        }
        _selectedSongForInfo.update { selected -> updated(selected) ?: selected }
        showInQueue(songs)

        val replacedCovers = edited
            .filter { it.before.albumArtUriString != it.after.albumArtUriString }
            .mapNotNullTo(LinkedHashSet()) { it.before.albumArtUriString?.takeIf(String::isNotBlank) }
        withContext(dispatchers.io) {
            replacedCovers.chunked(SONG_ID_QUERY_CHUNK_SIZE).forEach { albumArtThemeDao.deleteThemesByUris(it) }
        }
    }

    /** Puts the new tags of [songs] on their entries in the queue, or in the saved one. */
    private suspend fun showInQueue(songs: Map<String, Song>) {
        queueEditMutex.withLock {
            do {
                awaitWholeQueue()
                val player = dualPlayerEngine.masterPlayerOrNull?.let { dualPlayerEngine.presentedPlayer }
                if (player == null || player.mediaItemCount == 0) {
                    userPreferencesRepository.updatePlaybackQueueSnapshot { it.withUpdatedSongs(songs) }
                    return
                }
                val isUpdated = updateQueuedSongs(songs, dispatchers.default) { dualPlayerEngine.presentedPlayer }
            } while (!isUpdated)
        }
    }

    fun editSongMetadata(song: Song, changes: SongTagChanges) {
        viewModelScope.launch {
            val access = askForFiles(
                listOf(song),
                findAudioUris(listOf(song), findMoved = false),
                MediaStorePermissionHelper::createWriteRequestIntentSender
            )
            if (access.refused.isNotEmpty()) {
                _toastEvents.emit(context.getString(R.string.player_permission_denied_edit_this_file))
            } else {
                performMetadataEdit(song, changes)
            }
        }
    }

    /**
     * Asks the user for write access to songs that an interrupted save left cut off, when the
     * app can no longer write to them (its write access for the edit ended with the process),
     * and restores them once it is granted. Each song is asked about once per ViewModel.
     */
    private suspend fun offerToRestoreInterruptedSaves() {
        val awaitingAccess = metadataEditStateHolder.songsAwaitingWriteAccess
        awaitingAccess.collect {
            val isGranted = consentPrompt.ask {
                // Fewer songs may need it by the time earlier dialogs are answered.
                val uris = awaitingAccess.first()
                if (uris.all { it.toString() in askedInterruptedSaveRestoreUris }) return@ask null
                val request = withContext(dispatchers.io) {
                    MediaStorePermissionHelper.createWriteRequestIntentSender(context, uris)
                } ?: return@ask null
                uris.mapTo(askedInterruptedSaveRestoreUris) { it.toString() }
                // The message explains the dialog, so it must not be emitted before the UI listens.
                _toastEvents.subscriptionCount.first { it > 0 }
                _toastEvents.emit(context.getString(R.string.metadata_restore_permission_prompt))
                request
            } ?: return@collect
            val message = when {
                !isGranted -> R.string.metadata_restore_permission_denied
                metadataEditStateHolder.resumeInterruptedWriteBacks().stillPending == 0 -> R.string.metadata_restore_done
                else -> R.string.metadata_restore_incomplete
            }
            _toastEvents.emit(context.getString(message))
        }
    }

    /**
     * Saves [lyrics] next to [song]. An existing file goes to [lyricsFileToReplace] instead, and a
     * song without a folder of its own, or in one the app can't write to, to [lyricsFileRequest].
     */
    fun saveLyricsToFile(song: Song, lyrics: Lyrics, format: LyricsFileFormat) {
        viewModelScope.launch {
            val content = withContext(dispatchers.default) { LyricsUtils.toLrcString(lyrics, format) }
            val save = LyricsFileSave(song, content)
            if (content.isEmpty()) {
                _toastEvents.emit(context.getString(R.string.no_lyrics_to_save))
            } else if (hasOwnFolder(song)) {
                writeLyricsFile(save, replaceExisting = false)
            } else {
                askForLyricsFile(save)
            }
        }
    }

    private suspend fun askForLyricsFile(save: LyricsFileSave) {
        lyricsSaveWithoutFolder = save
        _lyricsFileRequest.emit(shareFileName(save.song.title, extension = "lrc"))
    }

    /** A server song has no folder on this device, and a copy in the app's storage none the user can open. */
    private suspend fun hasOwnFolder(song: Song): Boolean =
        SongAction.SAVE_LYRICS_NEXT_TO_FILE in song.actionsIn(context.dataDir) &&
            withContext(dispatchers.io) { File(song.path).parentFile?.isDirectory == true }

    /** The answer to [lyricsFileRequest]; null when the user picked no place. */
    fun onLyricsFileChosen(uri: Uri?) {
        val save = lyricsSaveWithoutFolder
        lyricsSaveWithoutFolder = null
        if (uri == null) return
        viewModelScope.launch {
            val message = try {
                withContext(dispatchers.io) {
                    // The lyrics are gone when the process died while the file picker was open.
                    val content = save?.content ?: throw IOException("No lyrics are waiting for a file")
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("The chosen file can't be written")
                    output.use { it.write(content.toByteArray()) }
                }
                R.string.lyrics_saved_successfully
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to save lyrics to the chosen file")
                R.string.lyrics_save_failed
            }
            _toastEvents.emit(context.getString(message))
        }
    }

    fun dismissLyricsFileReplacement() {
        _lyricsFileToReplace.value = null
    }

    fun confirmLyricsFileReplacement() {
        val save = _lyricsFileToReplace.value ?: return
        _lyricsFileToReplace.value = null
        viewModelScope.launch {
            val isGranted = consentPrompt.ask {
                withContext(dispatchers.io) {
                    val file = LyricsFile.nextTo(save.song.path)
                    if (!file.exists() || file.canWrite()) {
                        null
                    } else {
                        MediaStorePermissionHelper.getMediaStoreUri(context, file.absolutePath)
                            ?.let { MediaStorePermissionHelper.createWriteRequestIntentSender(context, listOf(it)) }
                    }
                }
            }
            if (isGranted == false) {
                _toastEvents.emit(context.getString(R.string.player_permission_denied_save_lyrics))
            } else {
                writeLyricsFile(save, replaceExisting = true)
            }
        }
    }

    private suspend fun writeLyricsFile(save: LyricsFileSave, replaceExisting: Boolean) {
        val written = try {
            withContext(dispatchers.io) {
                LyricsFile.write(LyricsFile.nextTo(save.song.path), save.content, replaceExisting)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Android lets apps create such files only in some folders, like Music and Download.
            Timber.w(e, "Could not save lyrics next to the song")
            askForLyricsFile(save)
            return
        }
        if (!written) {
            _lyricsFileToReplace.value = save
            return
        }
        _toastEvents.emit(context.getString(R.string.lyrics_saved_successfully))
        if (playbackStateHolder.stablePlayerState.value.currentSong?.id == save.song.id) {
            loadLyricsForCurrentSong()
        }
    }

    private suspend fun performMetadataEdit(song: Song, changes: SongTagChanges) {
        val result = metadataEditStateHolder.saveMetadata(song, changes)

        if (result.success && result.updatedSong != null) {
            showEditedSongs(listOf(EditedSong(before = song, after = result.updatedSong)), hasLyrics = true)
            if (changes.lyrics != null) {
                playbackStateHolder.updateStablePlayerState { state ->
                    if (state.currentSong?.id == song.id) state.copy(lyrics = result.parsedLyrics) else state
                }
            }
            _toastEvents.emit(context.getString(R.string.metadata_updated_successfully))
        } else {
            val errorMessage = result.getUserFriendlyErrorMessage()
            Timber.tag("PlayerViewModel").w("Metadata edit failed: ${result.error}")
            if (result.error == MetadataEditError.LIBRARY_OUTDATED) syncManager.incrementalSync()
            _toastEvents.emit(errorMessage)
        }
    }

    /** Whether the cover of [song] could be read and its colors were made again. */
    suspend fun forceRegenerateAlbumPaletteForSong(song: Song): Boolean {
        val albumArtUri = song.albumArtUriString?.takeIf { it.isNotBlank() } ?: return false
        return themeStateHolder.regenerateColorScheme(albumArtUri) != null
    }



    private fun updateSongInStates(updatedSong: Song, newLyrics: Lyrics? = null) {
        val currentQueue = _playerUiState.value.currentPlaybackQueue
        // The queue shows no lyrics. Leaving them out keeps the list, and the carousel built from
        // it, as they are when a song only got its saved lyrics.
        val updatedQueue = currentQueue.replaceSongs(mapOf(updatedSong.id to updatedSong.copy(lyrics = null)))

        if (updatedQueue !== currentQueue) {
            _playerUiState.update { it.copy(currentPlaybackQueue = updatedQueue) }
        }

        playbackStateHolder.updateStablePlayerState { state ->
            if (state.currentSong?.id != updatedSong.id) return@updateStablePlayerState state
            state.copy(currentSong = updatedSong, lyrics = newLyrics ?: state.lyrics)
        }
    }

    /**
     * Fetches the lyrics for the current song from the remote service.
     */
    /**
     * Fetches the lyrics for the current song from the remote service.
     */
    fun fetchLyricsForCurrentSong(forcePickResults: Boolean = false) {
        val currentSong = stablePlayerState.value.currentSong ?: return
        lyricsStateHolder.fetchLyricsForSong(currentSong, forcePickResults, lyricsSourcePreference.value) { resId ->
            context.getString(resId)
        }
    }

    /**
     * Manual search lyrics using query provided by user (title and artist)
     */
    fun searchLyricsManually(title: String, artist: String? = null) {
        lyricsStateHolder.searchLyricsManually(title, artist)
    }

    fun acceptLyricsSearchResultForCurrentSong(result: LyricsSearchResult) {
        val currentSong = stablePlayerState.value.currentSong ?: return
        lyricsStateHolder.acceptLyricsSearchResult(result, currentSong)
    }

    fun resetLyricsForCurrentSong() {
        val songId = stablePlayerState.value.currentSong?.id ?: return
        playbackStateHolder.updateStablePlayerState { state -> state.copy(lyrics = null) }
        lyricsStateHolder.resetLyrics(songId)
    }

    fun resetAllLyrics() {
        playbackStateHolder.updateStablePlayerState { state -> state.copy(lyrics = null) }
        lyricsStateHolder.resetAllLyrics()
    }

    /** Shows and saves lyrics imported from a file for the song [songId]. */
    fun importLyricsFromFile(songId: String, validatedImport: ValidatedLyricsImport) {
        val currentSong = stablePlayerState.value.currentSong
        lyricsStateHolder.importLyricsFromFile(songId, validatedImport, currentSong)
    }



    /**
     * Resets the lyrics search state to Idle.
     */
    fun resetLyricsSearchState() {
        lyricsStateHolder.resetSearchState()
    }

    fun playSong(song: Song) {
        playSongs(listOf(song), song)
        _sheetState.value = PlayerSheetState.EXPANDED
    }

    fun prepareBenchmarkPlayerFromLibrary() {
        viewModelScope.launch {
            repeat(90) { attempt ->
                val controllerReady = mediaController != null
                val songs = withContext(dispatchers.io) {
                    musicRepository.getAllSongsOnce()
                }
                Timber.tag("PixelPlayerBenchmark").i(
                    "prepare player attempt=$attempt controllerReady=$controllerReady songs=${songs.size}"
                )
                if (controllerReady && songs.isNotEmpty()) {
                    playSongs(songs, songs.first(), "Benchmark Player")
                    delay(700L)
                    collapsePlayerSheet()
                    Timber.tag("PixelPlayerBenchmark").i("Benchmark player prepared with ${songs.first().title}")
                    return@launch
                }
                delay(500L)
            }
            Timber.tag("PixelPlayerBenchmark").w("Unable to prepare benchmark player from library")
        }
    }

    val customGenres: StateFlow<Set<String>> = userPreferencesRepository.customGenresFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet()
        )

    val customGenreIcons: StateFlow<Map<String, Int>> = userPreferencesRepository.customGenreIconKeysFlow
        .map(GenreIconProvider::iconsFor)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap()
        )

    val isGenreGridView: StateFlow<Boolean> = userPreferencesRepository.isGenreGridViewFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    fun toggleGenreViewMode() {
        viewModelScope.launch {
            userPreferencesRepository.setGenreGridView(!isGenreGridView.value)
        }
    }

    fun setGenreGridView(isGrid: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setGenreGridView(isGrid)
        }
    }

    fun addCustomGenre(genre: String, iconResId: Int? = null) {
        viewModelScope.launch {
            userPreferencesRepository.addCustomGenre(genre, iconResId?.let(GenreIconProvider::keyOf))
        }
    }
}

internal fun Song.withRepositoryHydration(repositorySong: Song): Song {
    if (id != repositorySong.id) return this

    return repositorySong.copy(
        contentUriString = repositorySong.contentUriString.ifBlank { contentUriString },
        albumArtUriString = repositorySong.albumArtUriString?.takeIf { it.isNotBlank() } ?: albumArtUriString,
        duration = repositorySong.duration.takeIf { it > 0L } ?: duration,
        lyrics = repositorySong.lyrics ?: lyrics
    )
}

/**
 * The song with the cover of its queue item. When both name the same local cover the song keeps
 * its own URI: the item still has the cover revision it was queued with.
 */
internal fun Song.withQueueItemArtwork(itemArtworkUri: String?): Song {
    val ownCoverId = albumArtUriString?.let(LocalArtworkUri::parseSongId)
    val isSameCover = itemArtworkUri == albumArtUriString ||
        (ownCoverId != null && itemArtworkUri?.let(LocalArtworkUri::parseSongId) == ownCoverId)
    return if (isSameCover) this else copy(albumArtUriString = itemArtworkUri)
}

/**
 * Whether looking up lyrics again can find something [previousSong] could not. Learning where the
 * song's file is always can: its tag or the file next to it may rank above what was found so far.
 * New saved lyrics only matter to a song that has none; a running lookup reads them by itself.
 */
internal fun Song.improvesLyricsLookupComparedTo(
    previousSong: Song,
    hasLyrics: Boolean,
    isLookupRunning: Boolean
): Boolean {
    val locatesFile = (previousSong.path.isBlank() && path.isNotBlank()) ||
        (previousSong.contentUriString.isBlank() && contentUriString.isNotBlank())
    return locatesFile ||
        (!hasLyrics && !isLookupRunning && !lyrics.isNullOrBlank() && lyrics != previousSong.lyrics)
}

/**
 * Resolves the index of the starting song in [songsToPlay]. Honors [explicitStartIndex] when it
 * points to [startSongId] so index-based play queues with repeated songs resume at the exact copy.
 */
internal fun resolvePlaybackStartIndex(
    songsToPlay: List<Song>,
    startSongId: String,
    explicitStartIndex: Int? = null
): Int {
    if (explicitStartIndex != null &&
        explicitStartIndex in songsToPlay.indices &&
        songsToPlay[explicitStartIndex].id == startSongId
    ) {
        return explicitStartIndex
    }
    return songsToPlay.indexOfFirst { it.id == startSongId }.takeIf { it >= 0 } ?: 0
}
