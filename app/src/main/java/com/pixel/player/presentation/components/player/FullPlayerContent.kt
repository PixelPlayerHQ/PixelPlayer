package com.pixel.player.presentation.components.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import com.pixel.player.data.model.Lyrics
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.presentation.components.isOverflowing
import com.pixel.player.presentation.components.verticalScrollIfNeeded
import com.pixel.player.data.model.actionsIn
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.AudioBookmarksViewModel
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.res.stringResource
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.pixel.player.R
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongAction
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.actionsIn
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.presentation.radio.RadioLiveProgressSection
import com.pixel.player.data.preferences.AlbumArtQuality
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.data.preferences.FullPlayerLoadingTweaks
import com.pixel.player.data.preferences.NowPlayingControlsPreferences
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.data.preferences.PlayerLayout
import com.pixel.player.data.preferences.PlayerToolbarButton
import com.pixel.player.presentation.components.AlbumCarouselSection
import com.pixel.player.presentation.components.AutoScrollingTextOnDemand
import com.pixel.player.presentation.components.LINE_FOCUS_MS
import com.pixel.player.presentation.components.LocalMaterialTheme
import com.pixel.player.presentation.components.LyricsSheet
import com.pixel.player.presentation.components.ReplaceLyricsFileDialog
import com.pixel.player.presentation.components.focusReachableWhile
import com.pixel.player.presentation.components.scoped.rememberSmoothProgress
import com.pixel.player.presentation.components.subcomps.ExplicitBadge
import com.pixel.player.presentation.components.subcomps.FetchLyricsDialog
import com.pixel.player.presentation.viewmodel.LyricsSearchUiState
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.LyricsFile
import com.pixel.player.utils.LyricsImportFailureReason
import com.pixel.player.utils.LyricsImportSecurity
import com.pixel.player.utils.LyricsImportValidationResult
import com.pixel.player.utils.ValidatedLyricsImport
import com.pixel.player.utils.formatDuration
import com.pixel.player.utils.formatRemainingTime
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.roundToLong
import com.pixel.player.presentation.components.player.seekbar.PlayerSeekbar
import com.pixel.player.presentation.components.player.seekbar.rememberSeekbarScrub
import com.pixel.player.presentation.components.ToggleSegmentButton
import com.pixel.player.presentation.components.WavySliderExpressive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.utils.rememberPickerLauncher
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel

private const val SKIP_COMMAND_GUARD_MS = 96L

private enum class SkipDirection { PREVIOUS, NEXT }

private suspend fun validateLyricsImport(
    context: Context,
    uri: Uri
): LyricsImportValidationResult = withContext(Dispatchers.IO) {
    val contentResolver = context.contentResolver

    var fileName = ""
    var fileSize: Long? = null
    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
        if (cursor.moveToFirst()) {
            fileName = if (nameIndex != -1) cursor.getString(nameIndex) else ""
            fileSize = if (sizeIndex != -1 && !cursor.isNull(sizeIndex)) {
                cursor.getLong(sizeIndex)
            } else {
                null
            }
        }
    }

    contentResolver.openInputStream(uri)?.use { inputStream ->
        LyricsImportSecurity.validateImportedLyricsFile(
            fileName = fileName,
            mimeType = contentResolver.getType(uri),
            inputStream = inputStream,
            reportedSizeBytes = fileSize
        )
    } ?: LyricsImportValidationResult.Invalid(LyricsImportFailureReason.EMPTY_CONTENT)
}

enum class FoldableRightPane {
    QUEUE,
    LYRICS
}

