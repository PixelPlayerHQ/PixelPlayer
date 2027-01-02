package com.pixel.player.presentation.components

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.sanitizeNavBarCornerRadius
import com.pixel.player.presentation.components.player.QueueSource
import com.pixel.player.presentation.components.player.rememberPlayerCoverBackdrop
import com.pixel.player.presentation.components.player.rememberPlayerPanelState
import com.pixel.player.presentation.components.player.resolveQueueSource
import com.pixel.player.presentation.components.scoped.MINI_PLAYER_DISMISS_CARD_FRACTION
import com.pixel.player.presentation.components.scoped.PlayerPageNavigationEffect
import com.pixel.player.presentation.components.scoped.PlayerSheetPredictiveBackHandler
import com.pixel.player.presentation.components.scoped.QueuePredictiveBackHandler
import com.pixel.player.presentation.components.scoped.QueueSheetRuntimeEffects
import com.pixel.player.presentation.components.scoped.SheetMotionController
import com.pixel.player.presentation.components.scoped.computeShouldRenderQueueHost
import com.pixel.player.presentation.components.scoped.miniPlayerHorizontalGesture
import com.pixel.player.presentation.components.scoped.playerContentLayoutFraction
import com.pixel.player.presentation.components.scoped.playerContentOffsetXPx
import com.pixel.player.presentation.components.scoped.playerContentWidthPx
import com.pixel.player.presentation.components.scoped.playerSheetVerticalDragGesture
import com.pixel.player.presentation.components.scoped.rememberFullPlayerCompositionPolicy
import com.pixel.player.presentation.components.scoped.rememberFullPlayerVisualState
import com.pixel.player.presentation.components.scoped.rememberKeepQueueSheetWarm
import com.pixel.player.presentation.components.scoped.rememberMiniPlayerDismissGestureHandler
import com.pixel.player.presentation.components.scoped.rememberMiniPlayerSkipGestureHandler
import com.pixel.player.presentation.components.scoped.rememberPrewarmFullPlayer
import com.pixel.player.presentation.components.scoped.rememberQueueSheetState
import com.pixel.player.presentation.components.scoped.rememberSheetActionHandlers
import com.pixel.player.presentation.components.scoped.rememberSheetBackAndDragState
import com.pixel.player.presentation.components.scoped.rememberSheetInteractionState
import com.pixel.player.presentation.components.scoped.rememberSheetModalOverlayController
import com.pixel.player.presentation.components.scoped.rememberSheetOverlayState
import com.pixel.player.presentation.components.scoped.rememberSheetThemeState
import com.pixel.player.presentation.components.scoped.rememberSheetVisualState
import com.pixel.player.presentation.components.scoped.sheetHorizontalPaddingPx
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.StablePlayerState
import com.pixel.player.ui.theme.LocalPixelPlayerAmoledTheme
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PlayerUiSheetSliceV2(
    val queueSource: QueueSource = QueueSource(label = null, target = null),
    val preparingSongId: String? = null
)

/**
 * What the queue plays from, for the player and the queue alike. An unnamed queue, such as a
 * restored one, is recognised by its songs, so it is resolved off the main thread. A source whose
 * page is gone only keeps its name.
 */
private fun PlayerViewModel.queueSourceFlow(): Flow<QueueSource> = combine(
    queueOrigin,
    playerUiState.map { it.currentPlaybackQueue }.distinctUntilChanged(),
    stablePlayerState.map { it.currentSong }.distinctUntilChanged()
) { origin, queue, song ->
    val source = resolveQueueSource(
        queueName = origin.name,
        recordedSource = origin.source,
        queue = queue,
        currentSong = song
    )
    if (source.target == null || songPages.pageOf(source.target, song) != null) source else source.copy(target = null)
}.flowOn(Dispatchers.Default)

