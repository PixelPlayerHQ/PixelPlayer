package com.pixel.player.presentation.components

import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.Lyrics
import com.pixel.player.R
import com.pixel.player.presentation.utils.ScreenAwakeCoordinator
import com.pixel.player.presentation.utils.collectSliceAsState
import com.pixel.player.presentation.utils.rememberLoopingPhase
import androidx.activity.compose.BackHandler
import com.pixel.player.presentation.components.player.playPauseButtonColors
import com.pixel.player.presentation.components.scoped.LyricsPredictiveBackHandler
import com.pixel.player.presentation.share.LyricsShareSelectionBar
import com.pixel.player.presentation.share.ShareCardContent
import com.pixel.player.presentation.share.ShareCardEditorDialog
import com.pixel.player.presentation.share.lyricsShareHighlight
import com.pixel.player.presentation.share.rememberLyricLineToggler
import com.pixel.player.presentation.share.rememberLyricsShareSelectionState
import com.pixel.player.presentation.share.shareLineText
import com.pixel.player.presentation.share.toShareCardSubject
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.AutoScrollingText
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.consumePositionChange
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import com.pixel.player.data.repository.LyricsSearchResult
import com.pixel.player.presentation.screens.TabAnimation
import com.pixel.player.presentation.components.subcomps.FetchLyricsDialog
import com.pixel.player.presentation.components.subcomps.PlayerSeekBar
import com.pixel.player.presentation.viewmodel.LyricsSearchUiState
import com.pixel.player.presentation.viewmodel.StablePlayerState
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.BubblesLine
import com.pixel.player.utils.ProviderText
import com.pixel.player.presentation.components.snapping.ExperimentalSnapperApi
import com.pixel.player.presentation.components.snapping.SnapperLayoutInfo
import com.pixel.player.presentation.components.snapping.rememberLazyListSnapperLayoutInfo
import com.pixel.player.presentation.components.snapping.rememberSnapperFlingBehavior
import com.pixel.player.utils.LyricsFileFormat
import com.pixel.player.utils.LyricsUtils
import com.pixel.player.presentation.components.subcomps.LyricsMoreBottomSheet
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.preferences.BlurPreferences
import com.pixel.player.data.preferences.dataStore
import com.pixel.player.data.preferences.DEFAULT_LYRICS_BLUR_STRENGTH
import com.pixel.player.data.preferences.DEFAULT_LYRICS_DUET_LAYOUT_ENABLED
import com.pixel.player.data.preferences.DEFAULT_LYRICS_FONT_SIZE_SP
import com.pixel.player.data.preferences.DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS
import com.pixel.player.data.preferences.DEFAULT_SHOW_LYRICS_ON_PLAYER
import com.pixel.player.data.preferences.LYRICS_DUET_LAYOUT_KEY
import com.pixel.player.data.preferences.LYRICS_FONT_SIZE_SP_KEY
import com.pixel.player.data.preferences.LYRICS_WORD_HIGHLIGHT_STYLE_KEY
import com.pixel.player.data.preferences.LyricsTypography
import com.pixel.player.data.preferences.LyricsWordHighlightStyle
import com.pixel.player.data.preferences.LYRICS_ALWAYS_KEEP_SCREEN_ON_KEY
import com.pixel.player.data.preferences.SHOW_LYRICS_BACKGROUND_VOCALS_KEY
import com.pixel.player.data.preferences.SHOW_LYRICS_ON_PLAYER_KEY
import com.pixel.player.data.preferences.sanitizeLyricsFontSize

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import com.pixel.player.presentation.components.subcomps.PlayingEqIcon
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged

internal data class LyricsDisplayPrefs(
    /** Null until the user picks a side. */
    val lyricsAlignment: String? = null,
    val showLyricsTranslation: Boolean = true,
    val showLyricsRomanization: Boolean = true,
    val useAnimatedLyrics: Boolean = false,
    val playbackSpeed: Float = 1f,
    val animatedLyricsBlurEnabled: Boolean = true,
    val animatedLyricsBlurStrength: Float = DEFAULT_LYRICS_BLUR_STRENGTH,
    val lyricsWordHighlightStyle: LyricsWordHighlightStyle = LyricsWordHighlightStyle.DEFAULT,
    val lyricsDuetLayoutEnabled: Boolean = DEFAULT_LYRICS_DUET_LAYOUT_ENABLED,
    val showLyricsBackgroundVocals: Boolean = DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS,
    val showLyricsOnPlayer: Boolean = DEFAULT_SHOW_LYRICS_ON_PLAYER,
    val lyricsFontSizeSp: Float = DEFAULT_LYRICS_FONT_SIZE_SP,
    val typography: LyricsTypography = LyricsTypography(),
    /** Asked for in the lyrics menu, until the lyrics or the app are closed. */
    val keepScreenOn: Boolean = false,
    val alwaysKeepScreenOn: Boolean = false
)

/**
 * Shown until the saved settings are read. Romanization is off, because switching it on starts
 * loading or downloading the Japanese dictionary at once.
 */
internal val UnreadLyricsDisplayPrefs = LyricsDisplayPrefs(showLyricsRomanization = false)

internal fun androidx.datastore.preferences.core.Preferences.toLyricsDisplayPrefs(): LyricsDisplayPrefs =
    LyricsDisplayPrefs(
        lyricsAlignment = this[stringPreferencesKey("lyrics_alignment")],
        showLyricsTranslation = this[booleanPreferencesKey("show_lyrics_translation")] ?: true,
        showLyricsRomanization = this[booleanPreferencesKey("show_lyrics_romanization")] ?: true,
        useAnimatedLyrics = this[booleanPreferencesKey("use_animated_lyrics")] ?: false,
        playbackSpeed = this[floatPreferencesKey("playback_speed")] ?: 1f,
        // The master blur switch turns the lyric blur off along with every other blur.
        animatedLyricsBlurEnabled = (this[booleanPreferencesKey("animated_lyrics_blur_enabled")] ?: true) &&
            this[BlurPreferences.DISABLE_BLUR_ALL_OVER] != true,
        animatedLyricsBlurStrength = this[floatPreferencesKey("animated_lyrics_blur_strength")]
            ?: DEFAULT_LYRICS_BLUR_STRENGTH,
        lyricsWordHighlightStyle = LyricsWordHighlightStyle.fromStorage(this[LYRICS_WORD_HIGHLIGHT_STYLE_KEY]),
        lyricsDuetLayoutEnabled = this[LYRICS_DUET_LAYOUT_KEY] ?: DEFAULT_LYRICS_DUET_LAYOUT_ENABLED,
        showLyricsBackgroundVocals = this[SHOW_LYRICS_BACKGROUND_VOCALS_KEY] ?: DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS,
        showLyricsOnPlayer = this[SHOW_LYRICS_ON_PLAYER_KEY] ?: DEFAULT_SHOW_LYRICS_ON_PLAYER,
        lyricsFontSizeSp = sanitizeLyricsFontSize(this[LYRICS_FONT_SIZE_SP_KEY] ?: DEFAULT_LYRICS_FONT_SIZE_SP),
        typography = LyricsTypography.from(this),
        keepScreenOn = this[booleanPreferencesKey("keep_screen_on_lyrics")] ?: false,
        alwaysKeepScreenOn = this[LYRICS_ALWAYS_KEEP_SCREEN_ON_KEY] ?: false
    )

private data class LyricsPlayerSlice(
    val isLoadingLyrics: Boolean,
    val lyrics: Lyrics?,
    val isPlaying: Boolean,
    val showPauseButton: Boolean,
    val currentSong: Song?,
    val totalDuration: Long
)

internal data class LyricsSheetColors(
    val container: Color,
    val content: Color,
    val controlContainer: Color,
    val controlContent: Color,
    val accent: Color,
    val accentContent: Color,
    val lyricHighlight: Color,
    val playPauseContainer: Color,
    val playPauseContent: Color,
    val syncButtonContainer: Color,
    val syncButtonContent: Color
)

internal fun lyricsSheetColors(colorScheme: ColorScheme): LyricsSheetColors {
    val container = colorScheme.primaryContainer
    val content = colorScheme.onPrimaryContainer
    val accent = colorScheme.primary
    val accentContent = colorScheme.onPrimary

    val playPause = playPauseButtonColors(colorScheme, background = container)

    return LyricsSheetColors(
        container = container,
        content = content,
        controlContainer = colorScheme.surfaceContainerLowest,
        controlContent = colorScheme.onSurface,
        accent = accent,
        accentContent = accentContent,
        lyricHighlight = preferredContrastColor(
            background = container,
            preferred = accent,
            fallback = content
        ),
        playPauseContainer = playPause.container,
        playPauseContent = playPause.content,
        syncButtonContainer = colorScheme.secondaryFixedDim,
        syncButtonContent = colorScheme.onSecondaryFixed
    )
}

private fun preferredContrastColor(
    background: Color,
    preferred: Color,
    fallback: Color,
    minContrastRatio: Double = 4.5
): Color {
    if (contrastRatio(preferred, background) >= minContrastRatio) return preferred
    if (contrastRatio(fallback, background) >= minContrastRatio) return fallback

    val blackContrast = contrastRatio(Color.Black, background)
    val whiteContrast = contrastRatio(Color.White, background)
    return if (blackContrast >= whiteContrast) Color.Black else Color.White
}

private fun contrastRatio(foreground: Color, background: Color): Double {
    val foregroundLuminance = foreground.relativeLuminance()
    val backgroundLuminance = background.relativeLuminance()
    val lighter = maxOf(foregroundLuminance, backgroundLuminance)
    val darker = minOf(foregroundLuminance, backgroundLuminance)
    return (lighter + 0.05) / (darker + 0.05)
}

private fun Color.relativeLuminance(): Double {
    val argb = encodedSrgbArgb()
    val red = linearizedChannel((argb shr 16) and 0xFF)
    val green = linearizedChannel((argb shr 8) and 0xFF)
    val blue = linearizedChannel(argb and 0xFF)
    return (0.2126 * red) + (0.7152 * green) + (0.0722 * blue)
}