@androidx.annotation.OptIn(UnstableApi::class)
@SuppressLint("StateFlowValueCalledInComposition")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerContent(
    currentSong: Song?,
    currentPlaybackQueue: ImmutableList<Song>,
    queueSource: QueueSource,
    nowPlayingControls: NowPlayingControlsPreferences = NowPlayingControlsPreferences(),
    /** Whether the blurred cover shows behind the player instead of its plain background. */
    isOnCoverBackdrop: Boolean = false,
    currentMediaItemIndex: Int = -1,
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    allowRealtimeUpdates: Boolean = true,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    carouselStyle: String,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean = false,
    playerViewModel: PlayerViewModel,
    currentPositionProvider: () -> Long,
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean,
    showPauseButtonProvider: () -> Boolean,
    isFavoriteProvider: () -> Boolean,
    repeatModeProvider: () -> Int,
    isShuffleEnabledProvider: () -> Boolean,
    totalDurationProvider: () -> Long,
    lyricsProvider: () -> Lyrics? = { null }, 
    isOutputConnecting: Boolean = false,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCollapse: () -> Unit,
    onShowQueueClicked: () -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onSongInfoClick: (song: Song, queueIndex: Int) -> Unit = { _, _ -> },
    onEqualizerClick: () -> Unit = {},
    onVisualizerClick: () -> Unit = {},
    onQueueSourceClick: (PlaybackQueueSource) -> Unit = {},
    panels: PlayerPanelState = rememberPlayerPanelState()
) {
    var retainedSong by remember { mutableStateOf(currentSong) }
    LaunchedEffect(currentSong?.id) {
        if (currentSong != null) {
            retainedSong = currentSong
        }
    }

    val song = currentSong ?: retainedSong ?: return
    var foldableRightPane by panels::sidePane
    var showSongInfoBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showAddToPlaylistSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by panels::isLyricsSheetOpen
    val lyricsSheetVisibility = remember { MutableTransitionState(showLyricsSheet) }
    lyricsSheetVisibility.targetState = showLyricsSheet
    val isCoveredByLyrics by remember {
        derivedStateOf { lyricsSheetVisibility.isIdle && lyricsSheetVisibility.currentState }
    }
    val allowMotion = allowRealtimeUpdates && !isCoveredByLyrics
    val isTitleScrollingProvider = remember(isPlayingProvider) {
        { isPlayingProvider() && !isCoveredByLyrics }
    }
    var showArtistPicker by rememberSaveable { mutableStateOf(false) }
    var bookmarkDraft by rememberSaveable { mutableStateOf<BookmarkDraft?>(null) }
    var showAudioOutputSheet by rememberSaveable { mutableStateOf(false) }
    var showAudioInfoSheet by rememberSaveable { mutableStateOf(false) }
    var showTimerSheet by rememberSaveable { mutableStateOf(false) }
    
    val lyricsSearchUiState by playerViewModel.lyricsSearchUiState.collectAsStateWithLifecycle()

    val fullPlayerSlice by playerViewModel.fullPlayerSlice.collectAsStateWithLifecycle()
    val currentSongArtists = fullPlayerSlice.currentSongArtists
    val lyricsSyncOffset = fullPlayerSlice.lyricsSyncOffset
    val albumArtQuality = fullPlayerSlice.albumArtQuality
    val playbackAudioMetadata = fullPlayerSlice.audioMetadata
    val showPlayerFileInfo = fullPlayerSlice.showPlayerFileInfo
    val immersiveLyricsEnabled = fullPlayerSlice.immersiveLyricsEnabled
    val immersiveLyricsTimeout = fullPlayerSlice.immersiveLyricsTimeout
    val isImmersiveTemporarilyDisabled = fullPlayerSlice.isImmersiveTemporarilyDisabled
    val isExternalOutputActive = false
    val audioQualityInfo = remember(song, playbackAudioMetadata) {
        // Decoder-reported values win once they belong to this song; the library scan fills gaps.
        val decoded = playbackAudioMetadata.takeIf { it.mediaId == song.id }
        AudioQualityInfo(
            mimeType = decoded?.mimeType ?: song.mimeType,
            bitrate = decoded?.bitrate ?: song.bitrate,
            sampleRate = decoded?.sampleRate ?: song.sampleRate,
            bitDepth = decoded?.bitDepth,
            channelCount = decoded?.channelCount,
            filePath = song.path.takeIf { !song.contentUriString.startsWith("http") },
            isCueTrack = song.isCueTrack
        )
    }
    val isAudioQualityFromDecoder =
        playbackAudioMetadata.mediaId == song.id && playbackAudioMetadata.mimeType != null
    val isTimerActive by remember(playerViewModel) {
        playerViewModel.activeTimerValueDisplay
            .map { it != null }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val isEndOfTrackTimerActive by playerViewModel.isEndOfTrackTimerActive.collectAsStateWithLifecycle()
    val navigationBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val queueGestureBottomExclusion = maxOf(20.dp, navigationBarBottomInset + 8.dp)
    val queueGestureBottomExclusionPx = with(LocalDensity.current) {
        queueGestureBottomExclusion.toPx()
    }

    var showFetchLyricsDialog by rememberSaveable { mutableStateOf(false) }
    val embeddedLyricsIssue by playerViewModel.embeddedLyricsIssue.collectAsStateWithLifecycle()
    LaunchedEffect(embeddedLyricsIssue) {
        // The next song's lyrics turned out unreadable, which has a dialog of its own.
        if (embeddedLyricsIssue != null) showFetchLyricsDialog = false
    }

    val context = LocalContext.current
    val fileImportScope = rememberCoroutineScope()
    val filePickerLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? ->
            uri?.let {
                fileImportScope.launch {
                    try {
                        val validation = validateLyricsImport(context, it)
                        val validatedImport: ValidatedLyricsImport = when (validation) {
                            is LyricsImportValidationResult.Valid -> validation.value
                            is LyricsImportValidationResult.Invalid -> {
                                playerViewModel.sendToast(
                                    context.getString(LyricsImportSecurity.messageFor(validation.reason))
                                )
                                return@launch
                            }
                        }

                        val currentSongId = currentSong?.id
                        if (currentSongId == null) {
                            playerViewModel.sendToast(context.getString(R.string.lyrics_import_error_no_song))
                            return@launch
                        }

                        playerViewModel.importLyricsFromFile(currentSongId, validatedImport)
                        showFetchLyricsDialog = false
                        showLyricsSheet = true
                    } catch (e: Exception) {
                        Timber.e(e, "Error reading imported lyrics file")
                        playerViewModel.sendToast(context.getString(R.string.lyrics_import_error_read))
                    }
                }
            }
        }
    )

    val totalDurationValue = totalDurationProvider()

    val playerOnBaseColor = LocalMaterialTheme.current.onPrimaryContainer
    val playerAccentColor = LocalMaterialTheme.current.primary
    val playerOnAccentColor = LocalMaterialTheme.current.onPrimary
    val playerSecondaryColor = if (isOnCoverBackdrop) {
        playerOnBaseColor
    } else {
        playerOnBaseColor.copy(alpha = SecondaryOnPrimaryContainerAlpha)
    }
    val playerBackground = LocalMaterialTheme.current.primaryContainer
    val transportPlayPauseColors = playPauseButtonColors(
        colorScheme = LocalMaterialTheme.current,
        backgroundLuminance = if (isOnCoverBackdrop) {
            backdropLuminanceRange(playerBackground)
        } else {
            playerBackground.luminance().let { it..it }
        }
    )
    val transportSkipColors = expressiveSkipButtonColors(LocalMaterialTheme.current)
    val transportSkipButtonColors = TransportButtonColors(
        container = playerAccentColor,
        content = playerOnAccentColor
    )
    val progressActiveColor = playerOnBaseColor

    val placeholderColor = playerOnBaseColor.copy(alpha = 0.1f)
    val placeholderOnColor = playerOnBaseColor.copy(alpha = 0.2f)

    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val isMediumOrExpandedWidth =
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val isCompactHeight =
        !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val screenWidthDp = LocalWindowInfo.current.containerDpSize.width
    val canFitTwoPanes = screenWidthDp >= 660.dp

    val isFoldableTwoPane = isMediumOrExpandedWidth && !isCompactHeight && canFitTwoPanes
    val isCompactLandscape = isLandscape && isCompactHeight
    // Too short for a cover above the controls, such as half of a phone's screen.
    val isTooShortForCover = !isFoldableTwoPane && !isCompactLandscape &&
        LocalWindowInfo.current.containerDpSize.height < 400.dp + 80.dp * LocalDensity.current.fontScale
    val controlsScroll = rememberScrollState()
    val sectionGates = remember { SectionGates() }

    val playerLayoutViewModel: PlayerLayoutViewModel = hiltViewModel()
    val playerLayout by playerLayoutViewModel.preferences.collectAsStateWithLifecycle()
    val isExpressive = playerLayout?.layout == PlayerLayout.EXPRESSIVE &&
        fitsExpressivePlayer(LocalWindowInfo.current.containerDpSize, LocalDensity.current.fontScale)
    val isSquareCover = playerLayout?.squareCover == true
    // The top bar is on a darkened part of the cover then, whatever the theme.
    val isCoverUnderTopBar = isExpressive && !isSquareCover
    val topBarContentColor = if (isCoverUnderTopBar) Color.White else playerOnBaseColor
    val topBarSecondaryColor = if (isCoverUnderTopBar) {
        Color.White.copy(alpha = SecondaryOnPrimaryContainerAlpha)
    } else {
        playerSecondaryColor
    }
    val topBarButtonColor = playerOnAccentColor.copy(alpha = if (isCoverUnderTopBar) 0.9f else 0.7f)
    LightStatusBarIcons(active = isCoverUnderTopBar && allowRealtimeUpdates && !showLyricsSheet)

    val onLyricsClick = {
        if (isFoldableTwoPane) {
            foldableRightPane = if (foldableRightPane == FoldableRightPane.LYRICS) {
                null
            } else {
                FoldableRightPane.LYRICS
            }
        } else {
            val isLoading = playerViewModel.stablePlayerState.value.isLoadingLyrics
            if (lyricsButtonOpensSearch(lyricsProvider(), isLoading)) {
                showFetchLyricsDialog = true
            } else {
                showLyricsSheet = true
            }
        }
    }

    // Lyrics that turn up take the place of the search for them.
    val showFoundLyrics by rememberUpdatedState {
        if (showFetchLyricsDialog) {
            showFetchLyricsDialog = false
            if (!isFoldableTwoPane) showLyricsSheet = true
            playerViewModel.resetLyricsSearchState()
        }
    }
    LaunchedEffect(lyricsProvider) {
        snapshotFlow { lyricsProvider().hasText() }
            .drop(1)
            .collect { hasLyrics -> if (hasLyrics) showFoundLyrics() }
    }

    if (showFetchLyricsDialog) {
        MaterialTheme(
            colorScheme = LocalMaterialTheme.current,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            FetchLyricsDialog(
                uiState = lyricsSearchUiState,
                currentSong = song,
                onConfirm = { forcePick ->
                    playerViewModel.fetchLyricsForCurrentSong(forcePick)
                },
                onPickResult = { result ->
                    playerViewModel.acceptLyricsSearchResultForCurrentSong(result)
                },
                onManualSearch = { title, artist ->
                    playerViewModel.searchLyricsManually(title, artist)
                },
                onDismiss = {
                    showFetchLyricsDialog = false
                    playerViewModel.resetLyricsSearchState()
                },
                onImport = {
                    filePickerLauncher.launch(com.pixel.player.utils.LyricsImportSecurity.pickerMimeTypes())
                }
            )
        }
    }

    val lyricsFileToReplace by playerViewModel.lyricsFileToReplace.collectAsStateWithLifecycle()
    lyricsFileToReplace?.let { save ->
        MaterialTheme(
            colorScheme = LocalMaterialTheme.current,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            ReplaceLyricsFileDialog(
                fileName = LyricsFile.nextTo(save.song.path).name,
                onReplace = playerViewModel::confirmLyricsFileReplacement,
                onDismiss = playerViewModel::dismissLyricsFileReplacement
            )
        }
    }

    bookmarkDraft?.let { draft ->
        val bookmarksViewModel: AudioBookmarksViewModel = hiltViewModel()
        MaterialTheme(
            colorScheme = LocalMaterialTheme.current,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            AddBookmarkDialog(
                draft = draft,
                onSave = { title ->
                    bookmarksViewModel.addBookmark(draft, title)
                    bookmarkDraft = null
                },
                onDismiss = { bookmarkDraft = null }
            )
        }
    }

    LaunchedEffect(lyricsSearchUiState) {
        if (lyricsSearchUiState is LyricsSearchUiState.Success) showFoundLyrics()
    }

    val onAlbumSongSelected: (Song, Int) -> Unit = { newSong, index ->
        playerViewModel.showAndPlaySong(
            song = newSong,
            contextSongs = currentPlaybackQueue,
            queueName = queueSource.label.orEmpty(),
            indexInQueue = index
        )
    }

    val onQueueToggleClick = {
        if (isFoldableTwoPane) {
            foldableRightPane = if (foldableRightPane == FoldableRightPane.QUEUE) {
                null
            } else {
                FoldableRightPane.QUEUE
            }
        } else {
            showSongInfoBottomSheet = true
            onShowQueueClicked()
        }
    }

    val onSongMetadataArtistClick = {
        val resolvedArtistId = currentSongArtists.firstOrNull { it.id != 0L && it.id != -1L }?.id ?: song.artistId
        if (currentSongArtists.size > 1) {
            showArtistPicker = true
        } else {
            playerViewModel.triggerArtistNavigationFromPlayer(resolvedArtistId)
        }
    }

    var pendingCarouselIndex by remember { mutableStateOf<Int?>(null) }
    val currentQueueIndex = remember(song.id, currentMediaItemIndex, currentPlaybackQueue) {
        resolveQueueIndex(
            queue = currentPlaybackQueue,
            songId = song.id,
            currentMediaItemIndex = currentMediaItemIndex
        )
    }
    val skipRequests = remember {
        MutableSharedFlow<SkipDirection>(
            extraBufferCapacity = 16
        )
    }
    val latestQueue by rememberUpdatedState(currentPlaybackQueue)
    val latestSongId by rememberUpdatedState(song.id)
    val latestCurrentQueueIndex by rememberUpdatedState(currentQueueIndex)
    val latestRepeatMode by rememberUpdatedState(repeatMode)
    val latestIsExternalOutputActive by rememberUpdatedState(isExternalOutputActive)
    val latestCurrentPositionProvider by rememberUpdatedState(currentPositionProvider)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnPrevious by rememberUpdatedState(onPrevious)

    LaunchedEffect(currentQueueIndex, pendingCarouselIndex) {
        if (pendingCarouselIndex == currentQueueIndex) {
            pendingCarouselIndex = null
        }
    }

    LaunchedEffect(pendingCarouselIndex, currentQueueIndex) {
        val targetIndex = pendingCarouselIndex ?: return@LaunchedEffect
        kotlinx.coroutines.delay(900)
        if (pendingCarouselIndex == targetIndex && currentQueueIndex != targetIndex) {
            pendingCarouselIndex = null
        }
    }

    LaunchedEffect(skipRequests) {
        skipRequests.collect { direction ->
            when (direction) {
                SkipDirection.NEXT -> latestOnNext()
                SkipDirection.PREVIOUS -> latestOnPrevious()
            }

            kotlinx.coroutines.delay(SKIP_COMMAND_GUARD_MS)
        }
    }

    fun predictSkipCarouselIndex(direction: SkipDirection): Int? {
        val positionMs = latestCurrentPositionProvider()
        if (direction == SkipDirection.NEXT && playerViewModel.nextStaysInSong(latestSongId, positionMs)) return null
        val queueSnapshot = latestQueue
        val baseIndex = pendingCarouselIndex
            ?: latestCurrentQueueIndex
            ?: queueSnapshot.indexOfFirst { it.id == latestSongId }.takeIf { it >= 0 }

        return when (direction) {
            SkipDirection.NEXT -> predictSkipNextCarouselIndex(
                currentIndex = baseIndex,
                queue = queueSnapshot,
                repeatMode = latestRepeatMode,
                isExternalOutputActive = latestIsExternalOutputActive
            )
            SkipDirection.PREVIOUS -> predictSkipPreviousCarouselIndex(
                currentIndex = baseIndex,
                queue = queueSnapshot,
                restartsCurrentTrack = playerViewModel.previousStaysInSong(latestSongId, positionMs),
                repeatMode = latestRepeatMode,
                isExternalOutputActive = latestIsExternalOutputActive
            )
        }
    }

    fun requestSkip(direction: SkipDirection) {
        val predictedTargetIndex = predictSkipCarouselIndex(direction)
        if (skipRequests.tryEmit(direction) && predictedTargetIndex != null) {
            pendingCarouselIndex = predictedTargetIndex
        }
    }

    val onNextWithOptimisticCarousel = {
        requestSkip(SkipDirection.NEXT)
        Unit
    }

    val onPreviousWithOptimisticCarousel = {
        requestSkip(SkipDirection.PREVIOUS)
        Unit
    }

    val onCoverAlbumClick: (Song) -> Unit = { albumSong ->
        playerViewModel.triggerAlbumNavigationFromPlayer(albumSong.albumId, albumSong.id)
    }
    val onCoverSeek: ((Boolean) -> Unit)? =
        if (nowPlayingControls.coverDoubleTapSeek && !RadioStationMedia.isStation(song.id)) {
            { forward ->
                val duration = totalDurationProvider().coerceAtLeast(0L)
                val delta = if (forward) COVER_SEEK_STEP_MS else -COVER_SEEK_STEP_MS
                val target = (currentPositionProvider() + delta).coerceIn(0L, duration)
                onSeek(target)
            }
        } else {
            null
        }

    val albumCoverSection: AlbumCoverSection = { modifier, room ->
        FullPlayerAlbumCoverSection(
            gate = sectionGates.cover,
            room = room,
            song = song,
            currentPlaybackQueue = currentPlaybackQueue,
            currentMediaItemIndex = currentQueueIndex ?: currentMediaItemIndex,
            carouselStyle = carouselStyle,
            loadingTweaks = loadingTweaks,
            isSheetDragGestureActive = isSheetDragGestureActive,
            expansionFractionProvider = expansionFractionProvider,
            currentSheetState = currentSheetState,
            isPlayingProvider = isPlayingProvider,
            playWhenReadyProvider = playWhenReadyProvider,
            placeholderColor = placeholderColor,
            placeholderOnColor = placeholderOnColor,
            albumArtQuality = albumArtQuality,
            fitCarouselToHeight = isCompactLandscape,
            // Above the controls the cover only gets the height they leave, so it may use all of it.
            coverHeightFraction = if (isFoldableTwoPane || isCompactLandscape) COVER_HEIGHT_FRACTION else 1f,
            requestedScrollIndex = pendingCarouselIndex,
            onSongSelected = onAlbumSongSelected,
            onAlbumClick = onCoverAlbumClick,
            onCoverSeek = onCoverSeek,
            modifier = modifier
        )
    }

    val playerProgressSection: @Composable () -> Unit = {
        FullPlayerProgressSection(
            gate = sectionGates.progress,
            song = song,
            audioQualityInfo = audioQualityInfo,
            isAudioQualityFromDecoder = isAudioQualityFromDecoder,
            currentPositionProvider = currentPositionProvider,
            totalDurationValue = totalDurationValue,
            showPlayerFileInfo = showPlayerFileInfo,
            onAudioInfoClick = { showAudioInfoSheet = true },
            showRemainingTime = nowPlayingControls.showRemainingTime,
            onShowRemainingTimeChange = playerViewModel::setShowRemainingTime,
            onSeek = onSeek,
            expansionFractionProvider = expansionFractionProvider,
            isPlayingProvider = isPlayingProvider,
            currentSheetState = currentSheetState,
            progressActiveColor = progressActiveColor,
            playerOnBaseColor = playerOnBaseColor,
            allowRealtimeUpdates = allowMotion,
            isSheetDragGestureActive = isSheetDragGestureActive,
            loadingTweaks = loadingTweaks
        )
    }

    val controlsSection: @Composable () -> Unit = {
        FullPlayerControlsSection(
            gate = sectionGates.controls,
            loadingTweaks = loadingTweaks,
            isSheetDragGestureActive = isSheetDragGestureActive,
            expansionFractionProvider = expansionFractionProvider,
            currentSheetState = currentSheetState,
            placeholderColor = placeholderColor,
            placeholderOnColor = placeholderOnColor,
            showPauseButtonProvider = showPauseButtonProvider,
            onPrevious = onPreviousWithOptimisticCarousel,
            onPlayPause = onPlayPause,
            onNext = onNextWithOptimisticCarousel,
            transportPlayPauseColors = if (nowPlayingControls.playPauseMatchesSkip) {
                transportSkipButtonColors
            } else {
                transportPlayPauseColors
            },
            transportSkipColors = transportSkipButtonColors,
            isShuffleEnabledProvider = isShuffleEnabledProvider,
            repeatModeProvider = repeatModeProvider,
            isFavoriteProvider = isFavoriteProvider,
            onShuffleToggle = onShuffleToggle,
            onRepeatToggle = onRepeatToggle,
            onFavoriteToggle = onFavoriteToggle,
            playPauseShapeStyle = nowPlayingControls.playPauseShapeStyle,
            toolbarButtons = nowPlayingControls.toolbarButtons,
            spinAllowed = allowMotion,
            hasSidePane = isFoldableTwoPane,
            onLyricsClick = onLyricsClick,
            isLyricsActive = isFoldableTwoPane && foldableRightPane == FoldableRightPane.LYRICS,
            onQueueClick = onQueueToggleClick,
            isQueueActive = isFoldableTwoPane && foldableRightPane == FoldableRightPane.QUEUE,
            onTimerClick = { showTimerSheet = true },
            isTimerActive = isTimerActive || isEndOfTrackTimerActive,
            onEqualizerClick = onEqualizerClick,
            onVisualizerClick = onVisualizerClick,
            canAddToPlaylist = remember(song.id, song.contentUriString, song.path) {
                SongAction.ADD_TO_PLAYLIST in song.actionsIn(context.dataDir)
            },
            onAddToPlaylistClick = { showAddToPlaylistSheet = true },
            isLiveStation = RadioStationMedia.isStation(song.id),
            isExpressive = isExpressive
        )
    }

    // The song title moves to the top bar then, so it needs one.
    val canShowLyricsLine = foldableRightPane != FoldableRightPane.LYRICS && !isCompactHeight
    var isLyricsLineShown by remember { mutableStateOf(false) }
    val portraitSongMetadataSection: @Composable () -> Unit = {
        FullPlayerSongMetadataSection(
            isLarge = isExpressive,
            // A live station cannot be a favorite of the library.
            trailingContent = if (isExpressive && !RadioStationMedia.isStation(song.id)) {
                { PlayerFavoriteButton(isFavoriteProvider = isFavoriteProvider, onToggle = onFavoriteToggle) }
            } else {
                null
            },
            gate = sectionGates.metadata,
            song = song,
            currentSongArtists = currentSongArtists,
            loadingTweaks = loadingTweaks,
            isSheetDragGestureActive = isSheetDragGestureActive,
            expansionFractionProvider = expansionFractionProvider,
            currentSheetState = currentSheetState,
            placeholderColor = placeholderColor,
            placeholderOnColor = placeholderOnColor,
            playerOnBaseColor = playerOnBaseColor,
            playerSecondaryColor = playerSecondaryColor,
            playerViewModel = playerViewModel,
            gradientEdgeColor = LocalMaterialTheme.current.primaryContainer,
            chipColor = playerOnAccentColor.copy(alpha = 0.8f),
            chipContentColor = playerAccentColor,
            onArtistClick = onSongMetadataArtistClick,
            isPlayingProvider = isTitleScrollingProvider,
            lyricsLine = if (!canShowLyricsLine) null else { lineModifier, songInfo ->
                PlayerLyricsLine(
                    lyricsProvider = lyricsProvider,
                    playbackPositionFlow = playerViewModel.currentPlaybackPosition,
                    songPlaybackSpeedFlow = playerViewModel.currentSongPlaybackSpeed,
                    lyricsSyncOffset = lyricsSyncOffset,
                    isPlayingProvider = { isPlayingProvider() && allowMotion },
                    textColor = playerOnBaseColor,
                    onLineShownChange = { isLyricsLineShown = it },
                    onClick = onLyricsClick,
                    modifier = lineModifier,
                    songInfo = songInfo
                )
            }
        )
    }

    val landscapeSongMetadataSection: @Composable () -> Unit = {
        FullPlayerSongMetadataSection(
            gate = sectionGates.metadata,
            song = song,
            currentSongArtists = currentSongArtists,
            loadingTweaks = loadingTweaks,
            isSheetDragGestureActive = isSheetDragGestureActive,
            expansionFractionProvider = expansionFractionProvider,
            currentSheetState = currentSheetState,
            placeholderColor = placeholderColor,
            placeholderOnColor = placeholderOnColor,
            playerOnBaseColor = playerOnBaseColor,
            playerSecondaryColor = playerSecondaryColor,
            playerViewModel = playerViewModel,
            gradientEdgeColor = LocalMaterialTheme.current.primaryContainer,
            chipColor = playerOnAccentColor.copy(alpha = 0.8f),
            chipContentColor = playerAccentColor,
            onArtistClick = onSongMetadataArtistClick,
            isPlayingProvider = isTitleScrollingProvider
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        // Without the keyboard: it belongs to a dialog above, and would squeeze the player behind it.
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        modifier = Modifier.focusReachableWhile { !panels.isLyricsSheetOpen }
            .pointerInput(currentSheetState, queueGestureBottomExclusionPx, isFoldableTwoPane) {
            // The queue has its own pane there and no sheet to pull up.
            if (isFoldableTwoPane) return@pointerInput

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val isFullyExpanded = currentSheetState == PlayerSheetState.EXPANDED && expansionFractionProvider() >= 0.99f

                if (!isFullyExpanded) {
                    return@awaitEachGesture
                }

                val bottomGestureBoundaryY =
                    (size.height.toFloat() - queueGestureBottomExclusionPx).coerceAtLeast(0f)
                if (down.position.y >= bottomGestureBoundaryY) {
                    return@awaitEachGesture
                }

                var dragConsumedByQueue = false
                val velocityTracker = VelocityTracker()
                var totalDrag = Offset.Zero
                velocityTracker.addPosition(down.uptimeMillis, down.position)

                drag(down.id) { change ->
                    val dragAmount = change.positionChange()
                    totalDrag += dragAmount
                    velocityTracker.addPosition(change.uptimeMillis, change.position)

                    // Up to the touch slop it is still a tap on whatever is under the finger, and
                    // a mostly sideways move belongs to the cover.
                    if (!dragConsumedByQueue &&
                        totalDrag.y <= -viewConfiguration.touchSlop &&
                        -totalDrag.y > abs(totalDrag.x)
                    ) {
                        dragConsumedByQueue = true
                        onQueueDragStart()
                    }

                    if (dragConsumedByQueue) {
                        change.consume()
                        onQueueDrag(dragAmount.y)
                    }
                }

                if (dragConsumedByQueue) {
                    onQueueRelease(totalDrag.y, velocityTracker.calculateVelocity().y)
                }
            }
        },
        topBar = {
            AnimatedVisibility(
                // Controls that scroll take the drag that closes the player, so its button has to be there.
                visible = !isCompactHeight || (isTooShortForCover && controlsScroll.isOverflowing),
                enter = fadeIn(animationSpec = tween(350, easing = FastOutSlowInEasing)) +
                        slideInVertically(
                            initialOffsetY = { -it / 2 },
                            animationSpec = tween(350, easing = FastOutSlowInEasing)
                        ),
                exit = fadeOut(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                       slideOutVertically(
                           targetOffsetY = { -it / 2 },
                           animationSpec = tween(220, easing = FastOutSlowInEasing)
                       )
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = topBarContentColor,
                    ),
                    title = {
                        if (!isOutputConnecting) {
                            AnimatedVisibility(visible = (!isExternalOutputActive)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val sourceTarget = queueSource.target
                                    AnimatedContent(
                                        targetState = isLyricsLineShown,
                                        transitionSpec = {
                                            fadeIn(tween(LINE_FOCUS_MS)) togetherWith fadeOut(tween(LINE_FOCUS_MS / 2))
                                        },
                                        contentAlignment = Alignment.CenterStart,
                                        label = "playerHeader",
                                        modifier = Modifier
                                            .padding(start = 10.dp)
                                            .weight(1f, fill = false)
                                    ) { namesSong ->
                                        if (namesSong) {
                                            SongHeader(
                                                title = titleLabel(song.title),
                                                artist = artistLabel(song.displayArtist),
                                                isExplicit = song.isExplicit,
                                                contentColor = topBarContentColor,
                                                secondaryContentColor = topBarSecondaryColor,
                                                onArtistClick = onSongMetadataArtistClick
                                            )
                                        } else {
                                            PlayingFromHeader(
                                                source = queueSource,
                                                fallbackTitle = stringResource(R.string.setcat_now_playing),
                                                contentColor = topBarContentColor,
                                                secondaryContentColor = topBarSecondaryColor,
                                                onClick = if (sourceTarget != null) {
                                                    { onQueueSourceClick(sourceTarget) }
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                    }

                                    if (currentSong != null && SongSource.of(currentSong) == SongSource.SERVER) {
                                        Icon(
                                            imageVector = androidx.compose.material.icons.Icons.Rounded.Cloud,
                                            contentDescription = stringResource(R.string.presentation_batch_g_player_cd_cloud_stream),
                                            tint = topBarSecondaryColor,
                                            modifier = Modifier.padding(start = 8.dp).size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(42.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(topBarButtonColor)
                                    .clickable(onClick = onCollapse),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.rounded_keyboard_arrow_down_24),
                                    contentDescription = stringResource(R.string.presentation_batch_g_player_cd_collapse),
                                    tint = playerAccentColor
                                )
                            }
                        }
                    },
                    actions = {
                        val compactActions = screenWidthDp < 400.dp
                        val actionSize = if (compactActions) 40.dp else 42.dp
                        Row(
                            modifier = Modifier
                                .padding(end = if (compactActions) 8.dp else 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (compactActions) 4.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutputDeviceChip(
                                watching = currentSheetState == PlayerSheetState.EXPANDED && allowRealtimeUpdates,
                                containerColor = topBarButtonColor,
                                contentColor = playerAccentColor,
                                onClick = { showAudioOutputSheet = true },
                                maxNameWidth = when {
                                    compactActions -> 72.dp
                                    screenWidthDp >= 600.dp -> 240.dp
                                    else -> 112.dp
                                }
                            )
                            val canBookmark = remember(song.id, song.contentUriString, song.path) {
                                SongAction.BOOKMARK in song.actionsIn(context.dataDir)
                            }
                            if (canBookmark) {
                                Box(
                                    modifier = Modifier
                                        .size(actionSize)
                                        .clip(CircleShape)
                                        .background(topBarButtonColor)
                                        .clickable {
                                            val positionMs = currentPositionProvider()
                                            bookmarkDraft = BookmarkDraft.of(
                                                song = song,
                                                timestampMs = positionMs,
                                                lyricLine = resolveLyricBookmarkTitle(
                                                    lyrics = lyricsProvider(),
                                                    timestampMs = positionMs,
                                                    lyricsSyncOffsetMs = lyricsSyncOffset
                                                )
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmark,
                                        contentDescription = stringResource(R.string.audio_bookmarks_cd_add),
                                        tint = playerAccentColor
                                    )
                                }
                            }
                        }
                    }
                )
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (isFoldableTwoPane) {
                FullPlayerTwoPaneFoldableContent(
                    paddingValues = paddingValues,
                    albumCoverSection = albumCoverSection,
                    songMetadataSection = portraitSongMetadataSection,
                    playerProgressSection = playerProgressSection,
                    controlsSection = controlsSection,
                    isRightPaneVisible = foldableRightPane != null,
                    rightPaneContent = { rightPaneModifier ->
                        var lastNonNullPane by remember { mutableStateOf<FoldableRightPane?>(FoldableRightPane.LYRICS) }
                        if (foldableRightPane != null) {
                            lastNonNullPane = foldableRightPane
                        }
                        val currentTargetPane = foldableRightPane ?: lastNonNullPane
                        PlayerSheetTheme {
                            AnimatedContent(
                                targetState = currentTargetPane,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(180, easing = FastOutSlowInEasing))
                                        .togetherWith(
                                            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))
                                        )
                                },
                                label = "foldableRightPaneContent"
                            ) { targetPane ->
                                when (targetPane) {
                                    FoldableRightPane.QUEUE -> {
                                        EmbeddedQueuePane(
                                            queue = currentPlaybackQueue,
                                            currentQueueSourceName = queueSource.label.orEmpty(),
                                            currentSongId = song.id,
                                            currentMediaItemIndex = currentMediaItemIndex,
                                            isPlaying = isPlayingProvider() &&
                                                currentSheetState == PlayerSheetState.EXPANDED &&
                                                !isCoveredByLyrics,
                                            isPlayerExpanded = currentSheetState == PlayerSheetState.EXPANDED,
                                            onPlaySong = onAlbumSongSelected,
                                            onRemoveSong = playerViewModel::removeSongFromQueue,
                                            onReorder = { from, to -> playerViewModel.reorderQueueItem(from, to).await() },
                                            onSongInfoClick = onSongInfoClick,
                                            onClose = { foldableRightPane = null },
                                            onMenuOpenChange = { panels.isSidePaneMenuOpen = it },
                                            isShuffleOn = isShuffleEnabled,
                                            repeatMode = repeatMode,
                                            onToggleShuffle = onShuffleToggle,
                                            onToggleRepeat = onRepeatToggle,
                                            playerViewModel = playerViewModel,
                                            modifier = rightPaneModifier
                                        )
                                    }
                                    FoldableRightPane.LYRICS -> {
                                        EmbeddedLyricsPane(
                                            stablePlayerStateFlow = playerViewModel.stablePlayerState,
                                            playbackPositionFlow = playerViewModel.currentPlaybackPosition,
                                            lyricsSyncOffset = lyricsSyncOffset,
                                            onLyricsSyncOffsetChange = { currentSong?.id?.let { songId -> playerViewModel.setLyricsSyncOffset(songId, it) } },
                                            lyricsTextStyle = MaterialTheme.typography.titleLarge,
                                            colorScheme = LocalMaterialTheme.current,
                                            onSeekTo = { playerViewModel.seekTo(it) },
                                            onExpand = { showLyricsSheet = true },
                                            onClose = { foldableRightPane = null },
                                            onSearchLyrics = { showFetchLyricsDialog = true },
                                            onImportLyrics = { filePickerLauncher.launch(com.pixel.player.utils.LyricsImportSecurity.pickerMimeTypes()) },
                                            onResetLyrics = { playerViewModel.resetLyricsForCurrentSong() },
                                            onSaveLyricsToFile = playerViewModel::saveLyricsToFile,
                                            isShuffleEnabled = isShuffleEnabled,
                                            repeatMode = repeatMode,
                                            isFavoriteProvider = isFavoriteProvider,
                                            onShuffleToggle = onShuffleToggle,
                                            onRepeatToggle = onRepeatToggle,
                                            onFavoriteToggle = onFavoriteToggle,
                                            isPlayerExpanded = currentSheetState == PlayerSheetState.EXPANDED,
                                            isCovered = isCoveredByLyrics,
                                            modifier = rightPaneModifier,
                                            currentSongPlaybackSpeedFlow = playerViewModel.currentSongPlaybackSpeed
                                        )
                                    }
                                    null -> Unit
                                }
                            }
                        }
                    }
                )
            } else if (isCompactLandscape) {
                FullPlayerLandscapeContent(
                    paddingValues = paddingValues,
                    albumCoverSection = albumCoverSection,
                    songMetadataSection = landscapeSongMetadataSection,
                    playerProgressSection = playerProgressSection,
                    controlsSection = controlsSection
                )
            } else if (isExpressive) {
                ExpressivePlayerContent(
                    isSquareCover = isSquareCover,
                    paddingValues = paddingValues,
                    backgroundColor = playerBackground,
                    isOnCoverBackdrop = isOnCoverBackdrop,
                    cover = { squareness ->
                        ExpressiveCoverSection(
                            gate = sectionGates.cover,
                            squareness = squareness,
                            song = song,
                            currentPlaybackQueue = currentPlaybackQueue,
                            currentMediaItemIndex = currentQueueIndex ?: currentMediaItemIndex,
                            loadingTweaks = loadingTweaks,
                            isSheetDragGestureActive = isSheetDragGestureActive,
                            expansionFractionProvider = expansionFractionProvider,
                            currentSheetState = currentSheetState,
                            isPlayingProvider = isPlayingProvider,
                            playWhenReadyProvider = playWhenReadyProvider,
                            placeholderColor = placeholderColor,
                            placeholderOnColor = placeholderOnColor,
                            albumArtQuality = albumArtQuality,
                            requestedScrollIndex = pendingCarouselIndex,
                            onSongSelected = onAlbumSongSelected,
                            onAlbumClick = onCoverAlbumClick,
                            onCoverSeek = onCoverSeek
                        )
                    },
                    songMetadata = portraitSongMetadataSection,
                    playerProgress = playerProgressSection,
                    controls = controlsSection
                )
            } else {
                FullPlayerPortraitContent(
                    showCover = !isTooShortForCover,
                    controlsScroll = controlsScroll,
                    paddingValues = paddingValues,
                    albumCoverSection = albumCoverSection,
                    songMetadataSection = portraitSongMetadataSection,
                    playerProgressSection = playerProgressSection,
                    controlsSection = controlsSection
                )
            }
        }
    }
    AnimatedVisibility(
        visibleState = lyricsSheetVisibility,
        enter = slideInVertically(
            initialOffsetY = { it / 5 },
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 160)),
        exit = slideOutVertically(
            targetOffsetY = { it / 6 },
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(durationMillis = 120))
    ) {
        LyricsSheet(
            stablePlayerStateFlow = playerViewModel.stablePlayerState,
            playbackPositionFlow = playerViewModel.currentPlaybackPosition,
            lyricsSearchUiState = lyricsSearchUiState,
            isAskingAboutEmbeddedLyrics = embeddedLyricsIssue != null,
            resetLyricsForCurrentSong = {
                showLyricsSheet = false
                playerViewModel.resetLyricsForCurrentSong()
            },
            onSearchLyrics = { forcePick -> playerViewModel.fetchLyricsForCurrentSong(forcePick) },
            onPickResult = { playerViewModel.acceptLyricsSearchResultForCurrentSong(it) },
            onManualSearch = { title, artist -> playerViewModel.searchLyricsManually(title, artist) },
            onImportLyrics = { filePickerLauncher.launch(com.pixel.player.utils.LyricsImportSecurity.pickerMimeTypes()) },
            onDismissLyricsSearch = { playerViewModel.resetLyricsSearchState() },
            lyricsSyncOffset = lyricsSyncOffset,
            onLyricsSyncOffsetChange = { currentSong?.id?.let { songId -> playerViewModel.setLyricsSyncOffset(songId, it) } },
            lyricsTextStyle = MaterialTheme.typography.titleLarge,
            colorScheme = LocalMaterialTheme.current,
            onBackClick = { showLyricsSheet = false },
            isOpen = showLyricsSheet,
            isPlayerExpanded = currentSheetState == PlayerSheetState.EXPANDED,
            onSaveLyricsToFile = playerViewModel::saveLyricsToFile,
            onSeekTo = { playerViewModel.seekTo(it) },
            onPlayPause = {
                playerViewModel.playPause()
            },
            onNext = onNext,
            onPrev = onPrevious,
            immersiveLyricsEnabled = immersiveLyricsEnabled,
            immersiveLyricsTimeout = immersiveLyricsTimeout,
            isImmersiveTemporarilyDisabled = isImmersiveTemporarilyDisabled,
            onSetImmersiveTemporarilyDisabled = { playerViewModel.setImmersiveTemporarilyDisabled(it) },
            isShuffleEnabled = isShuffleEnabled,
            repeatMode = repeatMode,
            isFavoriteProvider = isFavoriteProvider,
            onShuffleToggle = onShuffleToggle,
            onRepeatToggle = onRepeatToggle,
            onFavoriteToggle = onFavoriteToggle,
            currentSongPlaybackSpeedFlow = playerViewModel.currentSongPlaybackSpeed
        )
    }

    if (showArtistPicker && currentSongArtists.isNotEmpty()) {
        PlayerSheetTheme {
            PlayerArtistPickerBottomSheet(
                song = song,
                artists = currentSongArtists,
                onDismiss = { showArtistPicker = false },
                onArtistClick = { artist ->
                    playerViewModel.triggerArtistNavigationFromPlayer(artist.id)
                }
            )
        }
    }

    if (showAudioOutputSheet) {
        AudioOutputBottomSheet(
            sheetState = rememberModalSheetState(skipPartiallyExpanded = true),
            onDismiss = { showAudioOutputSheet = false }
        )
    }

    if (showAudioInfoSheet) {
        MaterialTheme(
            colorScheme = LocalMaterialTheme.current,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            AudioInfoBottomSheet(
                info = audioQualityInfo,
                onDismiss = { showAudioInfoSheet = false }
            )
        }
    }

    if (showTimerSheet) {
        PlayerSleepTimerSheet(
            playerViewModel = playerViewModel,
            onDismiss = { showTimerSheet = false }
        )
    }
    if (showAddToPlaylistSheet) {
        PlayerAddToPlaylistSheet(
            song = song,
            playerViewModel = playerViewModel,
            onDismiss = { showAddToPlaylistSheet = false }
        )
    }
}

