package com.pixel.player.presentation.components

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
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
import com.pixel.player.presentation.components.player.rememberPlayerCoverBackdrop
import com.pixel.player.presentation.components.scoped.PlayerAlbumNavigationEffect
import com.pixel.player.presentation.components.scoped.PlayerArtistNavigationEffect
import com.pixel.player.presentation.components.scoped.PlayerSheetPredictiveBackHandler
import com.pixel.player.presentation.components.scoped.QueuePredictiveBackHandler
import com.pixel.player.presentation.components.scoped.QueueSheetRuntimeEffects
import com.pixel.player.presentation.components.scoped.SheetMotionController
import com.pixel.player.presentation.components.scoped.computeShouldRenderQueueHost
import com.pixel.player.presentation.components.scoped.miniPlayerHorizontalGesture
import com.pixel.player.presentation.components.scoped.playerContentOffsetXPx
import com.pixel.player.presentation.components.scoped.playerContentWidthPx
import com.pixel.player.presentation.components.scoped.playerSheetVerticalDragGesture
import com.pixel.player.presentation.components.scoped.rememberFullPlayerCompositionPolicy
import com.pixel.player.presentation.components.scoped.rememberFullPlayerVisualState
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
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.StablePlayerState
import com.pixel.player.ui.theme.LocalPixelPlayerAmoledTheme
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PlayerUiSheetSliceV2(
    val currentQueueSourceName: String = "",
    val currentQueueSource: PlaybackQueueSource? = null,
    val preparingSongId: String? = null
)

