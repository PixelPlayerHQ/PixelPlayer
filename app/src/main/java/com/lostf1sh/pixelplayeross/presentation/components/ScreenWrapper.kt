package com.lostf1sh.pixelplayeross.presentation.components

import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.navigation.isMainRootRoute


private val NavigationBlurRadius = 24.dp

@OptIn(UnstableApi::class)
@Composable
fun ScreenWrapper(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
    ScreenSurface(
        navController = navController,
        navigationBlur = blurPreferences.navigationBlurActive,
        modifier = modifier,
        content = content
    )
}

@Composable
internal fun ScreenSurface(
    navController: NavController,
    navigationBlur: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current

    // Seed from the entry's current state; the observer below keeps it in sync afterwards.
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isResumed = true
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                isResumed = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()
    val myEntry = lifecycleOwner as? androidx.navigation.NavBackStackEntry

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val myRoute = myEntry?.destination?.route
    val isMainRootScreen = isMainRootRoute(myRoute)
    val hasVisibleNonMainRootScreen = visibleEntries.any { entry ->
        entry.destination.route?.let { route -> !isMainRootRoute(route) } == true
    }
    val shouldRunDepthEffects = !isMainRootScreen || hasVisibleNonMainRootScreen

    // The screen behind the top one, during a forward push, a committed pop or an in-progress
    // predictive back gesture, is always previousBackStackEntry. visibleEntries can't tell us
    // this: when a predictive back gesture starts, NavHost prepares and composes the previous
    // entry directly without re-emitting visibleEntries, and after a cancelled gesture the entry
    // lingers in NavHost's transition set, so the dim only showed on every other gesture.
    // previousBackStackEntry is a plain property; reading currentBackStackEntry makes Compose
    // re-read it whenever the back stack changes.
    val previousEntryId = navController.previousBackStackEntry?.id.also { _ -> currentBackStackEntry }
    val shouldDim = myEntry != null && previousEntryId == myEntry.id

    val targetRadius = if (shouldRunDepthEffects && !isResumed) 32f else 0f
    val cornerRadius by animateFloatAsState(
        targetValue = targetRadius,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = "cornerRadius"
    )

    val targetDim = if (shouldRunDepthEffects && shouldDim) 0.4f else 0f
    val dimAlpha by animateFloatAsState(
        targetValue = targetDim,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = "dimAlpha"
    )

    // Navigation blur: the screen behind is blurred along with the dim. RenderEffect needs S.
    val targetBlur = if (navigationBlur && shouldRunDepthEffects && shouldDim) {
        NavigationBlurRadius
    } else {
        0.dp
    }
    val blurRadius by animateDpAsState(
        targetValue = targetBlur,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = "blurRadius"
    )
    val blurEffectCache = remember { BlurEffectCache() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val isTransitioning = cornerRadius > 0.5f || dimAlpha > 0.001f || blurRadius > 0.dp
                compositingStrategy = if (shouldRunDepthEffects && isTransitioning) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
                if (shouldRunDepthEffects && cornerRadius > 0.5f) {
                    this.shape = RoundedCornerShape(cornerRadius.dp)
                    this.clip = true
                } else {
                    this.clip = false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Quantized to 2px steps so the cached RenderEffect is reused between them.
                    val quantizedPx = (blurRadius.toPx() / 2f).roundToInt() * 2f
                    renderEffect = blurEffectCache.get(quantizedPx)
                }
            }
            .background(MaterialTheme.colorScheme.background)
    ) {
        content()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dimAlpha }
                .background(Color.Black)
        )
    }
}