/** Keeps the song it was opened for, also when the next one starts meanwhile. */
@Composable
private fun PlayerAddToPlaylistSheet(song: Song, playerViewModel: PlayerViewModel, onDismiss: () -> Unit) {
    val songs = remember { persistentListOf(song) }
    val playlistViewModel: PlaylistViewModel = hiltViewModel()
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    PlaylistBottomSheet(
        playlistUiState = playlistUiState,
        songs = songs,
        onDismiss = onDismiss,
        bottomBarHeight = 0.dp,
        playerViewModel = playerViewModel,
        playlistViewModel = playlistViewModel
    )
}


@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
private fun FullPlayerAlbumCoverSection(
    gate: SectionGate,
    room: CoverRoom?,
    song: Song,
    currentPlaybackQueue: ImmutableList<Song>,
    currentMediaItemIndex: Int,
    carouselStyle: String,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean,
    placeholderColor: Color,
    placeholderOnColor: Color,
    albumArtQuality: AlbumArtQuality,
    fitCarouselToHeight: Boolean,
    coverHeightFraction: Float,
    requestedScrollIndex: Int?,
    onSongSelected: (Song, Int) -> Unit,
    onAlbumClick: (Song) -> Unit,
    onCoverSeek: ((forward: Boolean) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val shouldDelay = loadingTweaks.delayAll || loadingTweaks.delayAlbumCarousel
    val coverSeek = rememberCoverSeekGesture(onCoverSeek, currentSheetState)
    val albumArtScaleState = pausedCoverScaleAsState(isPlayingProvider, playWhenReadyProvider)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = CoverVerticalPadding),
        contentAlignment = Alignment.Center
    ) {
        val pageWidthFraction = when {
            currentPlaybackQueue.size == 1 || carouselStyle == CarouselStyle.NO_PEEK -> 1f
            carouselStyle == CarouselStyle.TWO_PEEK -> 0.6f
            else -> 0.8f
        }
        val maxCarouselHeight =
            if (maxHeight != Dp.Infinity && maxHeight > 0.dp) maxHeight * coverHeightFraction else Dp.Infinity
        val baseCarouselHeight = maxWidth * pageWidthFraction
        val carouselHeight = minOf(baseCarouselHeight, maxCarouselHeight)
        val carouselWidth = if (fitCarouselToHeight || carouselHeight < baseCarouselHeight) {
            minOf(maxWidth, carouselHeight / pageWidthFraction)
        } else {
            maxWidth
        }
        // Shows the cover as large as it would be in the room it has at the moment.
        val roomScaleModifier = if (room == null) {
            Modifier
        } else {
            Modifier.graphicsLayer {
                val presentMaxHeight = room.heightPx
                    ?.let { (it().toDp() - CoverVerticalPadding * 2) * coverHeightFraction }
                    ?: maxCarouselHeight
                val presentHeight = minOf(room.widthPx().toDp() * pageWidthFraction, presentMaxHeight)
                val scale = presentHeight / carouselHeight
                scaleX = scale
                scaleY = scale
            }
        }

        DelayedContent(
            gate = gate,
            shouldDelay = shouldDelay,
            showPlaceholders = loadingTweaks.showPlaceholders,
            applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
            switchOnDragRelease = loadingTweaks.switchOnDragRelease,
            isSheetDragGestureActive = isSheetDragGestureActive,
            sharedBoundsModifier = roomScaleModifier.width(carouselWidth).height(carouselHeight),
            expansionFractionProvider = expansionFractionProvider,
            isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
            delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
            delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
            placeholder = {
                if (loadingTweaks.transparentPlaceholders) {
                    Box(
                        Modifier
                            .height(carouselHeight)
                            .fillMaxWidth()
                            .graphicsLayer {
                                val s = albumArtScaleState.value
                                scaleX = s
                                scaleY = s
                            }
                    )
                } else {
                    AlbumPlaceholder(
                        height = carouselHeight,
                        color = placeholderColor,
                        onColor = placeholderOnColor,
                        modifier = Modifier.graphicsLayer {
                            val s = albumArtScaleState.value
                            scaleX = s
                            scaleY = s
                        }
                    )
                }
            }
        ) {
            Box(contentAlignment = Alignment.Center) {
                AlbumCarouselSection(
                    currentSong = song,
                    queue = currentPlaybackQueue,
                    expansionFraction = 1f,
                    currentMediaItemIndex = currentMediaItemIndex,
                    requestedScrollIndex = requestedScrollIndex,
                    onSongSelected = { newSong, index ->
                        if (newSong.id != song.id || index != currentMediaItemIndex) {
                            onSongSelected(newSong, index)
                        }
                    },
                    onAlbumClick = onAlbumClick,
                    carouselStyle = carouselStyle,
                    modifier = Modifier
                        .height(carouselHeight)
                        .graphicsLayer {
                            val s = albumArtScaleState.value
                            scaleX = s
                            scaleY = s
                        },
                    albumArtQuality = albumArtQuality,
                    carouselWidthOverride = carouselWidth,
                    onCoverDoubleTap = coverSeek.onDoubleTap
                )
                // Sized to the focused cover (square, centred in the pager).
                CoverSeekFeedbackOverlay(
                    event = coverSeek.event,
                    cornerRadius = 24.dp,
                    modifier = Modifier
                        .size(minOf(carouselHeight, carouselWidth))
                        .graphicsLayer {
                            val s = albumArtScaleState.value
                            scaleX = s
                            scaleY = s
                        }
                )
            }
        }
    }
}