private fun Color.encodedSrgbArgb(): Int = (value shr 32).toInt()

private fun linearizedChannel(channel: Int): Double {
    val value = channel / 255.0
    return if (value <= 0.03928) {
        value / 12.92
    } else {
        ((value + 0.055) / 1.055).pow(2.4)
    }
}

/**
 * Corner radius of the lyrics sheet for a predictive-back [progress] (0f = full-screen,
 * 1f = fully dismissed). Returns null at rest so the full-screen surface stays square.
 */
internal fun lyricsSheetCornerRadius(progress: Float): Dp? =
    if (progress > 0f) 32.dp * progress else null

private const val IMMERSIVE_TEXT_SCALE = 1.4f
private const val TEXT_FADE_OUT_MS = 90
private const val TEXT_FADE_IN_MS = 220

/**
 * What the lyrics area shows, with everything the lines of one song need while the next one fades
 * in. [isSynced] is null while there are no lyrics.
 */
private data class ShownLyrics(
    val songId: String?,
    val isSynced: Boolean?,
    val isLoading: Boolean,
    val lyrics: Lyrics?,
    val readings: List<String?>?,
    val listState: LazyListState
)

private fun Lyrics.isTranslated(): Boolean = synced?.any { !it.translation.isNullOrBlank() } == true

