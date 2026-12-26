package com.pixel.player.presentation.splash

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.pista.PistaSettings
import com.pixel.player.pista.PistaTitleFont
import com.pixel.player.pista.pageColor
import com.pixel.player.pista.textColor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val SystemSplashWaitTimeoutMs = 700L
private const val LineDurationMs = 450
private const val HoldMs = 160L
private const val FadeDurationMs = 200

/** Frames the app is drawn for under the splash, which loads its shaders and first covers. */
private const val AppWarmUpFrames = 3

/** What [PixelPlayerSplash], the system splash and the app under them tell each other. */
@Stable
class PixelPlayerSplashState {
    /** Set when the system splash view is removed; the animation starts then. */
    var systemSplashGone by mutableStateOf(false)

    /** True while the splash covers the app completely, so the app need not be drawn or animated. */
    var hidesApp by mutableStateOf(false)
        internal set
}

/**
 * Pista's opening, drawn over the app right after the system splash hands over. It starts on the
 * frame the system splash shows, a progress line at its beginning, plays the line to its end while
 * the name rises above it, and fades into the app. All of it lasts less than a second.
 */
@Composable
fun PixelPlayerSplash(
    state: PixelPlayerSplashState,
    isAppReady: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val look by remember(context) { PistaSettings.get(context) }.look.collectAsStateWithLifecycle()
    val accent = Color(look.accent)
    val startBackground = colorResource(R.color.splash_background)
    val startAccent = colorResource(R.color.splash_glyph)
    val unit = systemSplashDensity()
    val currentOnFinished by rememberUpdatedState(onFinished)

    val blend = remember { Animatable(0f) }
    val line = remember { Animatable(0f) }
    val name = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    val isAppNeeded = remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withTimeoutOrNull(SystemSplashWaitTimeoutMs) {
            snapshotFlow { state.systemSplashGone }.first { it }
        }
        coroutineScope {
            launch { blend.animateTo(1f, tween(300)) }
            launch { line.animateTo(1f, tween(LineDurationMs, easing = FastOutSlowInEasing)) }
            launch {
                delay(LineDurationMs / 3L)
                name.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
            }
        }
        isAppNeeded.value = true
        delay(HoldMs)
        fade.animateTo(1f, tween(FadeDurationMs))
        currentOnFinished()
    }

    val currentIsAppReady by rememberUpdatedState(isAppReady)
    LaunchedEffect(Unit) {
        try {
            snapshotFlow { currentIsAppReady }.first { it }
            repeat(AppWarmUpFrames) { withFrameNanos { } }
            if (!isAppNeeded.value) {
                state.hidesApp = true
                snapshotFlow { isAppNeeded.value }.first { it }
            }
        } finally {
            state.hidesApp = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            // The app underneath is already live; keep stray taps from reaching it blind.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
            .graphicsLayer { alpha = 1f - fade.value },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val page = lerp(startBackground, look.base.pageColor, blend.value)
            val lit = lerp(startAccent, accent, blend.value)
            drawRect(page)
            val half = 80f * unit
            val start = Offset(center.x - half, center.y)
            val knob = Offset(start.x + 2 * half * line.value, center.y)
            drawLine(lerp(page, look.base.textColor, 0.2f), start, Offset(center.x + half, center.y), 6f * unit, StrokeCap.Round)
            drawLine(lit, start, knob, 6f * unit, StrokeCap.Round)
            drawCircle(lit, 10f * unit, knob)
        }
        Text(
            text = stringResource(R.string.app_name),
            color = look.base.textColor,
            fontFamily = PistaTitleFont,
            fontSize = 60.sp,
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                alpha = name.value
                translationY = (-64f + 24f * (1f - name.value)) * unit
            },
        )
    }
}

/**
 * The density the view on top of the first frame is drawn at. Since Android 12 the system makes
 * that view, at the density of the phone, which the application context has; the activity's own
 * also contains the interface size. On Android 11 the splash library makes it with the activity.
 */
@Composable
private fun systemSplashDensity(): Float =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LocalContext.current.applicationContext.resources.displayMetrics.density
    } else {
        LocalDensity.current.density
    }