/** A live station has no queue order, repeat, lyrics or library favorite. */
private val LiveStationToolbarButtons =
    persistentListOf(PlayerToolbarButton.SLEEP_TIMER, PlayerToolbarButton.EQUALIZER)

@Composable
private fun FullPlayerControlsSection(
    gate: SectionGate,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    placeholderColor: Color,
    placeholderOnColor: Color,
    showPauseButtonProvider: () -> Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    transportPlayPauseColors: TransportButtonColors,
    transportSkipColors: TransportButtonColors,
    isShuffleEnabledProvider: () -> Boolean,
    repeatModeProvider: () -> Int,
    isFavoriteProvider: () -> Boolean,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    playPauseShapeStyle: PlayPauseShapeStyle,
    toolbarButtons: ImmutableList<PlayerToolbarButton>,
    spinAllowed: Boolean,
    /** Whether lyrics and queue switch a pane beside the player on and off, or open over it. */
    hasSidePane: Boolean,
    onLyricsClick: () -> Unit,
    isLyricsActive: Boolean,
    onQueueClick: () -> Unit,
    isQueueActive: Boolean,
    onTimerClick: () -> Unit,
    isTimerActive: Boolean,
    onEqualizerClick: () -> Unit,
    onVisualizerClick: () -> Unit,
    canAddToPlaylist: Boolean,
    onAddToPlaylistClick: () -> Unit,
    isLiveStation: Boolean,
    /** Larger transport buttons, and no favorite button in the toolbar: it is beside the title. */
    isExpressive: Boolean
) {
    val transportHeight = if (isExpressive) ExpressiveTransportHeight else 80.dp
    val sectionHeight = transportHeight + 102.dp
    val pressAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val shouldDelay = loadingTweaks.delayAll || loadingTweaks.delayControls

    DelayedContent(
        gate = gate,
        shouldDelay = shouldDelay,
        showPlaceholders = loadingTweaks.showPlaceholders,
        applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
        switchOnDragRelease = loadingTweaks.switchOnDragRelease,
        isSheetDragGestureActive = isSheetDragGestureActive,
        sharedBoundsModifier = Modifier.fillMaxWidth().height(sectionHeight),
        expansionFractionProvider = expansionFractionProvider,
        isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
        delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
        delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
        placeholder = {
            if (loadingTweaks.transparentPlaceholders) {
                Box(Modifier.fillMaxWidth().height(sectionHeight))
            } else {
                ControlsPlaceholder(placeholderColor, placeholderOnColor, transportHeight)
            }
        }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedPlaybackControls(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                isPlayingProvider = showPauseButtonProvider,
                onPrevious = onPrevious,
                onPlayPause = onPlayPause,
                onNext = onNext,
                height = transportHeight,
                playPauseWeight = if (isExpressive) EXPRESSIVE_PLAY_PAUSE_WEIGHT else 1.25f,
                playPauseIconSize = if (isExpressive) 44.dp else 36.dp,
                pressAnimationSpec = pressAnimationSpec,
                releaseDelay = 220L,
                playPauseShapeStyle = playPauseShapeStyle,
                spinAllowed = spinAllowed,
                colorOtherButtons = transportSkipColors.container,
                colorPlayPause = transportPlayPauseColors.container,
                tintPlayPauseIcon = transportPlayPauseColors.content,
                tintOtherIcons = transportSkipColors.content,
                colorPreviousButton = transportSkipColors.container,
                colorNextButton = transportSkipColors.container,
                tintPreviousIcon = transportSkipColors.content,
                tintNextIcon = transportSkipColors.content
            )

            Spacer(modifier = Modifier.height(14.dp))

            val scheme = LocalMaterialTheme.current
            val colors = remember(scheme) { PlayerToolbarColors(scheme) }
            val repeatMode = repeatModeProvider()
            val isFavorite = isFavoriteProvider()
            val toolbarAction: @Composable (PlayerToolbarButton) -> PlayerToolbarAction = { button ->
                val label = stringResource(button.labelRes)
                when (button) {
                    PlayerToolbarButton.SHUFFLE -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = true,
                        checked = isShuffleEnabledProvider(),
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onShuffleToggle
                    )
                    PlayerToolbarButton.REPEAT -> PlayerToolbarAction(
                        icon = if (repeatMode == Player.REPEAT_MODE_ONE) {
                            painterResource(R.drawable.rounded_repeat_one_24)
                        } else {
                            button.icon()
                        },
                        label = label,
                        isToggle = true,
                        checked = repeatMode != Player.REPEAT_MODE_OFF,
                        checkedContainerColor = colors.secondary.container,
                        checkedContentColor = colors.secondary.content,
                        onClick = onRepeatToggle
                    )
                    PlayerToolbarButton.FAVORITE -> PlayerToolbarAction(
                        icon = if (isFavorite) painterResource(R.drawable.round_favorite_24) else button.icon(),
                        label = label,
                        isToggle = true,
                        checked = isFavorite,
                        checkedContainerColor = colors.tertiary.container,
                        checkedContentColor = colors.tertiary.content,
                        onClick = onFavoriteToggle
                    )
                    PlayerToolbarButton.LYRICS -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = hasSidePane,
                        checked = isLyricsActive,
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onLyricsClick
                    )
                    PlayerToolbarButton.QUEUE -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = hasSidePane,
                        checked = isQueueActive,
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onQueueClick
                    )
                    PlayerToolbarButton.SLEEP_TIMER -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = false,
                        checked = isTimerActive,
                        checkedContainerColor = colors.secondary.container,
                        checkedContentColor = colors.secondary.content,
                        onClick = onTimerClick
                    )
                    PlayerToolbarButton.EQUALIZER -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = false,
                        checked = false,
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onEqualizerClick
                    )
                    PlayerToolbarButton.VISUALIZER -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = false,
                        checked = false,
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onVisualizerClick
                    )
                    PlayerToolbarButton.ADD_TO_PLAYLIST -> PlayerToolbarAction(
                        icon = button.icon(),
                        label = label,
                        isToggle = false,
                        checked = false,
                        checkedContainerColor = colors.primary.container,
                        checkedContentColor = colors.primary.content,
                        onClick = onAddToPlaylistClick
                    )
                }
            }
            // The expressive layout has the favorite button beside the title, and a file opened from
            // another app can't be in a playlist.
            val unavailableButtons = remember(isExpressive, canAddToPlaylist) {
                buildSet {
                    if (isExpressive) add(PlayerToolbarButton.FAVORITE)
                    if (!canAddToPlaylist) add(PlayerToolbarButton.ADD_TO_PLAYLIST)
                }
            }
            val shownButtons = if (isLiveStation) LiveStationToolbarButtons else toolbarButtons - unavailableButtons
            val menuButtons = remember(toolbarButtons, isLiveStation, unavailableButtons) {
                if (isLiveStation) {
                    emptyList()
                } else {
                    PlayerToolbarButton.entries - toolbarButtons.toSet() - unavailableButtons
                }
            }
            PlayerControlsToolbar(
                actions = shownButtons.map { toolbarAction(it) }.toImmutableList(),
                menuActions = menuButtons.map { toolbarAction(it) }.toImmutableList(),
                containerColor = colors.container,
                contentColor = colors.content,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .padding(bottom = 6.dp)
            )
        }
    }
}