/** On wide windows the lyrics and the controls below them stay centered, at most this wide. */
private val LyricsColumnMaxWidth = 720.dp
private val LyricsControlsMaxWidth = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    stablePlayerStateFlow: StateFlow<StablePlayerState>,
    playbackPositionFlow: StateFlow<Long>,
    lyricsSearchUiState: LyricsSearchUiState,
    /** The user is being asked what to do about unreadable embedded lyrics, in a dialog of its own. */
    isAskingAboutEmbeddedLyrics: Boolean,
    resetLyricsForCurrentSong: () -> Unit,
    onSearchLyrics: (Boolean) -> Unit,
    onPickResult: (LyricsSearchResult) -> Unit,
    onManualSearch: (String, String?) -> Unit,
    onImportLyrics: () -> Unit,
    onDismissLyricsSearch: () -> Unit,
    lyricsSyncOffset: Int,
    onLyricsSyncOffsetChange: (Int) -> Unit,
    lyricsTextStyle: TextStyle,
    colorScheme: ColorScheme,
    onBackClick: () -> Unit,
    /** False while the sheet is on its way out, when back belongs to what is behind it. */
    isOpen: Boolean,
    isPlayerExpanded: Boolean,
    onSeekTo: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    immersiveLyricsEnabled: Boolean,
    immersiveLyricsTimeout: Long,
    isImmersiveTemporarilyDisabled: Boolean,
    onSetImmersiveTemporarilyDisabled: (Boolean) -> Unit,
    onSaveLyricsToFile: (Song, Lyrics, LyricsFileFormat) -> Unit,
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    isFavoriteProvider: () -> Boolean,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    modifier: Modifier = Modifier,
    swipeThreshold: Dp = 100.dp,
    highlightOffsetDp: Dp = 32.dp,
    autoscrollAnimationSpec: AnimationSpec<Float>? = null,
    currentSongPlaybackSpeedFlow: StateFlow<Float?>? = null
) {
    // 0 is fully open. One value for the opening and the back gesture, so the gesture stops the other.
    val backProgress = remember { Animatable(1f) }
    LaunchedEffect(isOpen) {
        if (!isOpen) return@LaunchedEffect
        backProgress.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                stiffness = Spring.StiffnessMediumLow,
                dampingRatio = Spring.DampingRatioLowBouncy
            )
        )
    }

    // The lyrics stay open behind a collapsed player, where back belongs to the page.
    if (isPlayerExpanded) {
        LyricsPredictiveBackHandler(
            enabled = isOpen,
            progress = backProgress,
            onBack = onBackClick
        )
    }

    val lyricsPlayerSlice by stablePlayerStateFlow.collectSliceAsState { state ->
        LyricsPlayerSlice(
            isLoadingLyrics = state.isLoadingLyrics,
            lyrics = state.lyrics,
            isPlaying = state.isPlaying,
            showPauseButton = state.showPauseButton,
            currentSong = state.currentSong,
            totalDuration = state.totalDuration
        )
    }
    val sheetColors = remember(colorScheme) { lyricsSheetColors(colorScheme) }
    val backgroundColor = sheetColors.controlContainer
    val onBackgroundColor = sheetColors.controlContent
    val containerColor = sheetColors.container
    val contentColor = sheetColors.content
    val accentColor = sheetColors.accent
    val onAccentColor = sheetColors.accentContent
    val lyricHighlightColor = sheetColors.lyricHighlight
    val playPauseColor = sheetColors.playPauseContainer
    val onPlayPauseColor = sheetColors.playPauseContent

    val isLoadingLyrics = lyricsPlayerSlice.isLoadingLyrics
    val lyrics = lyricsPlayerSlice.lyrics
    val isPlaying = lyricsPlayerSlice.isPlaying
    val currentSong = lyricsPlayerSlice.currentSong

    val hasTranslatedLyrics = remember(lyrics) { lyrics?.isTranslated() == true }

    val hasRomanizedLyrics = remember(lyrics) { lyrics?.canBeRomanized() == true }

    val context = LocalContext.current

    val lyricsPrefs by remember(context) {
        context.dataStore.data
            .map { it.toLyricsDisplayPrefs() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = UnreadLyricsDisplayPrefs)

    val lyricsAlignment = lyricsPrefs.lyricsAlignment ?: defaultLyricsAlignment()
    val showLyricsTranslation = lyricsPrefs.showLyricsTranslation
    val showLyricsRomanization = lyricsPrefs.showLyricsRomanization
    val useAnimatedLyrics = lyricsPrefs.useAnimatedLyrics
    val currentSongPlaybackSpeed by (
        currentSongPlaybackSpeedFlow?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf<Float?>(null) }
        )
    val playbackSpeed = currentSongPlaybackSpeed ?: lyricsPrefs.playbackSpeed
    val animatedLyricsBlurEnabled = lyricsPrefs.animatedLyricsBlurEnabled
    val animatedLyricsBlurStrength = lyricsPrefs.animatedLyricsBlurStrength
    val lyricsWordHighlightStyle = lyricsPrefs.lyricsWordHighlightStyle
    val lyricsDuetLayoutEnabled = lyricsPrefs.lyricsDuetLayoutEnabled
    val showLyricsBackgroundVocals = lyricsPrefs.showLyricsBackgroundVocals
    // Copying follows what the synced view shows, backing vocals included only while they're shown.
    val canCopyLyrics = remember(lyrics, showLyricsBackgroundVocals) {
        LyricsClipboardText.hasCopyableText(lyrics, includeBackground = showLyricsBackgroundVocals)
    }

    val lyricsFontSizeSp = lyricsPrefs.lyricsFontSizeSp
    val sizedLyricsTextStyle = remember(lyricsTextStyle, lyricsFontSizeSp) {
        lyricsTextStyle.withLyricsFontSize(lyricsFontSizeSp)
    }
    val lyricsTypography = lyricsPrefs.typography
    val density = LocalDensity.current
    val plainLyricsTextStyle = remember(sizedLyricsTextStyle, lyricsTypography, density) {
        sizedLyricsTextStyle.plainLyricsStyle(lyricsTypography, density)
    }

    val lyricReadings = rememberLyricReadings(lyrics, enabled = showLyricsRomanization && hasRomanizedLyrics)

    var keepScreenOn by remember { mutableStateOf(lyricsPrefs.keepScreenOn) }
    LaunchedEffect(lyricsPrefs.keepScreenOn) {
        keepScreenOn = lyricsPrefs.keepScreenOn
    }
    val coroutineScope = rememberCoroutineScope()

    val copyLyricsToClipboard = rememberLyricsCopier()
    val lyricsCopiedMessage = stringResource(R.string.lyrics_copied)
    val lineCopiedMessage = stringResource(R.string.lyrics_line_copied)
    val copyLineActionLabel = stringResource(R.string.lyrics_copy_line_action)

    val view = LocalView.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    val shouldKeepAwake = keepScreenOn || lyricsPrefs.alwaysKeepScreenOn

    DisposableEffect(shouldKeepAwake, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            // Turning the screen off by hand withdraws every request.
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                ScreenAwakeCoordinator.request("LyricsSheet", shouldKeepAwake, view)
            }
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && keepScreenOn) {
                keepScreenOn = false
                coroutineScope.launch {
                    context.dataStore.edit { prefs ->
                        prefs[booleanPreferencesKey("keep_screen_on_lyrics")] = false
                    }
                }
            }
        }

        ScreenAwakeCoordinator.request("LyricsSheet", shouldKeepAwake, view)

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            ScreenAwakeCoordinator.request("LyricsSheet", false, view)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val resolvedAutoscrollSpec = autoscrollAnimationSpec
        ?: tween(durationMillis = 450, easing = FastOutSlowInEasing)

    var showFetchLyricsDialog by remember { mutableStateOf(false) }
    var wasResetTriggered by remember { mutableStateOf(false) }
    var showSaveLyricsDialog by remember { mutableStateOf(false) }
    var showSyncControls by remember { mutableStateOf(false) }
    var previewSeekPositionMs by remember(currentSong?.id) { mutableStateOf<Long?>(null) }

    var showSyncedLyrics by remember(lyrics) {
        mutableStateOf(
            when {
                !lyrics?.synced.isNullOrEmpty() -> true
                !lyrics?.plain.isNullOrEmpty() -> false
                else -> null
            }
        )
    }

    val hasSyncedLyrics = remember(lyrics) {
        !lyrics?.synced.isNullOrEmpty()
    }

    // Picking lines for a share card; indices belong to the list shown, so a switch starts over.
    val shareSelection = rememberLyricsShareSelectionState(lyrics, showSyncedLyrics)
    val toggleShareLine = rememberLyricLineToggler(shareSelection)
    // Not part of the selection, which starts over with the next song: an open editor keeps its card.
    var shareCardContent by remember { mutableStateOf<ShareCardContent?>(null) }
    shareCardContent?.let { content ->
        ShareCardEditorDialog(content = content, onDismiss = { shareCardContent = null })
    }
    val shareHighlightColor = lyricHighlightColor.copy(alpha = 0.18f)

    var immersiveMode by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isListDragged by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }

    val hapticFeedback = LocalHapticFeedback.current
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var isSwipeActive by remember { mutableStateOf(false) }
    var hasTriggeredAction by remember { mutableStateOf(false) }
    val swipeThresholdPx = with(LocalDensity.current) { swipeThreshold.toPx() }
    val overlayTranslation = remember { Animatable(0f) }
    val swipeProgress = remember { Animatable(0f) }
    // The offset and the progress change with every move of the finger; these only when it turns.
    val showsSwipeBubble by remember { derivedStateOf { isSwipeActive || swipeProgress.value > 0f } }
    val isSwipeToNext by remember { derivedStateOf { dragOffset < 0 } }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    keepScreenOn = false
                    ScreenAwakeCoordinator.reset(view)
                    coroutineScope.launch {
                        context.dataStore.edit { prefs ->
                            prefs[booleanPreferencesKey("keep_screen_on_lyrics")] = false
                        }
                    }
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(immersiveLyricsEnabled, lastInteractionTime, showSyncedLyrics, isImmersiveTemporarilyDisabled, shareSelection.isActive, isListDragged) {
        if (immersiveLyricsEnabled && showSyncedLyrics == true && !isImmersiveTemporarilyDisabled && !shareSelection.isActive) {
            // Never while the list is under a finger; the time starts over once it is let go.
            if (isListDragged) return@LaunchedEffect
            delay(immersiveLyricsTimeout)
            immersiveMode = true
        } else {
            immersiveMode = false
        }
    }

    // The text changes size in one step behind a short fade. Growing it frame by frame would
    // measure and wrap every visible line again in each of them.
    var textScale by remember { mutableFloatStateOf(1f) }
    val textAlpha = remember { Animatable(1f) }
    LaunchedEffect(immersiveMode) {
        val targetScale = if (immersiveMode) IMMERSIVE_TEXT_SCALE else 1f
        if (textScale != targetScale) {
            textAlpha.animateTo(0f, tween(TEXT_FADE_OUT_MS))
            textScale = targetScale
        }
        textAlpha.animateTo(1f, tween(TEXT_FADE_IN_MS))
    }
    val scaledTextStyle = remember(sizedLyricsTextStyle, textScale) {
        sizedLyricsTextStyle.copy(
            fontSize = sizedLyricsTextStyle.fontSize * textScale,
            lineHeight = sizedLyricsTextStyle.lineHeight * textScale
        )
    }
    val scaledTypography = remember(lyricsTypography, textScale) {
        lyricsTypography.copy(currentExtraSizeSp = lyricsTypography.currentExtraSizeSp * textScale)
    }

    fun resetImmersiveTimer() {
        lastInteractionTime = System.currentTimeMillis()
        immersiveMode = false
    }

    LaunchedEffect(currentSong, lyrics, isLoadingLyrics, isAskingAboutEmbeddedLyrics, isPlayerExpanded) {
        if (currentSong != null && lyrics == null && !isLoadingLyrics) {
            if (!wasResetTriggered) {
                showFetchLyricsDialog = isPlayerExpanded && !isAskingAboutEmbeddedLyrics
            }
        } else if (lyrics != null || isLoadingLyrics) {
            showFetchLyricsDialog = false
            wasResetTriggered = false
        }
    }

    // The song may have changed behind an open card editor; its lyrics can wait until that closes.
    if (showFetchLyricsDialog && shareCardContent == null) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            FetchLyricsDialog(
                uiState = lyricsSearchUiState,
                currentSong = currentSong,
                onConfirm = onSearchLyrics,
                onPickResult = onPickResult,
                onManualSearch = onManualSearch,
                onDismiss = {
                    showFetchLyricsDialog = false
                    onDismissLyricsSearch()
                    if (lyrics == null && !isLoadingLyrics) {
                        onBackClick()
                    }
                },
                onImport = onImportLyrics
            )
        }
    }

    if (showSaveLyricsDialog && lyrics != null && currentSong != null) {
        SaveLyricsDialog(
            lyrics = lyrics,
            onSave = { format ->
                showSaveLyricsDialog = false
                onSaveLyricsToFile(currentSong, lyrics, format)
            },
            onDismiss = { showSaveLyricsDialog = false }
        )
    }

    

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = backProgress.value
                val scale = lerp(1f, 0.92f, p)
                scaleX = scale
                scaleY = scale
                translationY = lerp(0f, size.height * 0.08f, p)
                // The 32dp radius belongs to the shrunken predictive-back card. Applying it
                // at rest rounded the corners of a surface that fills the screen, so the
                // layer behind showed through. Grow it with the gesture and stay square
                // while full-screen.
                lyricsSheetCornerRadius(p)?.let { radius ->
                    clip = true
                    shape = RoundedCornerShape(radius)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        isSwipeActive = true
                        hasTriggeredAction = false
                        dragOffset = 0f
                        resetImmersiveTimer()
                        coroutineScope.launch {
                            swipeProgress.snapTo(0f)
                        }
                    },
                    onDragEnd = {
                        isSwipeActive = false
                        val committed = abs(dragOffset) > swipeThresholdPx && !hasTriggeredAction 
                        
                        if (committed) {
                            if (dragOffset > 0) onPrev() else onNext()
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        }

                        coroutineScope.launch {
                             swipeProgress.animateTo(0f, tween(200))
                             dragOffset = 0f
                        }
                    },
                    onDragCancel = {
                        isSwipeActive = false
                        dragOffset = 0f
                        coroutineScope.launch {
                            swipeProgress.animateTo(0f, tween(200))
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        resetImmersiveTimer()
                        
                        if (!hasTriggeredAction) {
                            dragOffset += dragAmount.x
                            val progress = (abs(dragOffset) / swipeThresholdPx).coerceIn(0f, 1f)
                            
                            coroutineScope.launch {
                                swipeProgress.snapTo(progress)
                            }
                        }
                    }
                )
            },
        containerColor = containerColor,
        contentColor = contentColor,
    ) { paddingValues ->
        val columnMargin = ((LocalWindowInfo.current.containerDpSize.width - LyricsColumnMaxWidth) / 2)
            .coerceAtLeast(0.dp)
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    resetImmersiveTimer()
                }
        ) {
            val initialSyncedLineIndex = remember(lyrics, playbackPositionFlow, lyricsSyncOffset) {
                resolveCurrentLineIndex(
                    lines = lyrics?.synced.orEmpty(),
                    position = (playbackPositionFlow.value + lyricsSyncOffset).coerceAtLeast(0L)
                ).coerceAtLeast(0)
            }
            // Every song has lists of its own, so the next one starts at the top and the one fading
            // out stays where it was.
            val syncedListState = key(currentSong?.id) {
                rememberLazyListState(initialFirstVisibleItemIndex = initialSyncedLineIndex)
            }
            val staticListState = key(currentSong?.id) { rememberLazyListState() }

            Box(
                modifier = Modifier
                    .align(Alignment.Start)
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AnimatedContent(
                    targetState = currentSong,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(300)) + 
                         scaleIn(initialScale = 0.9f, animationSpec = tween(300)))
                        .togetherWith(fadeOut(animationSpec = tween(300)))
                    },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .zIndex(2f)
                        .wrapContentWidth(),
                    // The same song with other details, such as a new favorite, changes in place.
                    contentKey = { it?.id },
                    label = "headerAnimation"
                ) { song ->
                    LyricsTrackInfo(
                        song = song,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                top = 4.dp, bottom = 24.dp, start = columnMargin + 18.dp, end = columnMargin + 18.dp
                            )
                            .background(
                                color = backgroundColor,
                                shape = CircleShape
                            )
                            // Claim taps so they do not reach (and seek to) the lyric line underneath.
                            .pointerInput(Unit) {
                                detectTapGestures { resetImmersiveTimer() }
                            }
                            .wrapContentWidth()
                            .animateContentSize(),
                        backgroundColor = backgroundColor,
                        contentColor = onBackgroundColor,
                        isPlaying = isPlaying
                    )
                }

                AnimatedContent(
                    targetState = ShownLyrics(
                        songId = currentSong?.id,
                        isSynced = showSyncedLyrics,
                        isLoading = isLoadingLyrics,
                        lyrics = lyrics,
                        readings = lyricReadings,
                        listState = if (showSyncedLyrics == true) syncedListState else staticListState
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = textAlpha.value },
                    transitionSpec = {
                        fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing)) using null
                    },
                    contentKey = { it.songId to it.isSynced },
                    label = "lyricsBody"
                ) { shown ->
                    when (shown.isSynced) {
                        null -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    top = 110.dp,
                                    bottom = 24.dp,
                                    start = columnMargin + 24.dp,
                                    end = columnMargin + 24.dp
                                )
                            ) {
                                item(key = "loader_or_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillParentMaxSize()
                                            .padding(top = 48.dp),
                                        contentAlignment = lyricsBoxAlignment(lyricsAlignment)
                                    ) {
                                        if (shown.isLoading) {
                                            LyricsLoadingPlaceholder(
                                                contentColor = contentColor,
                                                accentColor = lyricHighlightColor,
                                                horizontalAlignment = lyricsHorizontalAlignment(lyricsAlignment)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        true -> {
                            shown.lyrics?.synced?.let { synced ->
                                val syncedLines = remember(synced, shown.readings) {
                                    synced.withReadings(shown.readings).toImmutableList()
                                }
                                // Lyrics that fade out must not follow the song that comes after them.
                                val isLeaving = transition.targetState == EnterExitState.PostExit
                                val isDragged by shown.listState.interactionSource.collectIsDraggedAsState()
                                DisposableEffect(isDragged) {
                                    isListDragged = isDragged
                                    onDispose { isListDragged = false }
                                }
                                SyncedLyricsList(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 26.dp - SyncedLineInset),
                                    contentPadding = PaddingValues(
                                        start = columnMargin,
                                        end = columnMargin,
                                        top = 130.dp,
                                        bottom = 100.dp
                                    ),
                                    lines = syncedLines,
                                    listState = shown.listState,
                                    playbackPositionFlow = playbackPositionFlow,
                                    isPlaying = isPlaying,
                                    playbackSpeed = playbackSpeed,
                                    lyricsSyncOffset = lyricsSyncOffset,
                                    positionOverrideMs = previewSeekPositionMs,
                                    accentColor = lyricHighlightColor,
                                    textStyle = scaledTextStyle,
                                    typography = scaledTypography,
                                    onLineClick = { syncedLine ->
                                        if (shareSelection.isActive) {
                                            val index = syncedLines.indexOf(syncedLine)
                                            toggleShareLine(index, shown.lyrics.shareLineText(index, synced = true) != null)
                                        } else {
                                            onSeekTo(
                                                resolveSeekPositionMs(
                                                    lineTimeMs = syncedLine.time.toLong(),
                                                    lyricsSyncOffsetMs = lyricsSyncOffset
                                                )
                                            )
                                        }
                                        resetImmersiveTimer()
                                    },
                                    autoScrollEnabled = !shareSelection.isActive && !isLeaving,
                                    lineModifier = { index ->
                                        if (shareSelection.isActive) {
                                            Modifier.lyricsShareHighlight(index in shareSelection.selected, shareHighlightColor)
                                        } else {
                                            Modifier
                                        }
                                    },
                                    onLineLongClick = { syncedLine ->
                                        resetImmersiveTimer()
                                        copyLyricsToClipboard(
                                            LyricsClipboardText.syncedLine(
                                                syncedLine,
                                                includeBackground = showLyricsBackgroundVocals
                                            ),
                                            lineCopiedMessage
                                        )
                                    },
                                    lineLongClickLabel = copyLineActionLabel,
                                    highlightOffsetDp = highlightOffsetDp,
                                    autoscrollAnimationSpec = resolvedAutoscrollSpec,
                                    useAnimatedLyrics = useAnimatedLyrics,
                                    // Selected lines far from the sung one must stay legible.
                                    dimDistantLines = !shareSelection.isActive,
                                    animatedLyricsBlurEnabled = animatedLyricsBlurEnabled && !shareSelection.isActive,
                                    animatedLyricsBlurStrength = animatedLyricsBlurStrength,
                                    lyricsAlignment = lyricsAlignment,
                                    showTranslation = showLyricsTranslation,
                                    showRomanization = showLyricsRomanization,
                                    wordHighlightStyle = lyricsWordHighlightStyle,
                                    duetLayoutEnabled = lyricsDuetLayoutEnabled,
                                    showBackgroundVocals = showLyricsBackgroundVocals,
                                    footer = {
                                        if (shown.lyrics.areFromRemote) {
                                            item(key = "provider_text") {
                                                ProviderText(
                                                    providerText = context.resources.getString(R.string.lyrics_provided_by),
                                                    uri = context.resources.getString(R.string.lrclib_uri),
                                                    textAlign = TextAlign.Center,
                                                    accentColor = lyricHighlightColor,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 16.dp)
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        false -> {
                            shown.lyrics?.plain?.let { plain ->
                                val isTranslated = remember(shown.lyrics) { shown.lyrics.isTranslated() }
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    state = shown.listState,
                                    contentPadding = PaddingValues(
                                        start = columnMargin + 24.dp,
                                        end = columnMargin + 24.dp,
                                        top = 130.dp,
                                        bottom = 24.dp
                                    )
                                ) {
                                    itemsIndexed(
                                        items = plain,
                                        key = { index, line -> "$index-$line" },
                                        contentType = { _, _ -> "plain_lyrics_line" }
                                    ) { index, line ->
                                        PlainLyricsLine(
                                            line = line,
                                            style = plainLyricsTextStyle,
                                            romanization = shown.readings?.getOrNull(index),
                                            lyricsAlignment = lyricsAlignment,
                                            showTranslation = if (isTranslated) showLyricsTranslation else true,
                                            modifier = if (shareSelection.isActive) {
                                                Modifier
                                                    .fillMaxWidth()
                                                    .lyricsShareHighlight(index in shareSelection.selected, shareHighlightColor)
                                                    .clickable {
                                                        toggleShareLine(index, shown.lyrics.shareLineText(index, synced = false) != null)
                                                    }
                                            } else {
                                                Modifier.fillMaxWidth()
                                            },
                                            onLongClick = if (shareSelection.isActive) {
                                                null
                                            } else {
                                                {
                                                    copyLyricsToClipboard(
                                                        LyricsClipboardText.plainLine(line),
                                                        lineCopiedMessage
                                                    )
                                                }
                                            },
                                            onLongClickLabel = copyLineActionLabel
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(containerColor, Color.Transparent)
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, containerColor)
                            )
                        )
                )
            }

            AnimatedVisibility(
                visible = !immersiveMode,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(containerColor)
                        .padding(bottom = paddingValues.calculateBottomPadding() + 10.dp, end = 16.dp, start = 16.dp)
                        .wrapContentWidth()
                        .widthIn(max = LyricsControlsMaxWidth)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.any { it.pressed }) {
                                         resetImmersiveTimer()
                                    }
                                }
                            }
                        }
                ) {
                                AnimatedVisibility(
                    visible = showSyncedLyrics == true && lyrics?.synced != null && showSyncControls,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    LyricsSyncControls(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        offsetMillis = lyricsSyncOffset,
                        onOffsetChange = onLyricsSyncOffsetChange,
                        backgroundColor = backgroundColor,
                        accentColor = sheetColors.syncButtonContainer,
                        onAccentColor = sheetColors.syncButtonContent,
                        onBackgroundColor = onBackgroundColor
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val playPauseCornerRadius = animateDpAsState(
                        targetValue = if (lyricsPlayerSlice.showPauseButton) 18.dp else 50.dp,
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        label = "playPauseShape"
                    )

                    val playPauseShape = remember(playPauseCornerRadius) {
                        DeferredShape { RoundedCornerShape(playPauseCornerRadius.value) }
                    }

                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(playPauseShape)
                            .background(playPauseColor)
                            .clickable {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPlayPause()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = lyricsPlayerSlice.showPauseButton,
                            label = "playPauseIconAnimation"
                        ) { showPause ->
                            if (showPause) {
                                Icon(
                                    modifier = Modifier.size(32.dp),
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(R.string.cd_pause),
                                    tint = onPlayPauseColor
                                )
                            } else {
                                Icon(
                                    modifier = Modifier.size(32.dp),
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.cd_play),
                                    tint = onPlayPauseColor
                                )
                            }
                        }
                    }

                    LyricsPlaybackSeekBar(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        songId = currentSong?.id,
                        playbackPositionFlow = playbackPositionFlow,
                        backgroundColor = backgroundColor,
                        accentColor = accentColor,
                        totalDuration = lyricsPlayerSlice.totalDuration,
                        onSeekTo = onSeekTo,
                        onSeekPreviewChange = { previewSeekPositionMs = it },
                        isPlaying = isPlaying
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))

                if (shareSelection.isActive) {
                    LyricsShareSelectionBar(
                        state = shareSelection,
                        isEditorOpen = shareCardContent != null,
                        onShare = {
                            val song = currentSong
                            val shownLyrics = lyrics
                            if (song != null && shownLyrics != null) {
                                shareCardContent = shareSelection.cardContent(
                                    song.toShareCardSubject(context.resources),
                                    shownLyrics,
                                    synced = showSyncedLyrics == true
                                )
                            }
                        },
                        containerColor = backgroundColor,
                        contentColor = onBackgroundColor,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                    )
                } else {
                    LyricsFloatingToolbar(
                        modifier = Modifier.padding(horizontal = 0.dp),
                        showSyncedLyrics = showSyncedLyrics,
                        hasSyncedLyrics = hasSyncedLyrics,
                        onShowSyncedLyricsChange = { showSyncedLyrics = it },
                        onNavigateBack = {
                            onBackClick()
                        },
                        onMoreClick = { showMoreSheet = true },
                        backgroundColor = backgroundColor,
                        onBackgroundColor = onBackgroundColor,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                        backProgressProvider = { backProgress.value },
                    )
                }
             }
            }
        }

        if (showMoreSheet) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = MaterialTheme.typography,
                shapes = MaterialTheme.shapes
            ) {
                LyricsMoreBottomSheet(
                    onDismissRequest = { showMoreSheet = false },
                    lyrics = lyrics,
                    showSyncedLyrics = showSyncedLyrics == true,
                    isSyncControlsVisible = showSyncControls,
                    onSaveLyricsAsLrc = { showSaveLyricsDialog = true },
                    canCopyLyrics = canCopyLyrics,
                    onShareLyrics = if (showSyncedLyrics != null && currentSong != null) {
                        {
                            resetImmersiveTimer()
                            // Start from the line being sung, when it has text.
                            val currentIndex = if (showSyncedLyrics == true) {
                                resolveCurrentLineIndex(
                                    lines = lyrics?.synced.orEmpty(),
                                    position = (playbackPositionFlow.value + lyricsSyncOffset).coerceAtLeast(0L)
                                ).takeIf { lyrics?.shareLineText(it, synced = true) != null }
                            } else {
                                null
                            }
                            shareSelection.start(currentIndex)
                        }
                    } else {
                        null
                    },
                    onCopyLyrics = {
                        copyLyricsToClipboard(
                            LyricsClipboardText.fullLyrics(
                                lyrics,
                                includeBackground = showLyricsBackgroundVocals
                            ),
                            lyricsCopiedMessage
                        )
                    },
                    onResetImportedLyrics = {
                        wasResetTriggered = true
                        resetLyricsForCurrentSong()
                    },
                    onToggleSyncControls = {
                        resetImmersiveTimer()
                        showSyncControls = !showSyncControls
                    },
                    isImmersiveTemporarilyDisabled = isImmersiveTemporarilyDisabled,
                    onSetImmersiveTemporarilyDisabled = {
                        resetImmersiveTimer()
                        onSetImmersiveTemporarilyDisabled(it)
                    },
                    keepScreenOn = shouldKeepAwake,
                    isKeepScreenOnFixed = lyricsPrefs.alwaysKeepScreenOn,
                    onKeepScreenOnChange = { enabled ->
                        keepScreenOn = enabled
                        coroutineScope.launch {
                            context.dataStore.edit { prefs ->
                                prefs[booleanPreferencesKey("keep_screen_on_lyrics")] = enabled
                            }
                        }
                    },
                    lyricsAlignment = lyricsAlignment,
                    onLyricsAlignmentChange = { newAlignment ->
                        coroutineScope.launch {
                            context.dataStore.edit { preferences ->
                                preferences[stringPreferencesKey("lyrics_alignment")] = newAlignment
                            }
                        }
                    },
                    hasTranslatedLyrics = hasTranslatedLyrics,
                    hasRomanizedLyrics = hasRomanizedLyrics,
                    showTranslation = showLyricsTranslation,
                    showRomanization = showLyricsRomanization,
                    onShowTranslationChange = { enabled ->
                        resetImmersiveTimer()
                        coroutineScope.launch {
                            context.dataStore.edit { preferences ->
                                preferences[booleanPreferencesKey("show_lyrics_translation")] = enabled
                            }
                        }
                    },
                    onShowRomanizationChange = { enabled ->
                        resetImmersiveTimer()
                        coroutineScope.launch {
                            context.dataStore.edit { preferences ->
                                preferences[booleanPreferencesKey("show_lyrics_romanization")] = enabled
                            }
                        }
                    },
                    immersiveLyricsEnabled = immersiveLyricsEnabled,
                    isShuffleEnabled = isShuffleEnabled,
                    repeatMode = repeatMode,
                    isFavoriteProvider = isFavoriteProvider,
                    onShuffleToggle = {
                        resetImmersiveTimer()
                        onShuffleToggle()
                    },
                    onRepeatToggle = {
                        resetImmersiveTimer()
                        onRepeatToggle()
                    },
                    onFavoriteToggle = {
                        resetImmersiveTimer()
                        onFavoriteToggle()
                    },
                )
            }
        }

       AnimatedVisibility(
            visible = immersiveMode,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp)
        ) {
            FilledIconButton(
                onClick = { resetImmersiveTimer() },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = accentColor,
                    contentColor = onAccentColor
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.cd_show_controls)
                )
            }
        }
       
       if (showsSwipeBubble) {
           val isNext = isSwipeToNext
           // The bubble comes in from the edge the finger moves away from, in every language.
           val overlayAlignment = if (isNext) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
           val icon = if (isNext) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious
           
           Box(
               modifier = Modifier
                   .align(overlayAlignment)
                   .size(100.dp)
                   .absolutePadding(
                       left = if(isNext) 0.dp else 6.dp,
                       right = if(isNext) 6.dp else 0.dp
                   )
                   .graphicsLayer {
                        val widthPx = size.width
                        val initialOffset = if(isNext) widthPx else -widthPx
                        translationX = initialOffset * (1f - swipeProgress.value)

                        scaleX = 0.8f + (swipeProgress.value * 0.2f)
                        scaleY = 0.8f + (swipeProgress.value * 0.2f)
                   }
                   .background(
                        color = accentColor,
                        shape = AbsoluteRoundedCornerShape(
                            topLeft = if(isNext) 360.dp else 8.dp,
                            bottomLeft = if(isNext) 360.dp else 8.dp,
                            topRight = if(isNext) 8.dp else 360.dp,
                            bottomRight = if(isNext) 8.dp else 360.dp
                        )
                   ),
               contentAlignment = Alignment.Center
           ) {
               Icon(
                   imageVector = icon,
                   contentDescription = null,
                   modifier = Modifier.size(48.dp),
                   tint = onAccentColor
               )
           }
       }

      }
    }
}