/**
 * V2 real host: no longer delegates to the legacy `UnifiedPlayerSheet`.
 *
 * This path keeps behavior parity, but now owns its own runtime wiring so we can
 * profile and optimize V2 independently while preserving the Experimental switch.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun UnifiedPlayerSheetV2(
    playerViewModel: PlayerViewModel,
    sheetCollapsedTargetY: Float,
    containerHeight: Dp,
    collapsedStateHorizontalPadding: Dp = 12.dp,
    collapsedStateHorizontalPaddingStart: Dp = collapsedStateHorizontalPadding,
    collapsedStateHorizontalPaddingEnd: Dp = collapsedStateHorizontalPadding,
    navController: NavHostController,
    hideMiniPlayer: Boolean = false,
    isNavBarHidden: Boolean = false,
    containerWidth: Dp = Dp.Unspecified
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestContext by rememberUpdatedState(context)

    val writePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        playerViewModel.onWritePermissionResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    val deletePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        playerViewModel.onDeletePermissionResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    LaunchedEffect(playerViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                playerViewModel.toastEvents.collect { message ->
                    Toast.makeText(latestContext, message, Toast.LENGTH_SHORT).show()
                }
            }
            launch {
                playerViewModel.writePermissionRequest.collect { intentSender ->
                    writePermissionLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(intentSender).build()
                    )
                }
            }
            launch {
                playerViewModel.deletePermissionRequest.collect { intentSender ->
                    deletePermissionLauncher.launch(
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
        playerViewModel.playerUiState
            .map { state ->
                PlayerUiSheetSliceV2(
                    currentQueueSourceName = state.currentQueueSourceName,
                    currentQueueSource = state.currentQueueSource,
                    preparingSongId = state.preparingSongId
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlayerUiSheetSliceV2())
    val currentQueueSourceName = playerUiSheetSlice.currentQueueSourceName
    val currentQueueSource = playerUiSheetSlice.currentQueueSource
    val nowPlayingControls by playerViewModel.nowPlayingControls.collectAsStateWithLifecycle()
    val preparingSongId = playerUiSheetSlice.preparingSongId

    val currentSheetContentState by playerViewModel.sheetState.collectAsStateWithLifecycle()
    val predictiveBackCollapseProgressState = playerViewModel.predictiveBackCollapseFraction.collectAsStateWithLifecycle()
    val predictiveBackSwipeEdge by playerViewModel.predictiveBackSwipeEdge.collectAsStateWithLifecycle()
    val prewarmFullPlayer = rememberPrewarmFullPlayer(infrequentPlayerState.currentSong?.id)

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
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val offsetAnimatable = remember { Animatable(0f) }
    val screenWidthPx = remember(containerWidth, configuration, density) {
        if (containerWidth != Dp.Unspecified && containerWidth > 0.dp) {
            with(density) { containerWidth.toPx() }
        } else {
            with(density) { configuration.screenWidthDp.dp.toPx() }
        }
    }
    val dismissThresholdPx = remember(screenWidthPx) { screenWidthPx * 0.4f }

    // Swipe-to-skip mode. Both live in Animatables that are only ever read inside
    // graphicsLayer, so skipping a track is a draw-phase change and never recomposes the sheet.
    val skipOffsetX = remember { Animatable(0f) }
    val skipContentAlpha = remember { Animatable(1f) }
    // Downward dismiss replaces the horizontal one while swipe-to-skip is on. Travel is the
    // distance from the collapsed card's top edge to just past the bottom of the container.
    val collapsedDismissOffsetY = remember { Animatable(0f) }
    val collapsedDismissTravelPx = remember(containerHeight, sheetCollapsedTargetY, density) {
        with(density) {
            (containerHeight.toPx() - sheetCollapsedTargetY + 24.dp.toPx())
                .coerceAtLeast(MiniPlayerHeight.toPx())
        }
    }

    // Only the dismiss tracks feed this: the corner-radius morph it drives has to be resolved at
    // composition, and swipe-to-skip is a frequent gesture that must stay out of that path.
    val swipeDismissProgress by remember(dismissThresholdPx, collapsedDismissTravelPx) {
        derivedStateOf {
            val horizontal =
                if (dismissThresholdPx == 0f) 0f
                else abs(offsetAnimatable.value) / dismissThresholdPx
            val vertical = collapsedDismissOffsetY.value / collapsedDismissTravelPx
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

    val screenHeightPx = remember(configuration, density) {
        with(density) { configuration.screenHeightDp.dp.toPx() }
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
    val sheetAnimationMutex = remember { MutatorMutex() }
    val sheetExpandedTargetY = 0f
    val initialY =
        if (currentSheetContentState == PlayerSheetState.COLLAPSED) sheetCollapsedTargetY
        else sheetExpandedTargetY
    val currentSheetTranslationY = remember { Animatable(initialY) }
    val sheetMotionController = remember(
        currentSheetTranslationY,
        playerContentExpansionFraction,
        sheetAnimationMutex,
        sheetAnimationSpec
    ) {
        SheetMotionController(
            translationY = currentSheetTranslationY,
            expansionFraction = playerContentExpansionFraction,
            mutex = sheetAnimationMutex,
            defaultAnimationSpec = sheetAnimationSpec,
            expandedY = sheetExpandedTargetY
        )
    }

    PlayerArtistNavigationEffect(
        navController = navController,
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        sheetMotionController = sheetMotionController,
        playerViewModel = playerViewModel
    )
    PlayerAlbumNavigationEffect(
        navController = navController,
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        sheetMotionController = sheetMotionController,
        playerViewModel = playerViewModel
    )

    val fullPlayerVisualState = rememberFullPlayerVisualState(
        expansionFraction = playerContentExpansionFraction,
        initialOffsetY = initialFullPlayerOffsetY
    )
    val fullPlayerCompositionPolicy = rememberFullPlayerCompositionPolicy(
        currentSongId = infrequentPlayerState.currentSong?.id,
        currentSheetState = currentSheetContentState,
        expansionFraction = playerContentExpansionFraction
    )
    val shouldRenderFullPlayer = fullPlayerCompositionPolicy.shouldRenderFullPlayer

    DisposableEffect(shouldRenderFullPlayer) {
        playerViewModel.setSliderUiMounted(shouldRenderFullPlayer)
        onDispose { playerViewModel.setSliderUiMounted(false) }
    }

    suspend fun animatePlayerSheet(
        targetExpanded: Boolean,
        animationSpec: androidx.compose.animation.core.AnimationSpec<Float> = sheetAnimationSpec,
        initialVelocity: Float = 0f
    ) {
        sheetMotionController.animateTo(
            targetExpanded = targetExpanded,
            canExpand = showPlayerContentArea,
            collapsedY = sheetCollapsedTargetY,
            animationSpec = animationSpec,
            initialVelocity = initialVelocity
        )
    }

    LaunchedEffect(sheetCollapsedTargetY, sheetMotionController) {
        sheetMotionController.syncToExpansion(sheetCollapsedTargetY)
    }

    var previousSheetState by remember { mutableStateOf(currentSheetContentState) }
    LaunchedEffect(showPlayerContentArea, currentSheetContentState) {
        val targetExpanded = showPlayerContentArea && currentSheetContentState == PlayerSheetState.EXPANDED
        val shouldBounceCollapse =
            showPlayerContentArea &&
                previousSheetState == PlayerSheetState.EXPANDED &&
                currentSheetContentState == PlayerSheetState.COLLAPSED

        previousSheetState = currentSheetContentState
        animatePlayerSheet(targetExpanded = targetExpanded)

        if (showPlayerContentArea) {
            scope.launch {
                visualOvershootScaleY.snapTo(1f)
                if (targetExpanded) {
                    visualOvershootScaleY.animateTo(
                        targetValue = 1f,
                        animationSpec = keyframes {
                            durationMillis = 50
                            1.0f at 0
                            1.05f at 125
                            1.0f at 250
                        }
                    )
                } else if (shouldBounceCollapse) {
                    visualOvershootScaleY.snapTo(0.96f)
                    visualOvershootScaleY.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    )
                } else {
                    visualOvershootScaleY.snapTo(1f)
                }
            }
        } else {
            scope.launch { visualOvershootScaleY.snapTo(1f) }
        }
    }

    val sheetVisualState = rememberSheetVisualState(
        showPlayerContentArea = showPlayerContentArea,
        collapsedStateHorizontalPadding = collapsedStateHorizontalPadding,
        collapsedStateHorizontalPaddingStart = collapsedStateHorizontalPaddingStart,
        collapsedStateHorizontalPaddingEnd = collapsedStateHorizontalPaddingEnd,
        predictiveBackCollapseProgressState = predictiveBackCollapseProgressState,
        predictiveBackSwipeEdge = predictiveBackSwipeEdge,
        currentSheetContentState = currentSheetContentState,
        playerContentExpansionFraction = playerContentExpansionFraction,
        containerHeight = containerHeight,
        currentSheetTranslationY = currentSheetTranslationY,
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        navBarStyle = navBarStyle,
        navBarCornerRadiusDp = navBarCornerRadius.dp,
        isNavBarHidden = isNavBarHidden,
        isPlaying = infrequentPlayerState.isPlaying,
        hasCurrentSong = infrequentPlayerState.currentSong != null,
        swipeDismissProgress = swipeDismissProgress
    )
    val currentBottomPadding = sheetVisualState.currentBottomPadding
    val baseBottomPadding = sheetVisualState.baseBottomPadding
    val playerContentAreaHeightPxProvider = sheetVisualState.playerContentAreaHeightPxProvider
    val visualSheetTranslationYProvider = sheetVisualState.visualSheetTranslationYProvider
    val overallSheetTopCornerRadiusProvider = sheetVisualState.overallSheetTopCornerRadiusProvider
    val playerContentActualBottomRadiusProvider = sheetVisualState.playerContentActualBottomRadiusProvider
    val currentHorizontalPaddingStartPxProvider = sheetVisualState.currentHorizontalPaddingStartPxProvider
    val currentHorizontalPaddingEndPxProvider = sheetVisualState.currentHorizontalPaddingEndPxProvider

    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val isMediumOrExpandedWidth =
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val isCompactHeight =
        !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val canFitTwoPanes = screenWidthDp >= 660.dp
    val isFoldableTwoPane = isMediumOrExpandedWidth && !isCompactHeight && canFitTwoPanes


    val queueSheetState = rememberQueueSheetState(
        scope = scope,
        screenHeightPx = screenHeightPx,
        density = density,
        currentBottomPadding = currentBottomPadding,
        showPlayerContentArea = showPlayerContentArea,
        currentSheetContentState = currentSheetContentState
    )
    val showQueueSheet = queueSheetState.showQueueSheet
    val allowQueueSheetInteraction = queueSheetState.allowQueueSheetInteraction
    val queueSheetOffset = queueSheetState.queueSheetOffset
    val queueSheetHeightPx = queueSheetState.queueSheetHeightPx
    val queueHiddenOffsetPx = queueSheetState.queueHiddenOffsetPx
    val queueSheetController = queueSheetState.queueSheetController

    LaunchedEffect(isFoldableTwoPane) {
        if (isFoldableTwoPane && showQueueSheet) {
            queueSheetController.animateTo(false)
        }
    }
    val onQueueSheetHeightPxChange = queueSheetState.onQueueSheetHeightPxChange

    val sheetBackAndDragState = rememberSheetBackAndDragState(
        showPlayerContentArea = showPlayerContentArea,
        currentSheetContentState = currentSheetContentState
    )
    val canHandlePlayerBack by remember(
        sheetBackAndDragState.predictiveBackEnabled,
        showQueueSheet,
        isFoldableTwoPane
    ) {
        derivedStateOf {
            sheetBackAndDragState.predictiveBackEnabled &&
                (!showQueueSheet || isFoldableTwoPane)
        }
    }
    val velocityTracker = remember { VelocityTracker() }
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
        sheetMotionController = sheetMotionController,
        queueSheetController = queueSheetController,
        sheetModalOverlayController = sheetModalOverlayController,
        sheetCollapsedTargetY = sheetCollapsedTargetY
    )

    val hapticFeedback = LocalHapticFeedback.current
    val miniDismissGestureHandler = rememberMiniPlayerDismissGestureHandler(
        scope = scope,
        density = density,
        hapticFeedback = hapticFeedback,
        offsetAnimatable = offsetAnimatable,
        screenWidthPx = screenWidthPx,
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
        screenWidthPx = screenWidthPx,
        onSkipToNext = { playerViewModel.nextSong() },
        // The card has already slid away, so restarting the current track instead of stepping
        // back would read as the gesture having failed.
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
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        sheetExpandedTargetY = sheetExpandedTargetY,
        sheetMotionController = sheetMotionController,
        animationDurationMs = ANIMATION_DURATION_MS,
        onSwipeEdgeChanged = { playerViewModel.updatePredictiveBackSwipeEdge(it) }
    )

    val queuePredictiveBackProgress = remember { Animatable(0f) }
    val sheetOverlayState = rememberSheetOverlayState(
        density = density,
        showPlayerContentArea = showPlayerContentArea,
        hideMiniPlayer = hideMiniPlayer,
        showQueueSheet = showQueueSheet,
        queueHiddenOffsetPx = queueHiddenOffsetPx,
        screenHeightPx = screenHeightPx,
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
    val isPlayerSheetHandlingBack = canHandlePlayerBack || (!isFoldableTwoPane && isQueueVisible && !internalIsKeyboardVisible)
    SideEffect {
        playerViewModel.playerSheetBackCoordinator.updatePlayerSheetHandlingBack(isPlayerSheetHandlingBack)
    }
    DisposableEffect(playerViewModel) {
        onDispose {
            playerViewModel.updateQueueSheetVisibility(false)
            playerViewModel.playerSheetBackCoordinator.updatePlayerSheetHandlingBack(false)
        }
    }

    val activePlayerSchemePair by playerViewModel.activePlayerColorSchemePair.collectAsStateWithLifecycle()
    val themedAlbumArtUri by playerViewModel.currentThemedAlbumArtUri.collectAsStateWithLifecycle()
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val currentSong = infrequentPlayerState.currentSong
    val sheetThemeState = rememberSheetThemeState(
        activePlayerSchemePair = activePlayerSchemePair,
        isDarkTheme = isDarkTheme,
        playerThemePreference = playerThemePreference,
        currentSong = currentSong,
        themedAlbumArtUri = themedAlbumArtUri,
        preparingSongId = preparingSongId,
        systemColorScheme = MaterialTheme.colorScheme,
        isAmoledTheme = LocalPixelPlayerAmoledTheme.current
    )
    val albumColorScheme = sheetThemeState.albumColorScheme
    val miniPlayerScheme = sheetThemeState.miniPlayerScheme
    val isPreparingPlayback = sheetThemeState.isPreparingPlayback
    val miniAppearProgress = sheetThemeState.miniAppearProgress
    val playerAreaBackground = sheetThemeState.playerAreaBackground
    val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
    val coverBackdrop = if (blurPreferences.playerCoverBackgroundActive) {
        rememberPlayerCoverBackdrop(
            artworkUri = currentSong?.albumArtUriString,
            containerColor = sheetThemeState.targetPlayerAreaBackground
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
        velocityTracker = velocityTracker,
        sheetMotionController = sheetMotionController,
        playerContentExpansionFraction = playerContentExpansionFraction,
        currentSheetTranslationY = currentSheetTranslationY,
        visualOvershootScaleY = visualOvershootScaleY,
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        sheetExpandedTargetY = sheetExpandedTargetY,
        miniPlayerContentHeightPx = miniPlayerContentHeightPx,
        currentSheetContentState = currentSheetContentState,
        showPlayerContentArea = showPlayerContentArea,
        overallSheetTopCornerRadiusProvider = overallSheetTopCornerRadiusProvider,
        playerContentActualBottomRadiusProvider = playerContentActualBottomRadiusProvider,
        useSmoothCorners = useSmoothCorners,
        isDragging = sheetBackAndDragState.isDragging,
        collapsedDismissOffsetY = collapsedDismissOffsetY,
        collapsedDismissEnabled = miniPlayerSwipeToSkip,
        collapsedDismissTravelPx = collapsedDismissTravelPx,
        onAnimateSheet = { targetExpanded, animationSpec, initialVelocity ->
            if (animationSpec == null) {
                animatePlayerSheet(targetExpanded = targetExpanded)
            } else {
                animatePlayerSheet(
                    targetExpanded = targetExpanded,
                    animationSpec = animationSpec,
                    initialVelocity = initialVelocity
                )
            }
        },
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
            .offset { IntOffset(0, visualSheetTranslationYProvider().roundToInt()) }
            .height(containerHeight),
        shadowElevation = 0.dp,
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = currentBottomPadding)
        ) {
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
                            .background(
                                color = playerAreaBackground,
                                shape = sheetInteractionState.playerShadowShape
                            )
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
                                val fraction = playerContentExpansionFraction.value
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
                                miniPlayerScheme = miniPlayerScheme,
                                overallSheetTopCornerRadiusProvider = overallSheetTopCornerRadiusProvider,
                                infrequentPlayerState = infrequentPlayerState,
                                isOutputConnecting = isOutputConnecting,
                                isPreparingPlayback = isPreparingPlayback,
                                playerContentExpansionFraction = playerContentExpansionFraction,
                                albumColorScheme = albumColorScheme,
                                coverBackdrop = coverBackdrop,
                                bottomSheetOpenFractionProvider = queueVisualOpenFractionProvider,
                                isQueueOccludingPlayer = isQueueOccludingPlayer,
                                fullPlayerVisualState = fullPlayerVisualState,
                                containerHeight = containerHeight,
                                currentQueueSourceName = currentQueueSourceName,
                                currentQueueSource = currentQueueSource,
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
                                onShowQueueClicked = sheetActionHandlers.openQueueSheet,
                                onQueueDragStart = sheetActionHandlers.beginQueueDrag,
                                onQueueDrag = sheetActionHandlers.dragQueueBy,
                                onQueueRelease = sheetActionHandlers.endQueueDrag,
                                onSongInfoClick = { song -> sheetActionHandlers.onSelectedSongForInfoChange(song) },
                                onEqualizerClick = sheetActionHandlers.onNavigateToEqualizer,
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
                    currentQueueSourceName = currentQueueSourceName,
                    currentQueueSource = currentQueueSource,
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

            UnifiedPlayerQueueAndSongInfoHost(
                shouldRenderHost = shouldRenderQueueHost,
                keepQueueSheetWarm = currentSheetContentState == PlayerSheetState.EXPANDED &&
                    !internalIsKeyboardVisible,
                isQueueTelemetryActive = isQueueTelemetryActive,
                albumColorScheme = albumColorScheme,
                queueScrimAlphaProvider = queueScrimAlphaProvider,
                showQueueScrim = showQueueScrim && !isFoldableTwoPane,
                showQueueSheet = showQueueSheet && !isFoldableTwoPane,
                queueHiddenOffsetPx = queueHiddenOffsetPx,
                queueSheetOffset = queueSheetOffset,
                queuePredictiveBackProgress = queuePredictiveBackProgress,
                queueSheetHeightPx = queueSheetHeightPx,
                onQueueSheetHeightPxChange = onQueueSheetHeightPxChange,
                currentQueueSourceName = currentQueueSourceName,
                infrequentPlayerState = infrequentPlayerState,
                playerViewModel = playerViewModel,
                selectedSongForInfo = selectedSongForInfo,
                onSelectedSongForInfoChange = sheetActionHandlers.onSelectedSongForInfoChange,
                onAnimateQueueSheet = sheetActionHandlers.animateQueueSheet,
                onBeginQueueDrag = sheetActionHandlers.beginQueueDrag,
                onDragQueueBy = sheetActionHandlers.dragQueueBy,
                onEndQueueDrag = sheetActionHandlers.endQueueDrag,
                onLaunchSaveQueueOverlay = sheetActionHandlers.onLaunchSaveQueueOverlay,
                onNavigateToAlbum = sheetActionHandlers.onNavigateToAlbum,
                onNavigateToArtist = sheetActionHandlers.onNavigateToArtist,
                onNavigateToGenre = sheetActionHandlers.onNavigateToGenre
            )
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
    sheetCollapsedTargetY: Float,
    sheetExpandedTargetY: Float,
    sheetMotionController: SheetMotionController,
    animationDurationMs: Int,
    onSwipeEdgeChanged: (Int?) -> Unit
) {
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    PlayerSheetPredictiveBackHandler(
        enabled = enabled,
        playerViewModel = playerViewModel,
        sheetCollapsedTargetY = sheetCollapsedTargetY,
        sheetExpandedTargetY = sheetExpandedTargetY,
        sheetMotionController = sheetMotionController,
        animationDurationMs = animationDurationMs,
        onSwipeEdgeChanged = onSwipeEdgeChanged,
        registrationKey = currentBackStackEntry?.id
    )
}