@Composable
private fun FullPlayerProgressSection(
    gate: SectionGate,
    song: Song,
    audioQualityInfo: AudioQualityInfo,
    isAudioQualityFromDecoder: Boolean,
    currentPositionProvider: () -> Long,
    totalDurationValue: Long,
    showPlayerFileInfo: Boolean,
    onAudioInfoClick: () -> Unit,
    showRemainingTime: Boolean,
    onShowRemainingTimeChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    expansionFractionProvider: () -> Float,
    isPlayingProvider: () -> Boolean,
    currentSheetState: PlayerSheetState,
    progressActiveColor: Color,
    playerOnBaseColor: Color,
    allowRealtimeUpdates: Boolean,
    isSheetDragGestureActive: Boolean,
    loadingTweaks: FullPlayerLoadingTweaks
) {
    // A live station has no timeline to seek in.
    if (RadioStationMedia.isStation(song.id)) {
        val isVisible by remember(expansionFractionProvider) {
            derivedStateOf { expansionFractionProvider() > 0.01f }
        }
        RadioLiveProgressSection(
            stationName = song.album,
            audioMimeType = audioQualityInfo.mimeType,
            audioBitrate = audioQualityInfo.bitrate,
            isPlayingProvider = isPlayingProvider,
            accentColor = progressActiveColor,
            contentColor = playerOnBaseColor,
            isVisible = allowRealtimeUpdates && isVisible,
        )
        return
    }
    PlayerProgressBarSection(
        gate = gate,
        songId = song.id,
        currentPositionProvider = currentPositionProvider,
        totalDurationValue = totalDurationValue,
        songDurationHintMs = song.duration,
        audioQualityInfo = audioQualityInfo,
        isAudioQualityFromDecoder = isAudioQualityFromDecoder,
        showAudioFileInfo = showPlayerFileInfo,
        onAudioInfoClick = onAudioInfoClick,
        showRemainingTime = showRemainingTime,
        onShowRemainingTimeChange = onShowRemainingTimeChange,
        onSeek = onSeek,
        expansionFractionProvider = expansionFractionProvider,
        isPlayingProvider = isPlayingProvider,
        currentSheetState = currentSheetState,
        activeTrackColor = progressActiveColor,
        inactiveTrackColor = playerOnBaseColor.copy(alpha = 0.2f),
        thumbColor = progressActiveColor,
        timeTextColor = playerOnBaseColor,
        allowRealtimeUpdates = allowRealtimeUpdates,
        isSheetDragGestureActive = isSheetDragGestureActive,
        loadingTweaks = loadingTweaks
    )
}

private fun resolveQueueIndex(
    queue: ImmutableList<Song>,
    songId: String,
    currentMediaItemIndex: Int
): Int? {
    if (currentMediaItemIndex in queue.indices && queue[currentMediaItemIndex].id == songId) {
        return currentMediaItemIndex
    }
    return queue.indexOfFirst { it.id == songId }.takeIf { it >= 0 }
}

private fun predictSkipNextCarouselIndex(
    currentIndex: Int?,
    queue: ImmutableList<Song>,
    repeatMode: Int,
    isExternalOutputActive: Boolean
): Int? {
    if (isExternalOutputActive || queue.size <= 1) return null
    val safeCurrentIndex = currentIndex?.takeIf { it in queue.indices } ?: return null

    return when {
        safeCurrentIndex < queue.lastIndex -> safeCurrentIndex + 1
        repeatMode == Player.REPEAT_MODE_ALL -> 0
        else -> null
    }
}

/** Null when [restartsCurrentTrack], since previous then restarts the playing track in place. */
private fun predictSkipPreviousCarouselIndex(
    currentIndex: Int?,
    queue: ImmutableList<Song>,
    restartsCurrentTrack: Boolean,
    repeatMode: Int,
    isExternalOutputActive: Boolean
): Int? {
    if (isExternalOutputActive || queue.size <= 1) return null
    if (restartsCurrentTrack) return null
    val safeCurrentIndex = currentIndex?.takeIf { it in queue.indices } ?: return null

    return when {
        safeCurrentIndex > 0 -> safeCurrentIndex - 1
        repeatMode == Player.REPEAT_MODE_ALL -> queue.lastIndex
        else -> null
    }
}