@Composable
private fun LyricsPlaybackSeekBar(
    songId: String?,
    playbackPositionFlow: StateFlow<Long>,
    backgroundColor: Color,
    accentColor: Color,
    totalDuration: Long,
    onSeekTo: (Long) -> Unit,
    onSeekPreviewChange: (Long?) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val playbackPositionState = playbackPositionFlow.collectAsStateWithLifecycle()

    PlayerSeekBar(
        backgroundColor = backgroundColor,
        primaryColor = accentColor,
        songId = songId,
        currentPositionProvider = { playbackPositionState.value },
        totalDuration = totalDuration,
        onSeek = onSeekTo,
        onSeekPreview = onSeekPreviewChange,
        isPlaying = isPlaying,
        modifier = modifier
    )
}

/** Room inside a synced line's bounds for the glow of its words, which are clipped to them. */
internal val SyncedLineInset = 12.dp

/** The space above and below the text of a synced line. */
internal fun syncedLineVerticalInset(useAnimatedLyrics: Boolean): Dp = if (useAnimatedLyrics) 16.dp else 12.dp

/** Extra space below a line when the singing pauses after it. */
private val PauseGap = 24.dp

/** How far a line may trail the scroll, so a long jump does not tear the list apart. */
private val MaxCascadeOffset = 96.dp