/**
 * V2 real host: no longer delegates to the legacy `UnifiedPlayerSheet`.
 *
 * This path keeps behavior parity, but now owns its own runtime wiring so we can
 * profile and optimize V2 independently while preserving the Experimental switch.
 *
 * The provider parameters are animated by the caller. They are only read while laying out, drawing
 * or handling a gesture, never during composition.
 *
 * @param sheetCollapsedTargetY top edge of the collapsed card.
 * @param navBarVisibility 1 with the bottom bar in place, 0 with it gone or with a side rail.
 * @param navBarDockProgress 1 with the collapsed card beside the collapsed bottom bar, 0 above it.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun UnifiedPlayerSheetV2(
    playerViewModel: PlayerViewModel,
    sheetCollapsedTargetY: () -> Float,
    containerHeight: Dp,
    collapsedPaddingStart: () -> Dp,
    collapsedPaddingEnd: () -> Dp,
    navController: NavHostController,
    navBarVisibility: () -> Float,
    navBarDockProgress: () -> Float,
    hideMiniPlayer: Boolean = false,
    containerWidth: Dp = Dp.Unspecified
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestContext by rememberUpdatedState(context)

    val consentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        playerViewModel.onConsentResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    // Without a MIME type of its own, a file provider would rename "Song.lrc".
    val lyricsFileLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> playerViewModel.onLyricsFileChosen(uri) }

    LaunchedEffect(playerViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                playerViewModel.lyricsFileRequest.collect { fileName ->
                    try {
                        lyricsFileLauncher.launch(fileName)
                    } catch (_: android.content.ActivityNotFoundException) {
                        playerViewModel.sendToast(
                            latestContext.getString(com.pixel.player.R.string.lyrics_save_failed)
                        )
                    }
                }
            }
            launch {
                playerViewModel.toastEvents.collect { message ->
                    Toast.makeText(latestContext, message, Toast.LENGTH_SHORT).show()
                }
            }
            launch {
                playerViewModel.consentRequest.filterNotNull().collect { intentSender ->
                    playerViewModel.onConsentRequestShown()
                    consentLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(intentSender).build()
                    )
                }
            }
        }
    }

    // "Ask me" song tap sheet, shown above any list when a tap is pending.
    SongTapAskSheet(playerViewModel)

    val infrequentPlayerStateReference = playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val infrequentPlayerState = infrequentPlayerStateReference.value

    val currentPositionState = playerViewModel.currentPlaybackPosition.collectAsStateWithLifecycle()
    val positionToDisplayProvider = remember(currentPositionState) {
        { currentPositionState.value }
    }

    val isFavorite by playerViewModel.isCurrentSongFavorite.collectAsStateWithLifecycle()

    val playerUiSheetSlice by remember {
        combine(
            playerViewModel.queueSourceFlow(),
            playerViewModel.playerUiState.map { it.preparingSongId }.distinctUntilChanged()
        ) { queueSource, preparingSongId ->
            PlayerUiSheetSliceV2(queueSource, preparingSongId)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlayerUiSheetSliceV2())
    val nameResources = LocalResources.current
    val queueSource = remember(playerUiSheetSlice.queueSource, nameResources) {
        playerUiSheetSlice.queueSource.withNameLabel(nameResources)
    }
    val nowPlayingControls by playerViewModel.nowPlayingControls.collectAsStateWithLifecycle()
    val preparingSongId = playerUiSheetSlice.preparingSongId

    val currentSheetContentState by playerViewModel.sheetState.collectAsStateWithLifecycle()
    val prewarmFullPlayer = rememberPrewarmFullPlayer(hasCurrentSong = infrequentPlayerState.currentSong != null)

    val playerConfig by playerViewModel.playerConfigSlice.collectAsStateWithLifecycle()
    val navBarCornerRadius = sanitizeNavBarCornerRadius(playerConfig.navBarCornerRadius)
    val navBarStyle = playerConfig.navBarStyle
    val carouselStyle = playerConfig.carouselStyle
    val fullPlayerLoadingTweaks = playerConfig.fullPlayerLoadingTweaks
    val tapBackgroundClosesPlayer = playerConfig.tapBackgroundClosesPlayer
    val useSmoothCorners = playerConfig.useSmoothCorners
    val playerThemePreference = playerConfig.playerThemePreference
    // Horizontal swipes skip tracks and dismissal moves to a downward swipe.
    val miniPlayerSwipeToSkip = playerConfig.miniPlayerSwipeToSkip

    val density = LocalDensity.current
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val scope = rememberCoroutineScope()

    val offsetAnimatable = remember { Animatable(0f) }
    val screenWidthPx = remember(containerWidth, windowWidth, density) {
        if (containerWidth != Dp.Unspecified && containerWidth > 0.dp) {
            with(density) { containerWidth.toPx() }
        } else {
            with(density) { windowWidth.toPx() }
        }
    }
    // On a tablet the card is much narrower than the window it is swiped in.
    val miniPlayerCardWidthPxProvider = remember(
        screenWidthPx,
        collapsedPaddingStart,
        collapsedPaddingEnd,
        density
    ) {
        {
            val sidePaddings = collapsedPaddingStart() + collapsedPaddingEnd()
            screenWidthPx - with(density) { sidePaddings.toPx() }
        }
    }

    // Swipe-to-skip mode. Both live in Animatables that are only ever read inside
    // graphicsLayer, so skipping a track is a draw-phase change and never recomposes the sheet.
    val skipOffsetX = remember { Animatable(0f) }
    val skipContentAlpha = remember { Animatable(1f) }
    // Downward dismiss replaces the horizontal one while swipe-to-skip is on. Travel is the
    // distance from the collapsed card's top edge to just past the bottom of the container.
    val collapsedDismissOffsetY = remember { Animatable(0f) }
    val latestCollapsedTargetY = rememberUpdatedState(sheetCollapsedTargetY)
    val collapsedDismissTravelPxProvider = remember(containerHeight, density) {
        {
            with(density) {
                (containerHeight.toPx() - latestCollapsedTargetY.value() + 24.dp.toPx())
                    .coerceAtLeast(MiniPlayerHeight.toPx())
            }
        }
    }

    // Rounds the card's corners while it is swiped away. Read only while its shape is drawn.
    val swipeDismissProgressProvider = remember(miniPlayerCardWidthPxProvider, collapsedDismissTravelPxProvider) {
        {
            val dismissThresholdPx = miniPlayerCardWidthPxProvider() * MINI_PLAYER_DISMISS_CARD_FRACTION
            val horizontal =
                if (dismissThresholdPx <= 0f) 0f
                else abs(offsetAnimatable.value) / dismissThresholdPx
            val vertical = collapsedDismissOffsetY.value / collapsedDismissTravelPxProvider()
            maxOf(horizontal, vertical).coerceIn(0f, 1f)
        }
    }

    // A preference flip mid-gesture would otherwise strand the card off-centre or faded out.
    LaunchedEffect(miniPlayerSwipeToSkip) {
        if (skipOffsetX.value != 0f) skipOffsetX.snapTo(0f)
        if (skipContentAlpha.value != 1f) skipContentAlpha.snapTo(1f)
        if (collapsedDismissOffsetY.value != 0f) collapsedDismissOffsetY.snapTo(0f)
        if (offsetAnimatable.value != 0f) offsetAnimatable.snapTo(0f)
    }

    val miniPlayerContentHeightPx = remember { with(density) { MiniPlayerHeight.toPx() } }

    val isOutputConnecting = false
    val showPlayerContentArea by remember(infrequentPlayerState.currentSong) {
        derivedStateOf { infrequentPlayerState.currentSong != null }
    }

    val playerContentExpansionFraction = playerViewModel.playerContentExpansionFraction
    val visualOvershootScaleY = remember { Animatable(1f) }
    val initialFullPlayerOffsetY = remember(density) { with(density) { 24.dp.toPx() } }
    val sheetAnimationSpec = remember {
        tween<Float>(durationMillis = ANIMATION_DURATION_MS, easing = FastOutSlowInEasing)
    }
    val sheetMotionController = remember(playerContentExpansionFraction, sheetAnimationSpec) {
        SheetMotionController(
            expansionFraction = playerContentExpansionFraction,
            collapsedYProvider = { latestCollapsedTargetY.value() },
            defaultAnimationSpec = sheetAnimationSpec
        )
    }

    PlayerPageNavigationEffect(navController = navController, playerViewModel = playerViewModel)

    val fullPlayerVisualState = rememberFullPlayerVisualState(
        expansionFraction = playerContentExpansionFraction,
        initialOffsetY = initialFullPlayerOffsetY
    )
    val fullPlayerCompositionPolicy = rememberFullPlayerCompositionPolicy(
        hasCurrentSong = infrequentPlayerState.currentSong != null,
        currentSheetState = currentSheetContentState,
        expansionFraction = playerContentExpansionFraction
    )
    val shouldRenderFullPlayer = fullPlayerCompositionPolicy.shouldRenderFullPlayer

    // The full player stays composed while collapsed. Only its slider needs frequent positions.
    val isPlayerSliderVisible by remember(shouldRenderFullPlayer, playerContentExpansionFraction) {
        derivedStateOf { shouldRenderFullPlayer && playerContentExpansionFraction.value > 0.01f }
    }
    DisposableEffect(isPlayerSliderVisible) {
        playerViewModel.setPlayerSliderVisible(isPlayerSliderVisible)
        onDispose { playerViewModel.setPlayerSliderVisible(false) }
    }

    var previousSheetState by remember { mutableStateOf(currentSheetContentState) }
    LaunchedEffect(showPlayerContentArea, currentSheetContentState) {
        val isExpanded = showPlayerContentArea && currentSheetContentState == PlayerSheetState.EXPANDED
        val wasExpanded = previousSheetState == PlayerSheetState.EXPANDED
        previousSheetState = currentSheetContentState

        val hasArrived = sheetMotionController.animateTo(isExpanded)
        if (hasArrived && showPlayerContentArea && wasExpanded && !isExpanded) {
            // The card lands with a small bounce. It ends by itself even if the sheet moves again.
            scope.launch {
                visualOvershootScaleY.snapTo(0.96f)
                visualOvershootScaleY.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                )
            }
        }
    }

    val sheetVisualState = rememberSheetVisualState(
        playerContentExpansionFraction = playerContentExpansionFraction,
        containerHeight = containerHeight,
        collapsedPaddingStartProvider = collapsedPaddingStart,
        collapsedPaddingEndProvider = collapsedPaddingEnd,
        navBarStyle = navBarStyle,
        navBarCornerRadiusDp = navBarCornerRadius.dp,
        navBarVisibilityProvider = navBarVisibility,
        swipeDismissProgressProvider = swipeDismissProgressProvider
    )
    val playerContentAreaHeightPxProvider = sheetVisualState.playerContentAreaHeightPxProvider
    val overallSheetTopCornerRadiusProvider = sheetVisualState.overallSheetTopCornerRadiusProvider
    val playerContentActualBottomRadiusProvider = sheetVisualState.playerContentActualBottomRadiusProvider
    val currentHorizontalPaddingStartPxProvider = sheetVisualState.currentHorizontalPaddingStartPxProvider
    val currentHorizontalPaddingEndPxProvider = sheetVisualState.currentHorizontalPaddingEndPxProvider

    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val isMediumOrExpandedWidth =
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val isCompactHeight =
        !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val canFitTwoPanes = windowWidth >= 660.dp
    val isFoldableTwoPane = isMediumOrExpandedWidth && !isCompactHeight && canFitTwoPanes

    val queueSheetState = rememberQueueSheetState(
        scope = scope,
        containerHeightPx = with(density) { containerHeight.toPx() },
        density = density,
        showPlayerContentArea = showPlayerContentArea,
        currentSheetContentState = currentSheetContentState,
        isTwoPane = isFoldableTwoPane
    )
    val showQueueSheet = queueSheetState.showQueueSheet
    val allowQueueSheetInteraction = queueSheetState.allowQueueSheetInteraction
    val queueSheetOffset = queueSheetState.queueSheetOffset
    val queueHiddenOffsetPx = queueSheetState.queueHiddenOffsetPx
    val queueSheetController = queueSheetState.queueSheetController

    val sheetBackAndDragState = rememberSheetBackAndDragState(
        showPlayerContentArea = showPlayerContentArea,
        currentSheetContentState = currentSheetContentState
    )
    val keepQueueSheetWarm = rememberKeepQueueSheetWarm(
        canOpenQueue = allowQueueSheetInteraction,
        isDragging = sheetBackAndDragState.isDragging,
        expansionFraction = playerContentExpansionFraction
    )
    val panels = rememberPlayerPanelState()
    var wasTwoPane by rememberSaveable { mutableStateOf(isFoldableTwoPane) }
    LaunchedEffect(isFoldableTwoPane) {
        if (wasTwoPane != isFoldableTwoPane) {
            wasTwoPane = isFoldableTwoPane
            // showQueueSheet is still the old layout's: the queue sheet closes in a later effect.
            if (panels.onLayoutChanged(isFoldableTwoPane, isQueueSheetOpen = showQueueSheet)) {
                queueSheetController.animate(true)
            }
        }
    }
    // The next playback starts on the plain player. A restored one has no song at first either,
    // and keeps its panel.
    var hadPlayerContent by remember { mutableStateOf(false) }
    LaunchedEffect(showPlayerContentArea) {
        if (hadPlayerContent && !showPlayerContentArea) panels.closeAll()
        hadPlayerContent = showPlayerContentArea
    }
    // Focus, and the keyboard with it, must not stay behind on something that is now covered.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(currentSheetContentState, showQueueSheet, panels.isLyricsSheetOpen) {
        focusManager.clearFocus(force = true)
    }
    val canHandlePlayerBack = sheetBackAndDragState.predictiveBackEnabled &&
        (!showQueueSheet || isFoldableTwoPane) &&
        !panels.handlesBack
    val sheetModalOverlayController = rememberSheetModalOverlayController(
        scope = scope,
        queueSheetController = queueSheetController,
        animationDurationMs = ANIMATION_DURATION_MS,
        onCollapsePlayerSheet = { playerViewModel.collapsePlayerSheet() }
    )
    val pendingSaveQueueOverlay = sheetModalOverlayController.pendingSaveQueueOverlay
    val selectedSongForInfo = sheetModalOverlayController.selectedSongForInfo
    val sheetActionHandlers = rememberSheetActionHandlers(
        scope = scope,
        navController = navController,
        playerViewModel = playerViewModel,
        queueSheetController = queueSheetController,
        sheetModalOverlayController = sheetModalOverlayController
    )

    val hapticFeedback = LocalHapticFeedback.current
    val miniDismissGestureHandler = rememberMiniPlayerDismissGestureHandler(
        scope = scope,
        density = density,
        hapticFeedback = hapticFeedback,
        offsetAnimatable = offsetAnimatable,
        screenWidthPx = screenWidthPx,
        cardWidthPxProvider = miniPlayerCardWidthPxProvider,
        onDismissPlaylistAndShowUndo = { playerViewModel.dismissPlaylistAndShowUndo() },
        onDismissStarted = { playerViewModel.setMiniPlayerDismissing(true) },
        onPrevious = { playerViewModel.previousSong() },
        onNext = { playerViewModel.nextSong() }
    )
    val miniSkipGestureHandler = rememberMiniPlayerSkipGestureHandler(
        scope = scope,
        hapticFeedback = hapticFeedback,
        translationXAnimatable = skipOffsetX,
        contentAlphaAnimatable = skipContentAlpha,
        cardWidthPxProvider = miniPlayerCardWidthPxProvider,
        // The card has already slid away, so restarting the current track or moving to another
        // chapter of it, instead of changing the song, would read as the gesture having failed.
        onSkipToNext = { playerViewModel.forceNextSong() },
        onSkipToPrevious = { playerViewModel.forcePreviousSong() }
    )

    QueueSheetRuntimeEffects(
        queueSheetController = queueSheetController,
        queueSheetOffset = queueSheetOffset,
        queueHiddenOffsetPx = queueHiddenOffsetPx,
        showQueueSheet = showQueueSheet,
        allowQueueSheetInteraction = allowQueueSheetInteraction,
        onTopEdgeReached = {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    )

    PlayerSheetPredictiveBackNavHost(
        enabled = canHandlePlayerBack,
        navController = navController,
        playerViewModel = playerViewModel,
        scope = scope,
        sheetMotionController = sheetMotionController
    )

    val queuePredictiveBackProgress = remember { Animatable(0f) }
    val sheetOverlayState = rememberSheetOverlayState(
        density = density,
        showPlayerContentArea = showPlayerContentArea,
        hideMiniPlayer = hideMiniPlayer,
        showQueueSheet = showQueueSheet,
        queueHiddenOffsetPx = queueHiddenOffsetPx,
        queueSheetOffset = queueSheetOffset,
        queuePredictiveBackProgress = queuePredictiveBackProgress
    )
    val internalIsKeyboardVisible = sheetOverlayState.internalIsKeyboardVisible
    val actuallyShowSheetContent = sheetOverlayState.actuallyShowSheetContent
    val isQueueVisible = sheetOverlayState.isQueueVisible
    val queueVisualOpenFractionProvider = sheetOverlayState.queueVisualOpenFractionProvider
    val queueScrimAlphaProvider = sheetOverlayState.queueScrimAlphaProvider
    val showQueueScrim = sheetOverlayState.showQueueScrim
    val isQueueOccludingPlayer = sheetOverlayState.isQueueOccludingPlayer
    val shouldRenderQueueHost = computeShouldRenderQueueHost(
        isKeyboardVisible = internalIsKeyboardVisible,
        isQueueShown = showQueueSheet,
        isSongInfoShown = selectedSongForInfo != null
    )
    val isQueueTelemetryActive = showQueueSheet

    LaunchedEffect(showQueueSheet) {
        playerViewModel.updateQueueSheetVisibility(showQueueSheet)
    }
    // Update underlying callbacks in the same composition commit as the sheet handlers. A Flow
    // handoff would leave folder back disabled until LibraryScreen's next recomposition.
    val isPlayerSheetHandlingBack =
        showPlayerContentArea && currentSheetContentState == PlayerSheetState.EXPANDED
    SideEffect {
        playerViewModel.playerSheetBackCoordinator.updatePlayerSheetHandlingBack(isPlayerSheetHandlingBack)
    }
    DisposableEffect(playerViewModel) {
        onDispose {
            playerViewModel.updateQueueSheetVisibility(false)
            playerViewModel.playerSheetBackCoordinator.updatePlayerSheetHandlingBack(false)
        }
    }

    val albumColorSchemePair by playerViewModel.currentAlbumArtColorSchemePair.collectAsStateWithLifecycle()
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val currentSong = infrequentPlayerState.currentSong
    val sheetThemeState = rememberSheetThemeState(
        albumColorSchemePair = albumColorSchemePair,
        isDarkTheme = isDarkTheme,
        playerThemePreference = playerThemePreference,
        currentSong = currentSong,
        preparingSongId = preparingSongId,
        systemColorScheme = MaterialTheme.colorScheme,
        isAmoledTheme = LocalPixelPlayerAmoledTheme.current
    )
    val albumColorScheme = sheetThemeState.albumColorScheme
    val isPreparingPlayback = sheetThemeState.isPreparingPlayback
    val miniAppearProgress = sheetThemeState.miniAppearProgress
    val playerAreaBackgroundState = sheetThemeState.playerAreaBackground
    val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
    val coverBackdrop = if (blurPreferences.playerCoverBackgroundActive) {
        rememberPlayerCoverBackdrop(
            artworkUri = currentSong?.albumArtUriString,
            containerColor = albumColorScheme.primaryContainer
        )
    } else {
        null
    }
    val isDragging = sheetBackAndDragState.isDragging
    val visualCardShadowElevationState = remember(showQueueSheet, miniAppearProgress, isDragging) {
        derivedStateOf {
            if (
                showQueueSheet ||
                isDragging ||
                playerContentExpansionFraction.isRunning ||
                playerContentExpansionFraction.value > 0.18f
            ) {
                0.dp
            } else {
                (3f * miniAppearProgress.value).dp
            }
        }
    }

    val sheetInteractionState = rememberSheetInteractionState(
        scope = scope,
        sheetMotionController = sheetMotionController,
        playerContentExpansionFraction = playerContentExpansionFraction,
        miniPlayerContentHeightPx = miniPlayerContentHeightPx,
        currentSheetContentState = currentSheetContentState,
        showPlayerContentArea = showPlayerContentArea,
        overallSheetTopCornerRadiusProvider = overallSheetTopCornerRadiusProvider,
        playerContentActualBottomRadiusProvider = playerContentActualBottomRadiusProvider,
        useSmoothCorners = useSmoothCorners,
        isDragging = sheetBackAndDragState.isDragging,
        collapsedDismissOffsetY = collapsedDismissOffsetY,
        collapsedDismissEnabled = miniPlayerSwipeToSkip,
        collapsedDismissTravelPxProvider = collapsedDismissTravelPxProvider,
        onExpandSheetState = { playerViewModel.expandPlayerSheet() },
        onCollapseSheetState = { playerViewModel.collapsePlayerSheet() },
        onDraggingChange = sheetBackAndDragState.onDraggingChange,
        onDraggingPlayerAreaChange = sheetBackAndDragState.onDraggingPlayerAreaChange,
        onCollapsedDismissStarted = { playerViewModel.setMiniPlayerDismissing(true) },
        onCollapsedDismissCommitted = { playerViewModel.dismissPlaylistAndShowUndo() }
    )

    if (!actuallyShowSheetContent) return

    val sheetResources = LocalResources.current
    val currentSongTitle = infrequentPlayerState.currentSong?.title
    val playerSheetSemanticsDescription = remember(
        sheetResources,
        currentSheetContentState,
        currentSongTitle
    ) {
        playerSheetContentDescription(sheetResources, currentSheetContentState, currentSongTitle)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(0, sheetMotionController.translationY.roundToInt()) }
            .height(containerHeight),
        shadowElevation = 0.dp,
        color = Color.Transparent
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (showPlayerContentArea) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                // offsetAnimatable and skipOffsetX are mutually exclusive: the
                                // active horizontal gesture owns one and leaves the other at 0.
                                val appear = miniAppearProgress.value
                                val appearScale = androidx.compose.ui.util.lerp(0.985f, 1f, appear)
                                translationX = offsetAnimatable.value + skipOffsetX.value
                                translationY = collapsedDismissOffsetY.value
                                scaleX = appearScale
                                scaleY = visualOvershootScaleY.value * appearScale
                                alpha = appear * skipContentAlpha.value
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .layout { measurable, constraints ->
                                val targetHeightPx = playerContentAreaHeightPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val startPaddingPx = currentHorizontalPaddingStartPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val endPaddingPx = currentHorizontalPaddingEndPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val innerWidth = (constraints.maxWidth - startPaddingPx - endPaddingPx)
                                    .coerceAtLeast(0)
                                
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = innerWidth,
                                        maxWidth = innerWidth,
                                        minHeight = targetHeightPx,
                                        maxHeight = targetHeightPx
                                    )
                                )
                                layout(constraints.maxWidth, targetHeightPx) {
                                    placeable.placeRelative(startPaddingPx, 0)
                                }
                            }
                            .graphicsLayer {
                                shadowElevation = visualCardShadowElevationState.value.toPx()
                                shape = sheetInteractionState.playerShadowShape
                                clip = false
                            }
                            .drawBehind {
                                drawOutline(
                                    outline = sheetInteractionState.playerCardShape
                                        .createOutline(size, layoutDirection, this),
                                    color = playerAreaBackgroundState.value
                                )
                            }
                            // The top clip goes last: Compose takes the touch and accessibility
                            // bounds of the modifiers below from the innermost clip, and only the
                            // bottom clip reaches above the card.
                            .clip(sheetInteractionState.playerBottomClipShape)
                            .clip(sheetInteractionState.playerTopClipShape)
                            .miniPlayerHorizontalGesture(
                                enabled = currentSheetContentState == PlayerSheetState.COLLAPSED,
                                skipMode = miniPlayerSwipeToSkip,
                                dismissHandler = miniDismissGestureHandler,
                                skipHandler = miniSkipGestureHandler
                            )
                            .playerSheetVerticalDragGesture(
                                enabled = sheetInteractionState.canDragSheet,
                                handler = sheetInteractionState.sheetVerticalDragGestureHandler
                            )
                            .clickable(
                                enabled = tapBackgroundClosesPlayer || currentSheetContentState == PlayerSheetState.COLLAPSED,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                playerViewModel.togglePlayerSheetState()
                            }
                            .semantics {
                                contentDescription = playerSheetSemanticsDescription
                                // Language-independent marker the baseline profile benchmarks
                                // find through UiAutomator's resource id.
                                testTagsAsResourceId = true
                                testTag = playerSheetTestTag(currentSheetContentState)
                            }
                    ) {
                        // Measures the player content at the full container height and, while
                        // the player is expanding or expanded, at the sheet's full width, so the
                        // full player keeps a stable layout across the transition and the card
                        // only clips it. See PlayerSheetHorizontalLayout.
                        Box(
                            modifier = Modifier.layout { measurable, constraints ->
                                val targetContentHeightPx = containerHeight.roundToPx()
                                val fraction = playerContentLayoutFraction(
                                    playerContentExpansionFraction.value,
                                    navBarDockProgress()
                                )
                                val startPaddingPx =
                                    sheetHorizontalPaddingPx(currentHorizontalPaddingStartPxProvider())
                                val endPaddingPx =
                                    sheetHorizontalPaddingPx(currentHorizontalPaddingEndPxProvider())
                                val contentWidthPx = playerContentWidthPx(
                                    cardInnerWidthPx = constraints.maxWidth,
                                    startPaddingPx = startPaddingPx,
                                    endPaddingPx = endPaddingPx,
                                    expansionFraction = fraction
                                )
                                val placeable = measurable.measure(
                                    Constraints.fixed(contentWidthPx, targetContentHeightPx)
                                )
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    placeable.placeRelative(
                                        playerContentOffsetXPx(startPaddingPx, fraction),
                                        0
                                    )
                                }
                            }
                        ) {
                            UnifiedPlayerMiniAndFullLayers(
                                currentSong = infrequentPlayerState.currentSong,
                                infrequentPlayerState = infrequentPlayerState,
                                isOutputConnecting = isOutputConnecting,
                                isPreparingPlayback = isPreparingPlayback,
                                playerContentExpansionFraction = playerContentExpansionFraction,
                                albumColorScheme = albumColorScheme,
                                coverBackdrop = coverBackdrop,
                                bottomSheetOpenFractionProvider = queueVisualOpenFractionProvider,
                                isQueueOccludingPlayer = isQueueOccludingPlayer,
                                isQueueSheetOpen = showQueueSheet && !isFoldableTwoPane,
                                panels = panels,
                                fullPlayerVisualState = fullPlayerVisualState,
                                containerHeight = containerHeight,
                                queueSource = queueSource,
                                nowPlayingControls = nowPlayingControls,
                                currentSheetContentState = currentSheetContentState,
                                carouselStyle = carouselStyle,
                                fullPlayerLoadingTweaks = fullPlayerLoadingTweaks,
                                isSheetDragGestureActive = sheetBackAndDragState.isDraggingPlayerArea,
                                playerViewModel = playerViewModel,
                                currentPositionProvider = positionToDisplayProvider,
                                isFavorite = isFavorite,
                                shouldRenderFullPlayer = shouldRenderFullPlayer,
                                currentHorizontalPaddingStartPxProvider = currentHorizontalPaddingStartPxProvider,
                                currentHorizontalPaddingEndPxProvider = currentHorizontalPaddingEndPxProvider,
                                navBarDockProgress = navBarDockProgress,
                                onShowQueueClicked = sheetActionHandlers.openQueueSheet,
                                onQueueDragStart = sheetActionHandlers.beginQueueDrag,
                                onQueueDrag = sheetActionHandlers.dragQueueBy,
                                onQueueRelease = sheetActionHandlers.endQueueDrag,
                                onSongInfoClick = sheetActionHandlers.onSelectedSongForInfoChange,
                                onEqualizerClick = sheetActionHandlers.onNavigateToEqualizer,
                                onVisualizerClick = sheetActionHandlers.onNavigateToVisualizer,
                                onQueueSourceClick = sheetActionHandlers.onNavigateToQueueSource
                            )
                        }
                    }
                }

                UnifiedPlayerPrewarmLayer(
                    prewarmFullPlayer = prewarmFullPlayer && !shouldRenderFullPlayer,
                    currentSong = infrequentPlayerState.currentSong,
                    containerHeight = containerHeight,
                    albumColorScheme = albumColorScheme,
                    queueSource = queueSource,
                    nowPlayingControls = nowPlayingControls,
                    infrequentPlayerState = infrequentPlayerState,
                    carouselStyle = carouselStyle,
                    fullPlayerLoadingTweaks = fullPlayerLoadingTweaks,
                    playerViewModel = playerViewModel,
                    currentPositionProvider = positionToDisplayProvider,
                    isOutputConnecting = isOutputConnecting,
                    isFavorite = isFavorite,
                    onShowQueueClicked = sheetActionHandlers.openQueueSheet,
                    onQueueDragStart = sheetActionHandlers.beginQueueDrag,
                    onQueueDrag = sheetActionHandlers.dragQueueBy,
                    onQueueRelease = sheetActionHandlers.endQueueDrag
                )
            }

            QueuePredictiveBackHandler(
                enabled = !isFoldableTwoPane && isQueueVisible && !internalIsKeyboardVisible,
                progress = queuePredictiveBackProgress,
                animationDurationMs = ANIMATION_DURATION_MS,
                scope = scope
            ) {
                queueSheetController.animateTo(false)
            }

            // A warm queue is composed, but nobody can see it.
            Box(modifier = Modifier.fillMaxSize().focusReachableWhile { showQueueSheet }) {
                UnifiedPlayerQueueAndSongInfoHost(
                    shouldRenderHost = shouldRenderQueueHost,
                    keepQueueSheetWarm = keepQueueSheetWarm && !isFoldableTwoPane,
                    isQueueTelemetryActive = isQueueTelemetryActive,
                    albumColorScheme = albumColorScheme,
                    queueScrimAlphaProvider = queueScrimAlphaProvider,
                    showQueueScrim = showQueueScrim && !isFoldableTwoPane,
                    showQueueSheet = showQueueSheet && !isFoldableTwoPane,
                    queueSheetOffset = queueSheetOffset,
                    queuePredictiveBackProgress = queuePredictiveBackProgress,
                    currentQueueSourceName = queueSource.label.orEmpty(),
                    infrequentPlayerState = infrequentPlayerState,
                    playerViewModel = playerViewModel,
                    selectedSongForInfo = selectedSongForInfo,
                    selectedSongQueueIndex = sheetModalOverlayController.selectedSongQueueIndex,
                    onSelectedSongForInfoChange = sheetActionHandlers.onSelectedSongForInfoChange,
                    onAnimateQueueSheet = sheetActionHandlers.animateQueueSheet,
                    onBeginQueueDrag = sheetActionHandlers.beginQueueDrag,
                    onDragQueueBy = sheetActionHandlers.dragQueueBy,
                    onEndQueueDrag = sheetActionHandlers.endQueueDrag,
                    onLaunchSaveQueueOverlay = sheetActionHandlers.onLaunchSaveQueueOverlay,
                    onNavigateToAlbum = sheetActionHandlers.onNavigateToAlbum,
                    onNavigateToArtist = sheetActionHandlers.onNavigateToArtist,
                    onNavigateToArtistById = sheetActionHandlers.onNavigateToArtistById,
                    onNavigateToGenre = sheetActionHandlers.onNavigateToGenre
                )
            }
        }
    }

    UnifiedPlayerSaveQueueLayer(
        pendingOverlay = pendingSaveQueueOverlay,
        onDismissOverlay = { sheetModalOverlayController.dismissSaveQueueOverlay() }
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerSheetPredictiveBackNavHost(
    enabled: Boolean,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    scope: CoroutineScope,
    sheetMotionController: SheetMotionController
) {
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    PlayerSheetPredictiveBackHandler(
        enabled = enabled,
        registrationKey = currentBackStackEntry?.id,
        scope = scope,
        sheetMotionController = sheetMotionController,
        isExpanded = { playerViewModel.sheetState.value == PlayerSheetState.EXPANDED },
        onCollapse = { playerViewModel.collapsePlayerSheet() }
    )
}