private typealias PlayerLyricsLineSlot = @Composable (Modifier, @Composable () -> Unit) -> Unit

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun FullPlayerSongMetadataSection(
    gate: SectionGate,
    song: Song,
    currentSongArtists: ImmutableList<Artist>,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    placeholderColor: Color,
    placeholderOnColor: Color,
    playerOnBaseColor: Color,
    playerSecondaryColor: Color,
    playerViewModel: PlayerViewModel,
    gradientEdgeColor: Color,
    chipColor: Color,
    chipContentColor: Color,
    onArtistClick: () -> Unit,
    isPlayingProvider: () -> Boolean = { true },
    isLarge: Boolean = false,
    lyricsLine: PlayerLyricsLineSlot? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val shouldDelay = loadingTweaks.delayAll || loadingTweaks.delaySongMetadata

    DelayedContent(
        gate = gate,
        shouldDelay = shouldDelay,
        showPlaceholders = loadingTweaks.showPlaceholders,
        applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
        switchOnDragRelease = loadingTweaks.switchOnDragRelease,
        isSheetDragGestureActive = isSheetDragGestureActive,
        sharedBoundsModifier = Modifier.fillMaxWidth().heightIn(min = 70.dp),
        expansionFractionProvider = expansionFractionProvider,
        isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
        delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
        delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
        placeholder = {
            if (loadingTweaks.transparentPlaceholders) {
                Box(Modifier.fillMaxWidth().height(70.dp))
            } else {
                MetadataPlaceholder(
                    expansionFractionProvider = expansionFractionProvider,
                    color = placeholderColor,
                    onColor = placeholderOnColor
                )
            }
        }
    ) {
        SongMetadataDisplaySection(
            modifier = Modifier
                .padding(start = 0.dp),
            song = song,
            currentSongArtists = currentSongArtists,
            expansionFractionProvider = expansionFractionProvider,
            textColor = playerOnBaseColor,
            artistTextColor = playerSecondaryColor,
            playerViewModel = playerViewModel,
            gradientEdgeColor = gradientEdgeColor,
            chipColor = chipColor,
            chipContentColor = chipContentColor,
            onClickArtist = onArtistClick,
            isPlayingProvider = isPlayingProvider,
            isLarge = isLarge,
            lyricsLine = lyricsLine,
            trailingContent = trailingContent
        )
    }
}

/**
 * Shows the cover. A layout that is animated lays the cover out once, for the room it will have in
 * the end, and passes the room it has at the moment as the second argument.
 */
private typealias AlbumCoverSection = @Composable (Modifier, CoverRoom?) -> Unit

/** The room for the cover while a pane opens or closes. No [heightPx] means that only the width changes. */
@Stable
private class CoverRoom(val widthPx: () -> Float, val heightPx: (() -> Float)? = null)

private val CoverVerticalPadding = 8.dp

/** How much of a height the cover may take up. */
private const val COVER_HEIGHT_FRACTION = 0.85f

@Composable
private fun FullPlayerPortraitContent(
    showCover: Boolean,
    controlsScroll: ScrollState,
    paddingValues: PaddingValues,
    albumCoverSection: AlbumCoverSection,
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit
) {
    if (!showCover) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScrollIfNeeded(controlsScroll)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            InfoAndControls(songMetadataSection, playerProgressSection, controlsSection)
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(
                horizontal = 24.dp,
                vertical = 0.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceAround
    ) {
        // Measured last, so where all of it does not fit the cover gets smaller and not the controls.
        albumCoverSection(Modifier.weight(1f, fill = false), null)

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(Modifier.align(Alignment.Start)) {
                songMetadataSection()
            }
            playerProgressSection()
        }

        controlsSection()
    }
}

@Composable
private fun FullPlayerTwoPaneFoldableContent(
    paddingValues: PaddingValues,
    albumCoverSection: AlbumCoverSection,
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit,
    isRightPaneVisible: Boolean,
    rightPaneContent: @Composable (Modifier) -> Unit
) {
    val transitionProgressState = animateFloatAsState(
        targetValue = if (isRightPaneVisible) 1f else 0f,
        animationSpec = tween(
            durationMillis = 280,
            easing = FastOutSlowInEasing
        ),
        label = "foldableTwoPaneTransition"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(
                start = 24.dp,
                end = 24.dp,
                top = 8.dp,
                bottom = 16.dp
            )
    ) {
        val density = LocalDensity.current
        val horizontalSpacing = 20.dp
        val maxHalfWidth = (maxWidth - horizontalSpacing) / 2
        val openWidth = maxHalfWidth.coerceAtLeast(0.dp)
        val closedWidth = minOf(520.dp, maxWidth)

        val closedWidthPx = with(density) { closedWidth.toPx() }
        val openWidthPx = with(density) { openWidth.toPx() }
        val closedXPx = with(density) { ((maxWidth - closedWidth) / 2).toPx() }
        val rightPaneXPx = with(density) { (openWidth + horizontalSpacing).toPx() }
        val rightPaneSlideOffsetPx = with(density) { 36.dp.toPx() }
        val paneWidthPxProvider = remember(closedWidthPx, openWidthPx, transitionProgressState) {
            { closedWidthPx + (openWidthPx - closedWidthPx) * transitionProgressState.value }
        }

        // Translations are not mirrored: right to left, the other pane is on the left.
        val towardsRightPane = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f

        // Left Pane: Player Controls and Album Art
        // A window wider than tall has no height for a cover above the controls, so while the pane is
        // closed they take its place.
        if (maxWidth > maxHeight) {
            CoverBesideControlsContent(
                isPaneOpen = isRightPaneVisible,
                paneProgress = transitionProgressState,
                columnWidth = openWidth,
                controlsOffsetPx = rightPaneXPx * towardsRightPane,
                albumCoverSection = albumCoverSection,
                songMetadataSection = songMetadataSection,
                playerProgressSection = playerProgressSection,
                controlsSection = controlsSection
            )
        } else {
            // Large & centered when closed (no empty space), transitions smoothly to left half when open
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .layout { measurable, constraints ->
                        val currentWidth = paneWidthPxProvider().roundToInt()
                        val placeable = measurable.measure(
                            Constraints.fixed(currentWidth, constraints.maxHeight)
                        )
                        layout(currentWidth, placeable.height) {
                            placeable.place(0, 0)
                        }
                    }
                    .graphicsLayer {
                        val progress = transitionProgressState.value
                        translationX = closedXPx * (1f - progress) * towardsRightPane
                    },
                contentAlignment = Alignment.Center
            ) {
                PlayerColumnContent(
                    coverWidth = if (isRightPaneVisible) openWidth else closedWidth,
                    room = remember(paneWidthPxProvider) { CoverRoom(paneWidthPxProvider) },
                    albumCoverSection = albumCoverSection,
                    songMetadataSection = songMetadataSection,
                    playerProgressSection = playerProgressSection,
                    controlsSection = controlsSection
                )
            }
        }

        // Right Pane: Queue or Lyrics (fixed width, GPU slide + fade, zero distortion)
        val isPaneMounted by remember(isRightPaneVisible) {
            derivedStateOf {
                isRightPaneVisible || transitionProgressState.value > 0.005f
            }
        }
        if (isPaneMounted) {
            Box(
                modifier = Modifier
                    .width(openWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val progress = transitionProgressState.value
                        translationX = (rightPaneXPx + (1f - progress) * rightPaneSlideOffsetPx) * towardsRightPane
                        alpha = progress.coerceIn(0f, 1f)
                    }
                    .clip(RoundedCornerShape(24.dp))
            ) {
                rightPaneContent(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun PlayerColumnContent(
    coverWidth: Dp,
    room: CoverRoom,
    albumCoverSection: AlbumCoverSection,
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            albumCoverSection(Modifier.requiredWidth(coverWidth), room)
        }

        InfoAndControls(songMetadataSection, playerProgressSection, controlsSection)
    }
}

@Composable
private fun InfoAndControls(
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        songMetadataSection()
        playerProgressSection()
        controlsSection()
    }
}

/**
 * The player in a wide window: the cover fills one column and the controls stand beside it. When
 * the pane opens there, the controls fade over to their place under the cover, which gets smaller.
 */
@Composable
private fun CoverBesideControlsContent(
    isPaneOpen: Boolean,
    paneProgress: androidx.compose.runtime.State<Float>,
    columnWidth: Dp,
    controlsOffsetPx: Float,
    albumCoverSection: AlbumCoverSection,
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit
) {
    val columnWidthPx = with(LocalDensity.current) { columnWidth.roundToPx() }
    // The cover's height beside and above the controls, known once those are measured.
    var closedCoverHeightPx by remember { mutableFloatStateOf(0f) }
    var openCoverHeightPx by remember { mutableFloatStateOf(0f) }
    val presentCoverHeightPx = remember(paneProgress) {
        { closedCoverHeightPx + (openCoverHeightPx - closedCoverHeightPx) * paneProgress.value }
    }
    val room = remember(columnWidthPx, presentCoverHeightPx) {
        CoverRoom(widthPx = { columnWidthPx.toFloat() }, heightPx = presentCoverHeightPx)
    }

    Layout(
        content = {
            Box(contentAlignment = Alignment.Center) { albumCoverSection(Modifier, room) }
            InfoAndControls(songMetadataSection, playerProgressSection, controlsSection)
        },
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 4.dp)
    ) { (coverMeasurable, controlsMeasurable), constraints ->
        val height = constraints.maxHeight
        val controls = controlsMeasurable.measure(
            Constraints(minWidth = columnWidthPx, maxWidth = columnWidthPx, maxHeight = height)
        )
        val heightAboveControls = height - controls.height
        closedCoverHeightPx = height.toFloat()
        openCoverHeightPx = heightAboveControls.toFloat()
        val coverHeight = if (isPaneOpen) heightAboveControls else height
        val cover = coverMeasurable.measure(Constraints.fixed(columnWidthPx, coverHeight))

        layout(constraints.maxWidth, height) {
            cover.placeRelativeWithLayer(0, 0) {
                translationY = (presentCoverHeightPx() - coverHeight) / 2f
            }
            controls.placeRelativeWithLayer(0, 0) {
                val progress = paneProgress.value
                val isUnderCover = progress >= 0.5f
                translationX = if (isUnderCover) 0f else controlsOffsetPx
                translationY = if (isUnderCover) heightAboveControls.toFloat() else heightAboveControls / 2f
                alpha = abs(2f * progress - 1f)
            }
        }
    }
}

@Composable
private fun FullPlayerLandscapeContent(
    paddingValues: PaddingValues,
    albumCoverSection: AlbumCoverSection,
    songMetadataSection: @Composable () -> Unit,
    playerProgressSection: @Composable () -> Unit,
    controlsSection: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(
                horizontal = 28.dp,
                vertical = 0.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        albumCoverSection(
            Modifier
                .fillMaxHeight()
                .weight(1f),
            null
        )
        Spacer(Modifier.width(20.dp))
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1f)
                .verticalScrollIfNeeded(rememberScrollState())
                .padding(
                    horizontal = 4.dp,
                    vertical = 8.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                songMetadataSection()
                playerProgressSection()
            }
            controlsSection()
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SongMetadataDisplaySection(
    song: Song?,
    currentSongArtists: ImmutableList<Artist>,
    expansionFractionProvider: () -> Float,
    textColor: Color,
    artistTextColor: Color,
    gradientEdgeColor: Color,
    playerViewModel: PlayerViewModel,
    chipColor: Color,
    chipContentColor: Color,
    onClickArtist: () -> Unit,
    modifier: Modifier = Modifier,
    isPlayingProvider: () -> Boolean = { true },
    isLarge: Boolean = false,
    lyricsLine: PlayerLyricsLineSlot? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 70.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        song?.let { currentSong ->
            val songInfo: @Composable (Modifier) -> Unit = { infoModifier ->
                PlayerSongInfo(
                    songId = currentSong.id,
                    title = titleLabel(currentSong.title),
                    artist = artistLabel(currentSong.displayArtist),
                    isExplicit = currentSong.isExplicit,
                    artistId = currentSong.artistId,
                    artists = currentSongArtists,
                    expansionFractionProvider = expansionFractionProvider,
                    textColor = textColor,
                    artistTextColor = artistTextColor,
                    gradientEdgeColor = gradientEdgeColor,
                    playerViewModel = playerViewModel,
                    onClickArtist = onClickArtist,
                    modifier = infoModifier,
                    isPlayingProvider = isPlayingProvider,
                    isLarge = isLarge
                )
            }
            val infoModifier = Modifier
                .weight(1f)
                .align(Alignment.CenterVertically)
            if (lyricsLine == null) songInfo(infoModifier) else lyricsLine(infoModifier) { songInfo(Modifier) }
        }
        
        val isBuffering by playerViewModel.isBufferingState.collectAsStateWithLifecycle()


        AnimatedVisibility(
            visible = isBuffering,
            enter = scaleIn(
                initialScale = 0.85f,
                animationSpec = tween(
                    durationMillis = 400,
                    delayMillis = 80,
                    easing = FastOutSlowInEasing
                )
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = 300,
                    delayMillis = 80
                )
            ) + expandHorizontally(
                animationSpec = tween(
                    durationMillis = 400,
                    easing = FastOutSlowInEasing
                )
            ),
            exit = scaleOut(
                targetScale = 0.85f,
                animationSpec = tween(
                    durationMillis = 300,
                    easing = FastOutSlowInEasing
                )
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = 200
                )
            ) + shrinkHorizontally(
                animationSpec = tween(
                    durationMillis = 300,
                    easing = FastOutSlowInEasing
                )
            )
        ) {
            Surface(
                shape = CircleShape,
                color = chipColor,
                modifier = Modifier.padding(start = 12.dp, end = 8.dp)
            ) {
                Box(
                    modifier = Modifier.padding(10.dp), 
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator(
                        modifier = Modifier.size(28.dp),
                        color = chipContentColor
                    )
                }
            }
        }

        trailingContent?.invoke()
    }
}