@OptIn(ExperimentalSnapperApi::class)
@Composable
fun SyncedLyricsList(
    lines: ImmutableList<SyncedLine>,
    listState: LazyListState,
    playbackPositionFlow: StateFlow<Long>,
    isPlaying: Boolean,
    playbackSpeed: Float,
    lyricsSyncOffset: Int,
    positionOverrideMs: Long? = null,
    accentColor: Color,
    textStyle: TextStyle,
    typography: LyricsTypography = LyricsTypography(),
    onLineClick: (SyncedLine) -> Unit,
    onLineLongClick: ((SyncedLine) -> Unit)? = null,
    lineLongClickLabel: String? = null,
    // Off while lines are being picked, so the list stays where the user scrolled it.
    autoScrollEnabled: Boolean = true,
    lineModifier: (index: Int) -> Modifier = { Modifier },
    highlightOffsetDp: Dp,
    autoscrollAnimationSpec: AnimationSpec<Float>,
    useAnimatedLyrics: Boolean = false,
    dimDistantLines: Boolean = true,
    animatedLyricsBlurEnabled: Boolean = true,
    animatedLyricsBlurStrength: Float = DEFAULT_LYRICS_BLUR_STRENGTH,
    lyricsAlignment: String = "left",
    showTranslation: Boolean = true,
    showRomanization: Boolean = true,
    wordHighlightStyle: LyricsWordHighlightStyle = LyricsWordHighlightStyle.DEFAULT,
    duetLayoutEnabled: Boolean = true,
    showBackgroundVocals: Boolean = true,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    footer: LazyListScope.() -> Unit = {}
) {
    val density = LocalDensity.current
    // Kept as State and read only in effects, derived state and draw blocks: playback never
    // recomposes the list or its lines, only a line change or a new word being sung does.
    val sampledPlaybackPosition = playbackPositionFlow.collectAsStateWithLifecycle()
    val hasWordTimings = remember(lines) {
        lines.any { !it.words.isNullOrEmpty() || !it.background?.words.isNullOrEmpty() }
    }
    val interpolatedPosition = rememberLyricsPosition(
        sampledPosition = sampledPlaybackPosition,
        lines = lines,
        syncOffsetMs = lyricsSyncOffset,
        isPlaying = isPlaying,
        playbackSpeed = playbackSpeed,
        positionOverrideMs = positionOverrideMs,
        everyFrame = hasWordTimings
    )
    val currentSyncOffset by rememberUpdatedState(lyricsSyncOffset)
    val currentPositionOverride by rememberUpdatedState(positionOverrideMs)
    val positionProvider: () -> Long = remember(interpolatedPosition) {
        { ((currentPositionOverride ?: interpolatedPosition.value) + currentSyncOffset).coerceAtLeast(0L) }
    }
    val isPreviewSeeking = positionOverrideMs != null
    // Hidden backing vocals must not keep their line lit.
    val lineEndTimesMs = remember(lines, showBackgroundVocals) {
        resolveLineEndTimesMs(lines, includeBackground = showBackgroundVocals)
    }
    val litLines by remember(lines, lineEndTimesMs, positionProvider) {
        derivedStateOf {
            resolveLitLines(lines = lines, lineEndTimesMs = lineEndTimesMs, position = positionProvider())
        }
    }
    val pauseGaps by rememberUpdatedState(
        remember(lines, showBackgroundVocals) { resolvePauseGaps(lines, showBackgroundVocals) }
    )
    val linesHaveMultipleVoices = remember(lines) { hasMultipleVoices(lines) }
    val useDuetLayout = duetLayoutEnabled && linesHaveMultipleVoices
    val looks = remember(textStyle, typography, useAnimatedLyrics, density) {
        if (typography.isPlain) null else textStyle.lyricLooks(typography, keepsOneWeight = useAnimatedLyrics, density)
    }
    // Reduced motion keeps the highlight a plain per-syllable switch.
    val effectiveHighlightStyle = if (ValueAnimator.areAnimatorsEnabled()) {
        wordHighlightStyle
    } else {
        LyricsWordHighlightStyle.CLASSIC
    }
    var hasAlignedInitialLine by remember(listState) { mutableStateOf(false) }
    val follow = remember(listState) { LyricsFollow() }
    val cascade = remember(listState) { LyricsScrollCascade() }
    val cascadeEnabled = useAnimatedLyrics && ValueAnimator.areAnimatorsEnabled()
    val maxCascadeOffsetPx = with(density) { MaxCascadeOffset.toPx() }
    if (cascadeEnabled) LyricsScrollCascadeEffect(cascade)

    // The list follows the last line being sung, and waits at the first one before it starts.
    val currentLineIndex = litLines.last.coerceAtLeast(0)
    val latestLineIndex by rememberUpdatedState(currentLineIndex)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val highlightOffsetPx = with(density) { highlightOffsetDp.toPx() }
    val pauseGapPx = with(density) { PauseGap.roundToPx() }
    val snapperLayoutInfo = rememberLazyListSnapperLayoutInfo(
        lazyListState = listState,
        snapOffsetForItem = { layoutInfo, item ->
            val viewportHeight = layoutInfo.endScrollOffset - layoutInfo.startScrollOffset
            // The line itself rests at the highlight, however much space is below it.
            val gapPx = if (pauseGaps.getOrElse(item.index) { false }) pauseGapPx else 0
            highlightSnapOffsetPx(viewportHeight, item.size - gapPx, highlightOffsetPx)
        }
    )
    val flingBehavior = rememberSnapperFlingBehavior(layoutInfo = snapperLayoutInfo)

    LaunchedEffect(follow, snapperLayoutInfo) {
        follow.holdOnUserScroll(
            userScrolling = snapshotFlow { listState.isScrollInProgress && !follow.isBringingLineIn },
            sungLineInPlace = snapshotFlow {
                isLineInPlace(
                    distancePx = snapperLayoutInfo.measuredDistanceToIndexSnap(latestLineIndex),
                    canScrollBackward = listState.canScrollBackward,
                    canScrollForward = listState.canScrollForward
                )
            },
            playing = snapshotFlow { latestIsPlaying }
        )
    }
    if (follow.isHeld) {
        LaunchedEffect(follow, interpolatedPosition, isPlaying, playbackSpeed) {
            follow.resumeOnSeek(
                positionsMs = snapshotFlow { interpolatedPosition.value },
                speed = if (isPlaying) playbackSpeed else 0f,
                nowMs = SystemClock::uptimeMillis
            )
        }
    }

    LaunchedEffect(follow, currentLineIndex, lines.size, isPreviewSeeking, autoScrollEnabled, follow.isHeld) {
        if (isPreviewSeeking) follow.resume()
        if (!autoScrollEnabled || follow.isHeld || currentLineIndex !in lines.indices) return@LaunchedEffect
        if (listState.layoutInfo.totalItemsCount == 0) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        }

        val isOffScreen = snapperLayoutInfo.measuredDistanceToIndexSnap(currentLineIndex) == null
        if (!isPreviewSeeking) cascade.focusOn(currentLineIndex)
        follow.bringIn(currentLineIndex) {
            if (!hasAlignedInitialLine || isPreviewSeeking && isOffScreen) {
                jumpToSnapIndex(listState, snapperLayoutInfo, currentLineIndex)
                hasAlignedInitialLine = true
            } else {
                animateToSnapIndex(
                    listState = listState,
                    layoutInfo = snapperLayoutInfo,
                    targetIndex = currentLineIndex,
                    animationSpec = when {
                        isPreviewSeeking -> tween(durationMillis = 110, easing = FastOutSlowInEasing)
                        useAnimatedLyrics -> LyricsScrollSpring
                        else -> autoscrollAnimationSpec
                    },
                    initialVelocity = if (isPreviewSeeking) 0f else cascade.velocity,
                    onScroll = if (cascadeEnabled && !isPreviewSeeking) cascade::onScroll else null
                )
            }
        }
    }

    // These change how tall the lines are. The list would keep its first visible line in place;
    // this keeps the sung one there instead.
    DisposableEffect(lines, textStyle, looks, showTranslation, showRomanization, showBackgroundVocals) {
        if (!listState.isScrollInProgress) {
            listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == follow.restingLine }
                ?.let { listState.requestScrollToItem(it.index, scrollOffset = -it.offset) }
        }
        onDispose { }
    }
    // Its place also moves with its own height and with the size of the list, which changes while
    // the controls hide, the device turns or the window is resized.
    LaunchedEffect(follow, snapperLayoutInfo) {
        snapshotFlow {
            val restingLine = follow.restingLine
            if (restingLine == LyricsFollow.NO_LINE || listState.isScrollInProgress) {
                0
            } else {
                snapperLayoutInfo.distanceToIndexSnap(restingLine)
            }
        }.collect { distancePx ->
            if (distancePx != 0) listState.dispatchRawDelta(distancePx.toFloat())
        }
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = contentPadding
    ) {
        itemsIndexed(
            items = lines,
            key = { index, item -> "${item.time}_$index" },
            contentType = { _, item ->
                if (item.isInstrumentalBreak(showBackgroundVocals)) "bubbles" else "lyric_line"
            }
        ) { index, line ->
            val lineEndTimeMs = lineEndTimesMs.getOrElse(index) { line.time + 1L }
            val distanceFromCurrent = litLines.distanceTo(index)

            val cascadeModifier = if (cascadeEnabled) {
                Modifier.graphicsLayer { translationY = cascade.offsetPx(index, maxCascadeOffsetPx) }
            } else {
                Modifier
            }

            // A line that only holds backing vocals (after an instrumental marker, or a TTML
            // paragraph sung entirely in the background) shows them instead of the bubbles.
            if (!line.isInstrumentalBreak(showBackgroundVocals)) {
                LyricLineRow(
                    line = line,
                    lineEndTimeMs = lineEndTimeMs,
                    positionProvider = positionProvider,
                    distanceFromCurrent = distanceFromCurrent,
                    useAnimatedLyrics = useAnimatedLyrics,
                    dimDistantLines = dimDistantLines,
                    animatedLyricsBlurEnabled = animatedLyricsBlurEnabled,
                    animatedLyricsBlurStrength = animatedLyricsBlurStrength,
                    lyricsAlignment = resolveLineAlignment(
                        voice = line.voice,
                        userAlignment = lyricsAlignment,
                        duetLayout = useDuetLayout
                    ),
                    showTranslation = showTranslation,
                    showRomanization = showRomanization,
                    showBackgroundVocals = showBackgroundVocals,
                    wordHighlightStyle = effectiveHighlightStyle,
                    accentColor = accentColor,
                    style = textStyle,
                    looks = looks,
                    modifier = cascadeModifier
                        .padding(bottom = if (pauseGaps.getOrElse(index) { false }) PauseGap else 0.dp)
                        .then(lineModifier(index))
                        .fillMaxWidth()
                        .testTag("synced_line_${line.time}"),
                    onLongClick = if (onLineLongClick != null) {
                        { onLineLongClick(line) }
                    } else {
                        null
                    },
                    onLongClickLabel = lineLongClickLabel,
                    onClick = {
                        // The jump to a line this close is too small to end the hold as a seek.
                        if (abs(line.time - positionProvider()) < MIN_NOTICED_SEEK_MS) follow.resume()
                        onLineClick(line)
                    }
                )
            } else {
                BubblesLine(
                    isCurrent = distanceFromCurrent == 0,
                    isPlaying = isPlaying,
                    color = LocalContentColor.current.copy(alpha = 0.6f),
                    modifier = cascadeModifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = SyncedLineInset)
                )
            }
        }
        footer()
    }
}

