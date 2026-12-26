package com.pixel.player.presentation.components

import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LocalHostDefaultProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.pixel.player.presentation.navigation.LocalScreenHostDefaults
import com.pixel.player.presentation.navigation.LocalScreenMotion
import com.pixel.player.presentation.navigation.SCREEN_TRANSITION_DURATION
import com.pixel.player.presentation.navigation.ScreenMotionRole
import com.pixel.player.pista.PistaBackdrop
import com.pixel.player.presentation.navigation.isMainRootRoute
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlin.math.roundToInt

private const val NavigationBlurRadiusDp = 24f

/** Settings-style lists stay readable on wide windows: centered, at most this wide. See [LocalScreenSideMargins]. */
val SettingsContentMaxWidth: Dp = 840.dp

/** The same for the library, Search and pages of songs, whose rows hold more side by side. */
val SongListMaxWidth: Dp = 880.dp

/** Corner radius of a depth surface while it waits off-screen or behind another one. */
private const val RestingCornerRadiusDp = 32f

/** Depth effects never run longer than this, whatever the host transition's clock. */
private const val DepthEffectMaxMillis = 350

private val DepthEffectEasing = CubicBezierEasing(0.5f, 0f, 0.8f, 0.2f)

private val LocalPageColor = staticCompositionLocalOf<MutableState<Color>?> { null }

/**
 * Tells the wrapper around a page with a palette of its own which [color] the page is painted in,
 * so that what the wrapper draws over the page matches it.
 */
@Composable
fun ReportPageColor(color: Color) {
    val pageColor = LocalPageColor.current ?: return
    SideEffect { pageColor.value = color }
}

@OptIn(UnstableApi::class)
@Composable
fun ScreenWrapper(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    contentMaxWidth: Dp = Dp.Unspecified,
    fadeUnderNavigationButtons: Boolean = true,
    content: @Composable () -> Unit
) {
    val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
    ScreenSurface(
        navController = navController,
        navigationBlur = blurPreferences.navigationBlurActive,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = modifier,
        contentMaxWidth = contentMaxWidth,
        fadeUnderNavigationButtons = fadeUnderNavigationButtons,
        content = content
    )
}

/**
 * A navigation destination's surface. During a predictive back swipe the leaving screen follows
 * the finger (it shrinks and drifts toward the swipe side), and the screen behind zooms in under a
 * palette-tinted layer, blurred with navigation blur on. Both continue from the released frame
 * when the back commits. Forward navigation slides the next screen in over the previous one.
 * With system animations off, the screens only cross-fade in place.
 */