@Composable
private fun PlayerProgressBarSection(
    gate: SectionGate,
    songId: String,
    currentPositionProvider: () -> Long,
    totalDurationValue: Long,
    songDurationHintMs: Long,
    audioQualityInfo: AudioQualityInfo,
    isAudioQualityFromDecoder: Boolean,
    showAudioFileInfo: Boolean,
    onAudioInfoClick: () -> Unit,
    showRemainingTime: Boolean,
    onShowRemainingTimeChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    expansionFractionProvider: () -> Float,
    isPlayingProvider: () -> Boolean,
    currentSheetState: PlayerSheetState,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    thumbColor: Color,
    timeTextColor: Color,
    allowRealtimeUpdates: Boolean = true,
    isSheetDragGestureActive: Boolean = false,
    loadingTweaks: FullPlayerLoadingTweaks? = null,
    modifier: Modifier = Modifier
) {
    val progressSectionHorizontalInset = 0.dp
    val isVisible by remember(expansionFractionProvider) {
        derivedStateOf { expansionFractionProvider() > 0.01f }
    }
    val isExpanded by remember(currentSheetState, expansionFractionProvider) {
        derivedStateOf {
            currentSheetState == PlayerSheetState.EXPANDED && expansionFractionProvider() >= 0.995f
        }
    }
    val shouldRunRealtimeUpdates = allowRealtimeUpdates && isVisible
    val shouldSampleProgress = isVisible

    // Already weighed against the library's duration; see resolveDurationForPlaybackState.
    val displayDurationValue = totalDurationValue.takeIf { it > 0L } ?: songDurationHintMs.coerceAtLeast(0L)
    val shownAudioQuality = rememberSettledAudioQuality(
        info = audioQualityInfo,
        isFromDecoder = isAudioQualityFromDecoder,
        enabled = showAudioFileInfo
    )
    val durationForCalc = displayDurationValue.coerceAtLeast(1L)
    
    val (smoothProgressState, _) = rememberSmoothProgress(
        isPlayingProvider = isPlayingProvider,
        currentPositionProvider = currentPositionProvider,
        totalDuration = displayDurationValue,
        sampleWhilePlayingMs = if (shouldRunRealtimeUpdates && isExpanded) 180L else 500L,
        sampleWhilePausedMs = 800L,
        isVisible = shouldSampleProgress
    )

    val scrub = rememberSeekbarScrub(songId) { smoothProgressState.value }

    val abLoopController = rememberAbLoopController()
    val abLoopMarkers by abLoopController.markers.collectAsStateWithLifecycle()

    val shouldAnimateWavyProgress by remember(shouldRunRealtimeUpdates, isPlayingProvider) {
        derivedStateOf { shouldRunRealtimeUpdates && isPlayingProvider() }
    }

    val animatedProgressState = remember(smoothProgressState) {
        derivedStateOf { scrub.shown() }
    }

    val effectivePositionState = remember(durationForCalc, animatedProgressState, isVisible, displayDurationValue) {
        derivedStateOf {
             val progress = animatedProgressState.value
             (progress * durationForCalc).roundToLong().coerceIn(0L, displayDurationValue)
        }
    }

    val shouldDelay = loadingTweaks?.let { it.delayAll || it.delayProgressBar } ?: false

    val placeholderColor = LocalMaterialTheme.current.onPrimaryContainer.copy(alpha = 0.25f)
    val placeholderOnColor = LocalMaterialTheme.current.onPrimaryContainer.copy(alpha = 0.2f)

    DelayedContent(
        gate = gate,
        shouldDelay = shouldDelay,
        showPlaceholders = loadingTweaks?.showPlaceholders ?: false,
        applyPlaceholderDelayOnClose = loadingTweaks?.applyPlaceholdersOnClose ?: true,
        switchOnDragRelease = loadingTweaks?.switchOnDragRelease ?: false,
        isSheetDragGestureActive = isSheetDragGestureActive,
        sharedBoundsModifier = Modifier.fillMaxWidth().heightIn(min = 70.dp),
        expansionFractionProvider = expansionFractionProvider,
        isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
        delayAppearThreshold = (loadingTweaks?.contentAppearThresholdPercent ?: 0) / 100f,
        delayCloseThreshold = 1f - ((loadingTweaks?.contentCloseThresholdPercent ?: 0) / 100f),
        placeholder = {
             if (loadingTweaks?.transparentPlaceholders == true) {
                 Box(Modifier.fillMaxWidth().heightIn(min = 70.dp))
             } else {
                 ProgressPlaceholder(
                     color = placeholderColor,
                     onColor = placeholderOnColor,
                     showAudioMetaChip = shownAudioQuality != null
                 )
             }
        }
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 70.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(onVerticalDrag = { _, _ -> })
                    }
                    .abLoopMarkers(abLoopMarkers, songId, displayDurationValue, timeTextColor)
            ) {
                EfficientSlider(
                    valueState = animatedProgressState,
                    onValueChange = scrub::drag,
                    onValueCommit = { finalValue ->
                        if (scrub.release(finalValue)) onSeek((finalValue * durationForCalc).roundToLong())
                    },
                    onValueCancel = scrub::cancel,
                    thumbColor = thumbColor,
                    activeTrackColor = activeTrackColor,
                    inactiveTrackColor = inactiveTrackColor,
                    isPlaying = shouldAnimateWavyProgress,
                    isVisible = isVisible,
                    trackEdgePadding = progressSectionHorizontalInset
                )
            }

            Box(modifier = Modifier.abLoopLongPress(abLoopController)) {
                EfficientTimeLabels(
                    positionState = effectivePositionState,
                    duration = displayDurationValue,
                    isVisible = isVisible,
                    textColor = timeTextColor,
                    audioQuality = shownAudioQuality,
                    onAudioQualityClick = onAudioInfoClick,
                    showRemainingTime = showRemainingTime,
                    onShowRemainingTimeChange = onShowRemainingTimeChange,
                    onLongClick = abLoopController::cycle,
                    reserveChipTouchArea = showAudioFileInfo,
                    horizontalTrackInset = progressSectionHorizontalInset
                )
            }
        }
    }
}

/** @param onValueChange returns whether it moved the bar. */
@Composable
private fun EfficientSlider(
    valueState: androidx.compose.runtime.State<Float>,
    onValueChange: (Float) -> Boolean,
    onValueCommit: (Float) -> Unit,
    onValueCancel: () -> Unit,
    thumbColor: Color,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    isPlaying: Boolean,
    isVisible: Boolean,
    trackEdgePadding: Dp
) {
    val haptics = LocalHapticFeedback.current
    val currentOnValueChange = rememberUpdatedState(onValueChange)
    val currentHaptics = rememberUpdatedState(haptics)
    val lastHapticStep = remember { intArrayOf(-1) }
    val onValueChangeWithHaptics = remember {
        { newValue: Float ->
            if (currentOnValueChange.value(newValue)) {
                val quantized = (newValue * 20f).toInt()
                if (quantized != lastHapticStep[0]) {
                    lastHapticStep[0] = quantized
                    currentHaptics.value.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
    }

    PlayerSeekbar(
        value = { valueState.value },
        onValueChange = onValueChangeWithHaptics,
        onValueCommit = onValueCommit,
        onValueCancel = onValueCancel,
        activeTrackColor = activeTrackColor,
        inactiveTrackColor = inactiveTrackColor,
        thumbColor = thumbColor,
        isPlaying = isPlaying,
        isVisible = isVisible,
        trackEdgePadding = trackEdgePadding,
        semanticsLabel = stringResource(R.string.cd_playback_position),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp, horizontal = 0.dp)
    )
}

@Composable
private fun EfficientTimeLabels(
    positionState: androidx.compose.runtime.State<Long>,
    duration: Long,
    isVisible: Boolean,
    textColor: Color,
    audioQuality: AudioQualityInfo?,
    onAudioQualityClick: () -> Unit,
    showRemainingTime: Boolean,
    onShowRemainingTimeChange: (Boolean) -> Unit,
    onLongClick: () -> Unit,
    reserveChipTouchArea: Boolean,
    horizontalTrackInset: Dp
) {
    val coarsePositionMs by remember(isVisible, positionState) {
        derivedStateOf {
            if (!isVisible) 0L
            else (positionState.value.coerceAtLeast(0L) / 1000L) * 1000L
        }
    }
    val posStr = remember(isVisible, coarsePositionMs) {
        if (isVisible) formatDuration(coarsePositionMs) else "--:--"
    }
    val durStr = if (showRemainingTime) {
        remember(isVisible, coarsePositionMs, duration) {
            if (isVisible) formatRemainingTime(coarsePositionMs, duration) else "--:--"
        }
    } else {
        remember(isVisible, duration) {
            if (isVisible) formatDuration(duration.coerceAtLeast(0L)) else "--:--"
        }
    }

    Layout(
        content = {
            // Match the always-LTR seek bar: elapsed under its start, duration under its end.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                TimeLabel(posStr, textColor)
                TimeLabel(
                    text = durStr,
                    color = textColor,
                    // Takes the long press as well, which would not reach the A-B loop behind it.
                    modifier = Modifier.combinedClickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = stringResource(
                            if (showRemainingTime) R.string.player_show_total_time
                            else R.string.player_show_remaining_time
                        ),
                        onLongClickLabel = stringResource(R.string.engine_ab_loop_long_press_label),
                        onLongClick = onLongClick,
                        onClick = { onShowRemainingTimeChange(!showRemainingTime) }
                    )
                )
            }
            Box {
                AudioQualityChip(
                    quality = audioQuality,
                    contentColor = textColor,
                    onClick = onAudioQualityClick
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalTrackInset)
            // The chip's 48 dp touch area hangs below it; reserving it whenever file info is on
            // keeps the layout still while a song's label loads.
            .then(if (reserveChipTouchArea) Modifier.heightIn(min = AudioQualityChipTouchHeight) else Modifier)
    ) { (positionMeasurable, durationMeasurable, chipMeasurable), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val position = positionMeasurable.measure(loose)
        val total = durationMeasurable.measure(loose)
        // The chip stays centered, so the wider of the two times counts on both sides.
        val chipRoom = constraints.maxWidth -
            2 * (maxOf(position.width, total.width) + TimeLabelGap.roundToPx())
        val chip = if (chipRoom >= AudioQualityChipMinWidth.roundToPx()) {
            chipMeasurable.measure(loose.copy(maxWidth = chipRoom))
        } else {
            null
        }
        val height = maxOf(position.height, total.height, chip?.height ?: 0)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            position.place(0, 0)
            total.place(constraints.maxWidth - total.width, 0)
            // Level with the times at its top, so they stay on one line with the pill.
            chip?.place((constraints.maxWidth - chip.width) / 2, 0)
        }
    }
}

private val TimeLabelGap = 8.dp

/** With less room than this the codec doesn't fit either, and the chip is left out. */
private val AudioQualityChipMinWidth = 64.dp

@Composable
private fun TimeLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1
    )
}

/**
 * Decides whether a section of the player shows its content or a placeholder.
 *
 * @param openingFrame how many frames after the first section this one opens. A tap on the mini
 * player opens all of them, and building them together takes longer than a frame.
 */
@Stable
internal class SectionGate(private val openingFrame: Int) {
    var isOpen by mutableStateOf(false)
        private set

    suspend fun open() {
        if (isOpen) return
        repeat(openingFrame) { withFrameNanos { } }
        isOpen = true
    }

    fun close() {
        isOpen = false
    }
}

/** Kept outside the layouts, so an open player keeps its content when the window changes shape. */
@Stable
private class SectionGates {
    val cover = SectionGate(openingFrame = 0)
    val metadata = SectionGate(openingFrame = 1)
    val progress = SectionGate(openingFrame = 2)
    val controls = SectionGate(openingFrame = 3)
}