/** How strongly lines wait to be sung. Their romanization and translation are as legible as they are. */
internal const val WAITING_LYRIC_ALPHA = 0.6f
private const val PLAIN_LYRIC_ALPHA = 0.7f

@Composable
internal fun LyricLineRow(
    line: SyncedLine,
    lineEndTimeMs: Long,
    positionProvider: () -> Long,
    distanceFromCurrent: Int = 100,
    useAnimatedLyrics: Boolean = false,
    dimDistantLines: Boolean = true,
    animatedLyricsBlurEnabled: Boolean = true,
    animatedLyricsBlurStrength: Float = DEFAULT_LYRICS_BLUR_STRENGTH,
    lyricsAlignment: String = "left",
    showTranslation: Boolean = true,
    showRomanization: Boolean = true,
    showBackgroundVocals: Boolean = true,
    wordHighlightStyle: LyricsWordHighlightStyle = LyricsWordHighlightStyle.DEFAULT,
    accentColor: Color,
    style: TextStyle,
    /** Null for the look lyrics have by default, all in [style]. */
    looks: LyricLooks? = null,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit
) {
    val sanitizedLine = remember(line.line) { sanitizeLyricLineText(line.line) }
    val wordClusters = remember(line.words) { buildLyricClusters(line.words) }
    val background = line.background?.takeIf { showBackgroundVocals }
    val backgroundClusters = remember(background) { buildLyricClusters(background?.words) }
    val backgroundText = remember(background) { background?.text?.let(::sanitizeLyricLineText).orEmpty() }
    val lineStartTime = line.time.toLong()
    val isCurrentLine by remember(lineStartTime, lineEndTimeMs, positionProvider) {
        derivedStateOf { positionProvider() in lineStartTime..<lineEndTimeMs }
    }
    // Every line being sung keeps full focus, also when it is not the one the list follows.
    val focusDistance = if (isCurrentLine) 0 else distanceFromCurrent.coerceAtLeast(1)
    val decorativeMotionEnabled = useAnimatedLyrics && ValueAnimator.areAnimatorsEnabled()
    val unhighlightedColor = LocalContentColor.current.copy(alpha = WAITING_LYRIC_ALPHA)
    // Word-by-word lines without plain text/romanization/translation never read lineColor;
    // skipping animateColorAsState avoids recomposing SyncedWordFlow across every line transition.
    val needsAnimatedLineColor = wordClusters.isNullOrEmpty() ||
        (showRomanization && !line.romanization.isNullOrBlank()) ||
        (showTranslation && !line.translation.isNullOrBlank()) ||
        (backgroundClusters.isNullOrEmpty() && backgroundText.isNotBlank())
    val targetLineColor = if (isCurrentLine) accentColor else unhighlightedColor
    // Read while drawing, so a line that takes over does not recompose with every frame of the fade.
    val lineColorState = if (needsAnimatedLineColor) {
        animateColorAsState(
            targetValue = targetLineColor,
            animationSpec = if (decorativeMotionEnabled) {
                tween(durationMillis = LINE_FOCUS_MS, easing = LineFocusEasing)
            } else {
                tween(durationMillis = 160, easing = FastOutSlowInEasing)
            },
            label = "lineColor"
        )
    } else {
        rememberUpdatedState(targetLineColor)
    }
    val lineColor = remember(lineColorState) { ColorProducer { lineColorState.value } }

    val lineStyle = looks?.current ?: style
    // The enhanced view keeps one weight: turning a line bold as it starts makes every letter jump.
    val lineWeight = looks?.current?.fontWeight
        ?: if (useAnimatedLyrics || isCurrentLine) FontWeight.Bold else FontWeight.Normal
    val wrapsAsBold = looks == null && !useAnimatedLyrics
    val fade = looks?.waiting?.let { waiting ->
        val focus = animateFloatAsState(
            targetValue = if (isCurrentLine) 1f else 0f,
            animationSpec = if (decorativeMotionEnabled) {
                tween(durationMillis = LINE_FOCUS_MS, easing = LineFocusEasing)
            } else {
                tween(durationMillis = 160, easing = FastOutSlowInEasing)
            },
            label = "lineLook"
        )
        remember(waiting, focus) { LyricLookFade(waiting, focus) }
    }
    val targetScale = if (decorativeMotionEnabled && focusDistance > 0) 0.94f else 1f
    // On top of the color of a waiting line, so it can only take a little.
    val targetAlpha = if (decorativeMotionEnabled && dimDistantLines) when (focusDistance) {
        0 -> 1f; 1 -> 0.9f; 2 -> 0.8f; else -> 0.7f
    } else 1f
    val targetBlur = if (decorativeMotionEnabled && animatedLyricsBlurEnabled && focusDistance > 0) {
        (focusDistance * animatedLyricsBlurStrength).coerceAtMost(10f).dp
    } else 0.dp

    // Keep line height stable while the visual focus moves. Scaling happens in a graphics layer,
    // so neither the word pulse nor the active-line transition can make the lazy list jump.
    val verticalPadding = syncedLineVerticalInset(useAnimatedLyrics)

    val animatedModifier = if (useAnimatedLyrics) {
        val scaleState = animateFloatAsState(
            targetValue = targetScale,
            animationSpec = tween(durationMillis = LINE_FOCUS_MS, easing = LineFocusEasing),
            label = "lineScale"
        )
        val alphaState = animateFloatAsState(
            targetValue = targetAlpha,
            animationSpec = tween(durationMillis = LINE_FOCUS_MS, easing = LineFocusEasing),
            label = "lineAlpha"
        )
        val blurRadiusState = animateDpAsState(
            targetValue = targetBlur,
            animationSpec = tween(durationMillis = LINE_FOCUS_MS, easing = LineFocusEasing),
            label = "lineBlur"
        )
        val lineBlurEffectCache = remember { BlurEffectCache() }
        modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
                this.alpha = alphaState.value
                transformOrigin = TransformOrigin(
                    pivotFractionX = when (lyricsAlignment) {
                        "center" -> 0.5f
                        "right" -> 1f
                        else -> 0f
                    },
                    pivotFractionY = 0.5f
                )
                // Read the animated blur here, in the draw phase, so the transition doesn't
                // recompose every visible line each frame. The radius is quantized to whole
                // pixels and the RenderEffect (API 31+) is cached between frames.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val radiusPx = blurRadiusState.value.toPx()
                    renderEffect = if (radiusPx > 0.5f) {
                        lineBlurEffectCache.get(radiusPx.roundToInt().toFloat())
                    } else {
                        null
                    }
                }
            }
    } else modifier

    val translationText = line.translation
    val romanizationText = line.romanization

    val secondaryStyle = remember(lineStyle) { lineStyle.asSecondaryLyrics() }
    val secondaryFade = remember(fade) { fade?.let { LyricLookFade(it.waiting.asSecondaryLyrics(), it.focus) } }
    val backgroundStyle = remember(lineStyle) { lineStyle.asBackgroundVocals() }
    val backgroundFade = remember(fade) { fade?.let { LyricLookFade(it.waiting.asBackgroundVocals(), it.focus) } }

    Column(
        modifier = animatedModifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick
            )
            .outlinedLyricsLayer(lineStyle.isOutlined || looks?.waiting?.isOutlined == true)
            .padding(vertical = verticalPadding, horizontal = SyncedLineInset),
        horizontalAlignment = lyricsHorizontalAlignment(lyricsAlignment)
    ) {
        if (!wordClusters.isNullOrEmpty()) {
            // One child per visual word: syllables with no space between them stay together.
            SyncedWordFlow(
                clusters = wordClusters,
                positionProvider = positionProvider,
                rangeStartMs = lineStartTime,
                rangeEndMs = lineEndTimeMs,
                style = lineStyle,
                fontWeight = lineWeight,
                wrapsAsBold = wrapsAsBold,
                highlightedColor = accentColor,
                unhighlightedColor = unhighlightedColor,
                highlightStyle = wordHighlightStyle,
                motionEnabled = decorativeMotionEnabled,
                lyricsAlignment = lyricsAlignment,
                fade = fade
            )
        } else if (sanitizedLine.isNotBlank() && looks != null) {
            LyricLookText(
                text = sanitizedLine,
                style = lineStyle,
                fade = fade,
                color = lineColor,
                lyricsAlignment = lyricsAlignment
            )
        } else if (sanitizedLine.isNotBlank()) {
            LyricLineText(
                line = sanitizedLine,
                style = style,
                color = lineColor,
                fontWeight = lineWeight,
                lyricsAlignment = lyricsAlignment,
                wrapsAsBold = wrapsAsBold
            )
        }

        if (showRomanization && !romanizationText.isNullOrBlank()) {
            LyricLookText(
                text = romanizationText,
                style = secondaryStyle,
                fade = secondaryFade,
                color = lineColor,
                lyricsAlignment = lyricsAlignment,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (!backgroundClusters.isNullOrEmpty()) {
            SyncedWordFlow(
                clusters = backgroundClusters,
                positionProvider = positionProvider,
                rangeStartMs = lineStartTime,
                rangeEndMs = lineEndTimeMs,
                style = backgroundStyle,
                fontWeight = FontWeight.Normal,
                wrapsAsBold = false,
                highlightedColor = accentColor.copy(alpha = accentColor.alpha * BACKGROUND_VOCALS_HIGHLIGHT_ALPHA),
                unhighlightedColor = unhighlightedColor,
                highlightStyle = wordHighlightStyle,
                motionEnabled = false,
                lyricsAlignment = lyricsAlignment,
                fade = backgroundFade,
                modifier = Modifier.padding(top = 4.dp)
            )
        } else if (backgroundText.isNotBlank()) {
            LyricLookText(
                text = backgroundText,
                style = backgroundStyle,
                fade = backgroundFade,
                color = {
                    val color = lineColorState.value
                    color.copy(alpha = color.alpha * BACKGROUND_VOCALS_HIGHLIGHT_ALPHA)
                },
                lyricsAlignment = lyricsAlignment,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (showTranslation && !translationText.isNullOrBlank()) {
            LyricLookText(
                text = translationText,
                style = secondaryStyle,
                fade = secondaryFade,
                color = lineColor,
                lyricsAlignment = lyricsAlignment,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** Backing vocals are drawn a little softer than the line they accompany. */
private const val BACKGROUND_VOCALS_HIGHLIGHT_ALPHA = 0.8f

/** One plain lyrics entry: the sung text, its [romanization], then the rows after its line break. */
@Composable
fun PlainLyricsLine(
    line: String,
    style: TextStyle,
    romanization: String? = null,
    lyricsAlignment: String = "left",
    showTranslation: Boolean = true,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null
) {
    val sanitizedRows = remember(line) { line.split("\n").map(::sanitizeLyricLineText) }
    val primaryText = sanitizedRows.first()
    val translationText = remember(sanitizedRows) { sanitizedRows.drop(1).joinToString("\n") }
    val romanizationText = romanization.orEmpty()
    val textAlign = lyricsTextAlign(lyricsAlignment)

    val translationStyle = remember(style) { style.asSecondaryLyrics() }
    val textColor = LocalContentColor.current.copy(alpha = PLAIN_LYRIC_ALPHA)
    val lineColor = remember(textColor) { ColorProducer { textColor } }
    val outlineModifier = if (style.isOutlined) {
        // Room for the outline of the letters at the edges, which the layer would cut off.
        Modifier.outlinedLyricsLayer(true).padding(horizontal = 2.dp)
    } else {
        Modifier
    }

    val hapticFeedback = LocalHapticFeedback.current
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    // Plain lines have no tap action, so a bare long-press detector stands in for
    // combinedClickable and its tap ripple.
    val longClickModifier = if (onLongClick != null && primaryText.isNotBlank()) {
        Modifier
            .pointerInput(hapticFeedback) {
                detectTapGestures(
                    onLongPress = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnLongClick?.invoke()
                    }
                )
            }
            .semantics(mergeDescendants = true) {
                onLongClick(label = onLongClickLabel) {
                    currentOnLongClick?.invoke()
                    true
                }
            }
    } else {
        Modifier
    }

    Column(modifier = modifier.then(longClickModifier).then(outlineModifier)) {
        if (primaryText.isNotBlank()) {
            LyricText(
                text = primaryText,
                style = style,
                color = lineColor,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth()
            )

            if (romanizationText.isNotBlank()) {
                LyricText(
                    text = romanizationText,
                    style = translationStyle,
                    color = lineColor,
                    textAlign = textAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
            }

            if (showTranslation && translationText.isNotBlank()) {
                LyricText(
                    text = translationText,
                    style = translationStyle,
                    color = lineColor,
                    textAlign = textAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (romanizationText.isNotBlank()) 2.dp else 4.dp)
                )
            }
        }
    }
}

/** This style for lyrics of [fontSizeSp], read in the direction of their own script, not the interface's. */
internal fun TextStyle.withLyricsFontSize(fontSizeSp: Float): TextStyle {
    val lineHeightRatio = if (fontSize.isSp && lineHeight.isSp && fontSize.value > 0f) {
        lineHeight.value / fontSize.value
    } else {
        DEFAULT_LYRICS_LINE_HEIGHT_RATIO
    }
    return copy(
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightRatio).sp,
        textDirection = TextDirection.Content
    )
}

private const val DEFAULT_LYRICS_LINE_HEIGHT_RATIO = 1.18f

private val LeadingTagRegex = Regex("^v\\d+:\\s*", RegexOption.IGNORE_CASE)

internal fun sanitizeLyricLineText(raw: String): String =
    LyricsUtils.stripLrcTimestamps(raw).replace(LeadingTagRegex, "").trimStart()

internal fun sanitizeSyncedWords(words: List<SyncedWord>): List<SyncedWord> =
    buildList {
        words.forEachIndexed { index, word ->
            val sanitized = if (index == 0) LeadingTagRegex.replace(word.word, "") else word.word
            val normalized = sanitized.trim()
            if (normalized.isEmpty()) return@forEachIndexed

            add(
                word.copy(
                    word = normalized,
                    startsNewWord = if (isEmpty()) true else word.startsNewWord
                )
            )
        }
    }

@androidx.compose.runtime.Immutable
internal data class SyncedWordCluster(
    val startIndex: Int,
    val words: List<SyncedWord>
)

internal fun clusterSyncedWords(words: List<SyncedWord>): List<SyncedWordCluster> {
    if (words.isEmpty()) return emptyList()

    val clusters = mutableListOf<SyncedWordCluster>()
    var currentWords = mutableListOf<SyncedWord>()
    var currentStartIndex = 0

    words.forEachIndexed { index, word ->
        if (word.startsNewWord && currentWords.isNotEmpty()) {
            clusters += SyncedWordCluster(startIndex = currentStartIndex, words = currentWords.toList())
            currentWords = mutableListOf()
            currentStartIndex = index
        } else if (currentWords.isEmpty()) {
            currentStartIndex = index
        }

        currentWords += word
    }

    if (currentWords.isNotEmpty()) {
        clusters += SyncedWordCluster(startIndex = currentStartIndex, words = currentWords.toList())
    }

    return clusters
}

internal fun normalizeWordEndTime(
    currentWordTimeMs: Long,
    nextWordTimeMs: Long,
    lineEndTimeMs: Long
): Long {
    val minEnd = currentWordTimeMs + 1L
    val boundedLineEnd = lineEndTimeMs.coerceAtLeast(minEnd)
    return nextWordTimeMs.coerceIn(minEnd, boundedLineEnd)
}

/**
 * A line stays current until the next one starts, or until its last syllable (main or, when
 * shown, backing vocals) has been sung when that runs later, so overlapping duet parts both
 * stay lit.
 */
internal fun resolveLineEndTimeMs(
    line: SyncedLine,
    nextLineStartMs: Int,
    includeBackground: Boolean = true
): Long {
    val words = line.words.orEmpty()
    val backgroundWords = if (includeBackground) line.background?.words.orEmpty() else emptyList()
    if (words.isEmpty() && backgroundWords.isEmpty()) {
        return maxOf(nextLineStartMs.toLong(), line.time + 1L)
    }
    var lastWordStart = Long.MIN_VALUE
    var lastWordEnd = Long.MIN_VALUE
    for (word in words) {
        lastWordStart = maxOf(lastWordStart, word.time.toLong())
        lastWordEnd = maxOf(lastWordEnd, (word.endTime ?: word.time).toLong())
    }
    for (word in backgroundWords) {
        lastWordStart = maxOf(lastWordStart, word.time.toLong())
        lastWordEnd = maxOf(lastWordEnd, (word.endTime ?: word.time).toLong())
    }
    return maxOf(nextLineStartMs.toLong(), lastWordStart + 1L, lastWordEnd)
}

/**
 * When each line stops being current, computed once per lyrics rather than every frame. A line
 * runs until the next line with a different start: lines that share a start (two singers at
 * once) end together instead of the first ending as soon as it begins.
 */
internal fun resolveLineEndTimesMs(
    lines: List<SyncedLine>,
    includeBackground: Boolean = true
): LongArray {
    val endTimes = LongArray(lines.size)
    var nextStartMs = Int.MAX_VALUE
    for (index in lines.indices.reversed()) {
        val line = lines[index]
        val following = lines.getOrNull(index + 1)
        if (following != null && following.time != line.time) nextStartMs = following.time
        endTimes[index] = resolveLineEndTimeMs(line, nextStartMs, includeBackground)
    }
    return endTimes
}

internal fun resolveSeekPositionMs(
    lineTimeMs: Long,
    lyricsSyncOffsetMs: Int
): Long = (lineTimeMs - lyricsSyncOffsetMs.toLong()).coerceAtLeast(0L)

internal fun highlightSnapOffsetPx(
    viewportHeight: Int,
    itemSize: Int,
    highlightOffsetPx: Float
): Int {
    if (viewportHeight <= 0 || itemSize <= 0) return 0
    if (itemSize >= viewportHeight) return 0
    val viewport = viewportHeight.toFloat()
    val halfItem = itemSize / 2f
    val targetCenter = (viewport / 2f) - highlightOffsetPx
    val clampedCenter = targetCenter.coerceIn(halfItem, viewport - halfItem)
    return (clampedCenter - halfItem).roundToInt()
}

/** An off-screen line's distance is an estimate; more than this off, the scroll aims again. */
private const val AIM_TOLERANCE_PX = 2f

/**
 * Scrolls [targetIndex] to its place. The distance to a line off screen is only an estimate, so once
 * the line is measured the scroll goes on at its present speed to where the line really is. It also
 * follows a line whose place moves meanwhile.
 */
internal suspend fun animateToSnapIndex(
    listState: LazyListState,
    layoutInfo: SnapperLayoutInfo,
    targetIndex: Int,
    animationSpec: AnimationSpec<Float>,
    initialVelocity: Float = 0f,
    onScroll: ((frameNanos: Long, consumedPx: Float, velocity: Float) -> Unit)? = null
) {
    val distancePx = layoutInfo.distanceToIndexSnap(targetIndex)
    if (distancePx == 0) return

    listState.scroll {
        val scrolled = AnimationState(initialValue = 0f, initialVelocity = initialVelocity)
        var previous = 0f
        var targetPx = distancePx.toFloat()
        var spec = animationSpec
        var isFirstAim = true
        do {
            var leftPx = 0
            scrolled.animateTo(targetPx, spec, sequentialAnimation = !isFirstAim) {
                val delta = value - previous
                val consumed = scrollBy(delta)
                onScroll?.invoke(lastFrameTimeNanos, consumed, velocity)
                previous = value
                if (abs(delta - consumed) > 0.5f) {
                    cancelAnimation()
                    return@animateTo
                }
                val measuredPx = layoutInfo.measuredDistanceToIndexSnap(targetIndex) ?: return@animateTo
                if (abs(targetPx - value - measuredPx) > AIM_TOLERANCE_PX) {
                    leftPx = measuredPx
                    cancelAnimation()
                }
            }
            targetPx = scrolled.value + leftPx
            spec = landingSpring(leftPx.toFloat(), scrolled.velocity)
            isFirstAim = false
        } while (leftPx != 0)
    }
}

/** Puts [targetIndex] in its place at once. */
internal suspend fun jumpToSnapIndex(
    listState: LazyListState,
    layoutInfo: SnapperLayoutInfo,
    targetIndex: Int
) {
    listState.scrollToItem(targetIndex)
    listState.dispatchRawDelta(layoutInfo.distanceToIndexSnap(targetIndex).toFloat())
}

internal fun resolveCurrentLineIndex(
    lines: List<SyncedLine>,
    position: Long
): Int = resolveLitLines(lines, resolveLineEndTimesMs(lines), position).last

/**
 * The lines being sung: more than one while duet parts overlap or two singers start together.
 * [last] is the line the list follows; every lit line keeps full focus.
 */
internal data class LitLyricLines(val first: Int, val last: Int) {
    /**
     * How many lines [index] is away from the lit ones; 0 inside them. None is lit only before
     * the first line starts, which then counts as the next one.
     */
    fun distanceTo(index: Int): Int = when {
        last < 0 -> index + 1
        index < first -> first - index
        index > last -> index - last
        else -> 0
    }

    companion object {
        val None = LitLyricLines(first = -1, last = -1)
    }
}

/** Runs every frame while word-synced lyrics play, so it reads the precomputed [lineEndTimesMs]. */
internal fun resolveLitLines(
    lines: List<SyncedLine>,
    lineEndTimesMs: LongArray,
    position: Long
): LitLyricLines {
    var first = -1
    var last = -1
    for (index in lines.indices) {
        val endTimeMs = lineEndTimesMs.getOrNull(index) ?: break
        if (position >= lines[index].time && position < endTimeMs) {
            if (first < 0) first = index
            last = index
        }
    }
    return if (last < 0) LitLyricLines.None else LitLyricLines(first, last)
}

@Composable
private fun LyricsTrackInfo(
    song: Song?,
    modifier: Modifier = Modifier,
    backgroundColor: Color,
    contentColor: Color,
    isPlaying: Boolean
) {
    if (song == null) return

    val albumShape = CircleShape

    val spin = rememberLoopingPhase(running = isPlaying, periodMillis = 8000)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SmartImage(
            model = song.albumArtUriString ?: R.drawable.rounded_album_24,
            shape = albumShape,
            contentDescription = stringResource(R.string.cd_cover_art),
            modifier = Modifier
                .size(66.dp)
                .padding(6.dp)
                .graphicsLayer {
                    rotationZ = spin.floatValue * 360f
                }
                .clip(albumShape),
            contentScale = ContentScale.Crop,
            targetSize = coil.size.Size(180, 180)
        )

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(vertical = 6.dp)
                .padding(end = 6.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = titleLabel(song.title),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artistLabel(song.displayArtist),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = contentColor.copy(alpha = 0.7f),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        PlayingEqIcon(
            modifier = Modifier
                .padding(start = 8.dp, end = 18.dp)
                .size(width = 18.dp, height = 16.dp),
            color = contentColor,
            isPlaying = isPlaying
        )
    }
}