@Composable
internal fun ScreenSurface(
    navController: NavController,
    navigationBlur: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    contentMaxWidth: Dp = Dp.Unspecified,
    fadeUnderNavigationButtons: Boolean = true,
    content: @Composable () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current

    // Every navigate and pop commit emits currentBackStackEntry, so reading it here is what
    // recomposes this surface; the synchronous navController properties below are then re-read.
    val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val myEntry = lifecycleOwner as? NavBackStackEntry
    val myRoute = myEntry?.destination?.route
    val isMainRootScreen = isMainRootRoute(myRoute)
    val hasVisibleNonMainRootScreen = visibleEntries.any { entry ->
        entry.destination.route?.let { route -> !isMainRootRoute(route) } == true
    }
    // visibleEntries lags a push by a frame or more. A main-root screen that waited for it would
    // start receding late and pop into the transition half-way, so the top entry, which changes
    // synchronously with navigate(), counts as well. Pops are unaffected: the leaving screen stays
    // in visibleEntries until its exit finishes.
    val topRoute = navController.currentBackStackEntry?.destination?.route.also { _ -> currentBackStackEntry }
    val hasDeeperScreenOnTop = topRoute?.let { !isMainRootRoute(it) } == true
    val shouldRunDepthEffects = !isMainRootScreen || hasVisibleNonMainRootScreen || hasDeeperScreenOnTop

    // The screen behind the top one, during a forward push, a committed pop or an in-progress
    // predictive back gesture, is always previousBackStackEntry. visibleEntries can't tell us
    // this: when a predictive back gesture starts, NavHost prepares and composes the previous
    // entry directly without re-emitting visibleEntries, and after a cancelled gesture the entry
    // lingers in NavHost's transition set, so the dim only showed on every other gesture.
    val previousEntryId = navController.previousBackStackEntry?.id.also { _ -> currentBackStackEntry }
    val shouldDim = myEntry != null && previousEntryId == myEntry.id

    // The layer over the screen behind is always there to keep the screens apart; navigation blur
    // decides whether it is the blurred, palette-tinted one or a plain dark one.
    val dimPeak = if (navigationBlur) ScreenSurfaceMotion.BlurScrimAlpha else ScreenSurfaceMotion.ContrastScrimAlpha
    val primary = MaterialTheme.colorScheme.primary
    val scrimColor = remember(primary, navigationBlur) {
        lerp(
            Color.Black, primary,
            if (navigationBlur) ScreenSurfaceMotion.BlurScrimTint else ScreenSurfaceMotion.ContrastScrimTint
        )
    }

    val transition = animatedVisibilityScope.transition
    val screenMotion = LocalScreenMotion.current
    val durationMillis = screenMotion?.durationMillis(myEntry?.id) ?: SCREEN_TRANSITION_DURATION
    val depthMillis = minOf(durationMillis, DepthEffectMaxMillis)
    // Linear while seeking, so the surfaces follow the finger. Easing is applied only to the
    // reveal and the committed dismissal below.
    val surfaceVisibility = transition.animateFloat(
        transitionSpec = { tween(durationMillis, easing = LinearEasing) },
        label = "screenSurfaceVisibility"
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }

    val motionRole = screenMotion?.role(myEntry?.id)
    val gestureShare = screenMotion?.gestureShare ?: 1f
    val isTopEntry = (navController.currentBackStackEntry?.id == myEntry?.id).also { _ -> currentBackStackEntry }
    // A back gesture is committed once the stack pops: the leaving entry, the top until then, stops
    // being the top and the one behind takes its place. A cancelled gesture does neither, so it
    // simply seeks back.
    val popCommitted = when (motionRole) {
        ScreenMotionRole.Dismiss -> !isTopEntry
        ScreenMotionRole.Return -> isTopEntry
        else -> false
    }
    // Captured once at commit: both surfaces continue from exactly this sought frame. Read without
    // observation, or the wrapper would recompose on every frame of the clock.
    val progressAtRelease = remember(myEntry?.id, popCommitted) {
        val visibility = Snapshot.withoutReadObservation { surfaceVisibility.value }
        when {
            !popCommitted -> 0f
            motionRole == ScreenMotionRole.Return -> visibility
            else -> 1f - visibility
        }
    }

    val cornerRadius = transition.animateFloat(
        transitionSpec = { tween(depthMillis, easing = FastOutSlowInEasing) },
        label = "cornerRadius"
    ) { state ->
        val offStage = state == EnterExitState.PostExit || state == EnterExitState.PreEnter
        if (shouldRunDepthEffects && offStage) RestingCornerRadiusDp else 0f
    }
    val depth = transition.animateFloat(
        transitionSpec = { tween(depthMillis, easing = DepthEffectEasing) },
        label = "depth"
    ) { state ->
        val offStage = state == EnterExitState.PostExit || state == EnterExitState.PreEnter
        if (shouldRunDepthEffects && shouldDim && offStage) 1f else 0f
    }

    // The screen behind a back gesture keeps its full dim and blur for the whole drag and most of
    // the commit, and clears only as the leaving screen disappears; the depth tween above would
    // finish well before the longer back clock. The role alone is not enough: it outlives the pop
    // that set it, and only a screen still entering is being returned to.
    val isReturning = motionRole == ScreenMotionRole.Return && transition.currentState == EnterExitState.PreEnter
    // These clocks only affect layers and drawing; reading them in composition would rebuild the
    // wrapper every animation frame.
    fun depthAmount(): Float = if (screenMotion?.reducedMotion == true) {
        0f
    } else if (shouldRunDepthEffects && isReturning) {
        if (popCommitted) {
            1f - ScreenSurfaceMotion.behindClear(
                FloatingSurfaceMotion.releaseFraction(surfaceVisibility.value, progressAtRelease)
            )
        } else 1f
    } else depth.value

    val blurEffectCache = remember { BlurEffectCache() }
    // Screens arrive from the end side of the reading direction and leave towards it.
    val endSide = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Keep both the graphicsLayer modifier and its compositingStrategy stable across the
                // screen's lifetime: flipping the strategy mid-transition flashes the outgoing screen
                // for a frame. Main root tab switches skip the offscreen layer while no deeper screen
                // is visible. Blur shares this layer, reusing a cached, 2px-quantized RenderEffect.
                .graphicsLayer {
                    var radius = cornerRadius.value
                    val visibility = surfaceVisibility.value.coerceIn(0f, 1f)
                    var surfaceAlpha = 1f
                    if (shouldRunDepthEffects && screenMotion != null) {
                        if (screenMotion.reducedMotion) {
                            surfaceAlpha = ScreenSurfaceMotion.reducedMotionAlpha(motionRole, visibility)
                            radius = 0f
                        } else when (motionRole) {
                            ScreenMotionRole.Reveal -> {
                                val reveal = FastOutSlowInEasing.transform(visibility)
                                transformOrigin = TransformOrigin(.5f, .5f)
                                scaleX = FloatingSurfaceMotion.scale(reveal, 0f)
                                scaleY = scaleX
                                translationX = endSide * size.width * (1f - reveal)
                                radius = FloatingSurfaceMotion.CornerRadiusDp * (1f - reveal)
                                surfaceAlpha = FastOutSlowInEasing.transform(visibility)
                            }
                            ScreenMotionRole.Dismiss -> {
                                val progress = 1f - visibility
                                val backProgress = ScreenSurfaceMotion.gestureProgress(
                                    if (popCommitted) progressAtRelease else progress, gestureShare
                                )
                                val commit = if (popCommitted) {
                                    FloatingSurfaceMotion.releaseFraction(progress, progressAtRelease)
                                } else 0f
                                val close = ScreenSurfaceMotion.exitClose(commit)
                                transformOrigin = TransformOrigin(.5f, .5f)
                                scaleX = ScreenSurfaceMotion.exitScale(close, backProgress)
                                scaleY = scaleX
                                // Drifts toward the side the swipe started from while dragging, then
                                // always leaves to the side it came from.
                                translationX = size.width * ScreenSurfaceMotion.exitHorizontalTravel(
                                    ScreenSurfaceMotion.exitSlide(commit), backProgress, screenMotion.swipeDirection, endSide
                                )
                                // Slightly follows the finger up and down; on release it settles back
                                // from where it was while the screen leaves.
                                translationY = ScreenSurfaceMotion.leavingFollow(screenMotion.swipeEdge.dragY, density) *
                                    ScreenSurfaceMotion.verticalFollow(backProgress) * (1f - close).coerceIn(0f, 1f)
                                radius = FloatingSurfaceMotion.CornerRadiusDp *
                                    (backProgress + (1f - backProgress) * close.coerceIn(0f, 1f))
                                surfaceAlpha = 1f - if (popCommitted) ScreenSurfaceMotion.exitFade(commit) else 0f
                            }
                            ScreenMotionRole.Recede -> {
                                // Shares the incoming screen's clock and easing: the previous screen
                                // slides away as the next one arrives from the other side.
                                val departure = FastOutSlowInEasing.transform(1f - visibility)
                                transformOrigin = TransformOrigin(.5f, 1f)
                                translationX = -endSide * size.width * .25f * departure
                                scaleX = 1f - .04f * departure
                                scaleY = scaleX
                                radius = FloatingSurfaceMotion.CornerRadiusDp * departure
                            }
                            ScreenMotionRole.Return -> if (isReturning) {
                                // Zooms in from slightly smaller until it fills the display, following
                                // the finger and then springing the rest of the way once committed.
                                val zoom = ScreenSurfaceMotion.returnProgress(
                                    visibility, progressAtRelease, popCommitted, gestureShare
                                )
                                transformOrigin = TransformOrigin(.5f, .5f)
                                scaleX = ScreenSurfaceMotion.returnScale(zoom)
                                scaleY = scaleX
                                // Follows the finger too, more gently, and settles as it fills the display.
                                val behindProgress = ScreenSurfaceMotion.gestureProgress(
                                    if (popCommitted) progressAtRelease else visibility, gestureShare
                                )
                                val settled = if (popCommitted) ScreenSurfaceMotion.spatial.transform(
                                    FloatingSurfaceMotion.releaseFraction(visibility, progressAtRelease)
                                ) else 0f
                                translationY = ScreenSurfaceMotion.behindFollow(screenMotion.swipeEdge.dragY, density) *
                                    ScreenSurfaceMotion.verticalFollow(behindProgress) * (1f - settled).coerceIn(0f, 1f)
                                radius = FloatingSurfaceMotion.CornerRadiusDp * (1f - zoom).coerceIn(0f, 1f)
                            } else {
                                // The role outlives its pop. Once the screen is no longer entering it
                                // must draw untransformed.
                                radius = 0f
                            }
                            null -> Unit
                        }
                    }
                    alpha = surfaceAlpha
                    compositingStrategy = if (shouldRunDepthEffects) {
                        CompositingStrategy.Offscreen
                    } else {
                        CompositingStrategy.Auto
                    }
                    if (shouldRunDepthEffects && radius > 0.5f) {
                        shape = RoundedCornerShape(radius.dp)
                        clip = true
                    } else {
                        clip = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val blurDp = if (navigationBlur) NavigationBlurRadiusDp * depthAmount() else 0f
                        // Quantized to 2px steps so the cached RenderEffect is reused between them.
                        val quantizedPx = (blurDp.dp.toPx() / 2f).roundToInt() * 2f
                        renderEffect = blurEffectCache.get(quantizedPx)
                    }
                }
                .background(MaterialTheme.colorScheme.background)
        ) {
            // NavHost gets its back events through a bridge; the screen's own handlers belong to
            // the dispatcher outside it.
            val hostDefaults = LocalScreenHostDefaults.current
            val pageColor = remember { mutableStateOf(Color.Unspecified) }
            val body: @Composable () -> Unit = {
                CompositionLocalProvider(LocalPageColor provides pageColor) {
                    PistaBackdrop {
                        if (contentMaxWidth.isSpecified) {
                            ProvideScreenSideMargins(maxContentWidth = contentMaxWidth, content = content)
                        } else {
                            content()
                        }
                    }
                }
            }
            if (hostDefaults != null) {
                CompositionLocalProvider(LocalHostDefaultProvider provides hostDefaults, content = body)
            } else {
                body()
            }
            // Main tabs draw a fade of their own that also covers the navigation bar.
            if (fadeUnderNavigationButtons && !isMainRootScreen) {
                NavigationButtonsFade(pageColor, Modifier.align(Alignment.BottomCenter))
            }
        }

        // Covers the whole display, not the (scaled, clipped) screen behind, and sits between that
        // screen and the leaving one, so the two always read as separate.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val alpha = depthAmount() * dimPeak
                    if (alpha > 0.001f) drawRect(scrimColor, alpha = alpha)
                }
        )
    }
}

/**
 * Fades the page out under the back, home and recents buttons, so scrolled text does not run
 * through them. It has no height with gesture navigation, which has nothing to tap there.
 */
@Composable
private fun NavigationButtonsFade(reportedColor: State<Color>, modifier: Modifier = Modifier) {
    val appBackground = MaterialTheme.colorScheme.background
    val pageColor = reportedColor.value.takeOrElse { appBackground }
    val fade = remember(pageColor) {
        Brush.verticalGradient(0f to pageColor.copy(alpha = 0f), .5f to pageColor.copy(alpha = .85f), 1f to pageColor)
    }
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsBottomHeight(WindowInsets.tappableElement)
            .background(fade)
    )
}