@Composable
internal fun DelayedContent(
    gate: SectionGate,
    shouldDelay: Boolean,
    showPlaceholders: Boolean,
    applyPlaceholderDelayOnClose: Boolean,
    switchOnDragRelease: Boolean,
    isSheetDragGestureActive: Boolean,
    sharedBoundsModifier: Modifier = Modifier,
    expansionFractionProvider: () -> Float,
    isExpandedOverride: Boolean = false,
    delayAppearThreshold: Float,
    delayCloseThreshold: Float,
    placeholder: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val appearThreshold = delayAppearThreshold.coerceIn(0f, 1f)
    val closeThreshold = delayCloseThreshold.coerceIn(0f, 1f)

    LaunchedEffect(
        gate,
        shouldDelay,
        appearThreshold,
        closeThreshold,
        applyPlaceholderDelayOnClose,
        switchOnDragRelease,
        isSheetDragGestureActive,
        isExpandedOverride,
        expansionFractionProvider
    ) {
        if (!shouldDelay) {
            gate.open()
            return@LaunchedEffect
        }

        if (switchOnDragRelease) {
            if (isSheetDragGestureActive) {
                return@LaunchedEffect
            }

            if (isExpandedOverride) {
                gate.open()
            } else {
                snapshotFlow { expansionFractionProvider().coerceIn(0f, 1f) }
                    .first { fraction -> fraction <= 0.001f }
                gate.close()
            }
            return@LaunchedEffect
        }

        var previousExpansionFraction = expansionFractionProvider().coerceIn(0f, 1f)
        var previousExpandedOverride = isExpandedOverride

        snapshotFlow {
            val rawExpansionFraction = expansionFractionProvider().coerceIn(0f, 1f)
            val effectiveExpansionFraction =
                if (isExpandedOverride && rawExpansionFraction >= 0.985f) 1f else rawExpansionFraction
            DelayedContentFrame(
                rawExpansionFraction = rawExpansionFraction,
                effectiveExpansionFraction = effectiveExpansionFraction,
                isExpandedOverride = isExpandedOverride
            )
        }.collect { frame ->
            val isCollapsingByFraction =
                frame.rawExpansionFraction < previousExpansionFraction - 0.001f
            val isExpandingByFraction =
                frame.rawExpansionFraction > previousExpansionFraction + 0.001f
            val justStartedCollapsing =
                previousExpandedOverride && !frame.isExpandedOverride
            val justStartedExpanding =
                !previousExpandedOverride && frame.isExpandedOverride
            val isCollapsing = isCollapsingByFraction || justStartedCollapsing
            val isExpanding = isExpandingByFraction || justStartedExpanding
            val isFullyExpanded =
                frame.isExpandedOverride && frame.effectiveExpansionFraction >= 0.985f

            if (frame.effectiveExpansionFraction <= 0.001f && !frame.isExpandedOverride) {
                gate.close()
            } else if (isFullyExpanded) {
                gate.open()
            } else if (gate.isOpen) {
                if (applyPlaceholderDelayOnClose &&
                    isCollapsing &&
                    frame.effectiveExpansionFraction <= closeThreshold
                ) {
                    gate.close()
                }
            } else if (
                frame.effectiveExpansionFraction >= appearThreshold &&
                    (!applyPlaceholderDelayOnClose || isExpanding || frame.isExpandedOverride)
            ) {
                gate.open()
            }

            previousExpansionFraction = frame.rawExpansionFraction
            previousExpandedOverride = frame.isExpandedOverride
        }
    }

    val isGateOpen = gate.isOpen
    val contentBlendAlphaState = animateFloatAsState(
        targetValue = if (isGateOpen) 1f else 0f,
        animationSpec = if (isGateOpen) {
            tween(durationMillis = 260, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 140, easing = FastOutSlowInEasing)
        },
        label = "DelayedContentBlendAlpha"
    )
    val placeholderBlendAlphaState = animateFloatAsState(
        targetValue = if (isGateOpen) 0f else 1f,
        animationSpec = if (isGateOpen) {
            tween(durationMillis = 360, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 140, easing = FastOutSlowInEasing)
        },
        label = "DelayedPlaceholderBlendAlpha"
    )
    val showPlaceholderLayer by remember(placeholderBlendAlphaState) {
        derivedStateOf { placeholderBlendAlphaState.value > 0.001f }
    }

    if (shouldDelay) {
        Box(modifier = sharedBoundsModifier) {
            // Both fades run inside the player's own fade, so they must not add buffers to it.
            if (isGateOpen) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = contentBlendAlphaState.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                ) {
                    content()
                }
            }
            if (showPlaceholders && showPlaceholderLayer) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = placeholderBlendAlphaState.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                ) {
                    placeholder()
                }
            }
        }
    } else {
        Box(modifier = sharedBoundsModifier) {
            content()
        }
    }
}

private data class DelayedContentFrame(
    val rawExpansionFraction: Float,
    val effectiveExpansionFraction: Float,
    val isExpandedOverride: Boolean
)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerSongInfo(
    songId: String,
    title: String,
    artist: String,
    isExplicit: Boolean,
    artistId: Long,
    artists: ImmutableList<Artist>,
    expansionFractionProvider: () -> Float,
    textColor: Color,
    artistTextColor: Color,
    gradientEdgeColor: Color,
    playerViewModel: PlayerViewModel,
    onClickArtist: () -> Unit,
    modifier: Modifier = Modifier,
    isPlayingProvider: () -> Boolean = { true },
    isLarge: Boolean = false
) {
    val coroutineScope = rememberCoroutineScope()
    var isNavigatingToArtist by remember { mutableStateOf(false) }
    val resolvedArtistId by remember(artists, artistId) {
        derivedStateOf { artists.firstOrNull { it.id != 0L && it.id != -1L }?.id ?: artistId }
    }
    val typography = MaterialTheme.typography
    val titleStyle = (if (isLarge) typography.headlineLarge else typography.headlineSmall).copy(
        fontWeight = FontWeight.Bold,
        fontFamily = RoundedSans,
        color = textColor
    )

    val artistStyle = (if (isLarge) typography.titleLarge else typography.titleMedium).copy(
        letterSpacing = 0.sp,
        color = artistTextColor
    )

    Column(
        horizontalAlignment = Alignment.Start,
            modifier = modifier
                .padding(vertical = 4.dp)
                .fillMaxWidth()
            .graphicsLayer {
                translationY = (1f - expansionFractionProvider()) * 24f
            }
    ) {
        AutoScrollingTextOnDemand(
            text = title,
            style = titleStyle,
            gradientEdgeColor = gradientEdgeColor,
            expansionFractionProvider = expansionFractionProvider,
            modifier = Modifier.fillMaxWidth(),
            canScroll = isPlayingProvider()
        )
        Spacer(modifier = Modifier.height(2.dp))



        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isExplicit) {
                ExplicitBadge(tint = { artistTextColor }, size = 18.dp)
            }
            AutoScrollingTextOnDemand(
                text = artist,
                style = artistStyle,
                gradientEdgeColor = gradientEdgeColor,
                expansionFractionProvider = expansionFractionProvider,
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (isNavigatingToArtist) return@combinedClickable
                            coroutineScope.launch {
                                isNavigatingToArtist = true
                                try {
                                    onClickArtist()
                                } finally {
                                    isNavigatingToArtist = false
                                }
                            }
                        },
                        onLongClick = {
                            if (isNavigatingToArtist) return@combinedClickable
                            coroutineScope.launch {
                                isNavigatingToArtist = true
                                try {
                                    playerViewModel.triggerArtistNavigationFromPlayer(resolvedArtistId)
                                } finally {
                                    isNavigatingToArtist = false
                                }
                            }
                        }
                    ),
                canScroll = isPlayingProvider()
            )
        }
        PlayerChapterLine(
            songId = songId,
            style = artistStyle,
            gradientEdgeColor = gradientEdgeColor,
            expansionFractionProvider = expansionFractionProvider,
            isPlayingProvider = isPlayingProvider,
            onSeek = playerViewModel::seekTo
        )
    }
}

@Composable
private fun PlaceholderBox(
    modifier: Modifier,
    cornerRadius: Dp = 12.dp,
    color: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = color,
        tonalElevation = 0.dp
    ) {}
}

@Composable
private fun AlbumPlaceholder(
    height: Dp,
    color: Color,
    onColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .aspectRatio(1f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(24.dp),
            color = color,
            tonalElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    modifier = Modifier.size(86.dp),
                    painter = painterResource(R.drawable.pixelplayer_base_monochrome),
                    contentDescription = null,
                    tint = onColor
                )
            }
        }
    }
}

@Composable
private fun MetadataPlaceholder(
    expansionFractionProvider: () -> Float,
    color: Color,
    onColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 70.dp)
            .graphicsLayer {
                translationY = (1f - expansionFractionProvider().coerceIn(0f, 1f)) * 24f
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterVertically),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PlaceholderBox(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(27.dp),
                cornerRadius = 8.dp,
                color = color
            )
            PlaceholderBox(
                modifier = Modifier
                    .fillMaxWidth(0.46f)
                    .height(17.dp),
                cornerRadius = 8.dp,
                color = onColor
            )
        }

    }
}

@Composable
private fun ProgressPlaceholder(
    color: Color,
    onColor: Color,
    showAudioMetaChip: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 70.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            PlaceholderBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                cornerRadius = 3.dp,
                color = onColor.copy(alpha = 0.15f)
            )
            PlaceholderBox(
                modifier = Modifier
                    .fillMaxWidth(0.34f)
                    .height(6.dp)
                    .graphicsLayer { alpha = 0f },
                cornerRadius = 3.dp,
                color = color
            )
            PlaceholderBox(
                modifier = Modifier
                    .padding(start = 92.dp)
                    .size(14.dp)
                    .graphicsLayer { alpha = 0f },
                cornerRadius = 7.dp,
                color = onColor
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 0.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaceholderBox(
                    modifier = Modifier
                        .width(34.dp)
                        .height(12.dp),
                    cornerRadius = 2.dp,
                    color = onColor
                )
                PlaceholderBox(
                    modifier = Modifier
                        .width(34.dp)
                        .height(12.dp),
                    cornerRadius = 2.dp,
                    color = onColor
                )
            }

            if (showAudioMetaChip) {
                PlaceholderBox(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(min = 96.dp, max = 180.dp)
                        .height(18.dp),
                    cornerRadius = 999.dp,
                    color = onColor.copy(alpha = 0.15f)
                )
            }
        }
    }
}

@Composable
private fun ControlsPlaceholder(color: Color, onColor: Color, transportHeight: Dp) {
    val rowCorners = 60.dp

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(transportHeight)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaceholderBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    cornerRadius = 60.dp,
                    color = onColor
                )
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = appCornerShape(rowCorners),
                    color = color,
                    tonalElevation = 0.dp
                ) {}
                PlaceholderBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    cornerRadius = 60.dp,
                    color = onColor
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp, max = 86.dp)
                .padding(horizontal = 26.dp)
                .padding(bottom = 6.dp)
                .background(
                    color = onColor.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(rowCorners)
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) {
                    PlaceholderBox(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        cornerRadius = rowCorners,
                        color = onColor.copy(alpha = 0.1f)
                    )
                }
            }
        }
    }
}

internal data class TransportButtonColors(
    val container: Color,
    val content: Color
)

/** Below this contrast ratio two fills read as one surface. */
private const val MIN_BUTTON_FILL_CONTRAST = 1.2f

/**
 * Colours of a play button that sits on [background]. The fixed tone is the default, but in a
 * grayscale palette no hue separates it from a background of similar tone, which leaves only the
 * icon visible. The first colour that stands out is used.
 */
internal fun playPauseButtonColors(colorScheme: ColorScheme, background: Color): TransportButtonColors =
    playPauseButtonColors(colorScheme, background.luminance().let { it..it })

/** The same for a background that isn't one colour: the button has to stand out all over it. */
internal fun playPauseButtonColors(
    colorScheme: ColorScheme,
    backgroundLuminance: ClosedFloatingPointRange<Float>
): TransportButtonColors = when {
    standsOut(colorScheme.tertiaryFixedDim, backgroundLuminance) ->
        TransportButtonColors(colorScheme.tertiaryFixedDim, colorScheme.onTertiaryFixed)
    standsOut(colorScheme.tertiary, backgroundLuminance) ->
        TransportButtonColors(colorScheme.tertiary, colorScheme.onTertiary)
    else -> TransportButtonColors(colorScheme.primary, colorScheme.onPrimary)
}

private fun standsOut(fill: Color, backgroundLuminance: ClosedFloatingPointRange<Float>): Boolean {
    val first = fill.luminance()
    val second = first.coerceIn(backgroundLuminance)
    return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f) >= MIN_BUTTON_FILL_CONTRAST
}

/** Whether the lyrics button offers a search: only once it is known that the song has no lyrics. */
internal fun lyricsButtonOpensSearch(lyrics: Lyrics?, isLoading: Boolean): Boolean =
    !isLoading && !lyrics.hasText()

private fun Lyrics?.hasText(): Boolean =
    this != null && (!synced.isNullOrEmpty() || !plain.isNullOrEmpty())

private fun expressiveSkipButtonColors(colorScheme: ColorScheme): TransportButtonColors {
    return TransportButtonColors(
        container = colorScheme.secondaryFixedDim,
        content = colorScheme.onSecondaryFixed
    )
}

