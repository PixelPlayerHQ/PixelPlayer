package com.pixel.player.presentation.components.scoped

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

private const val CLOSE_DURATION_MS = 175
private const val RETURN_DURATION_MS = 350

/**
 * Moves [progress] from where it is towards 1 with the back gesture. [onBack] runs as soon as the
 * gesture is completed, and the caller turns [enabled] off with it: the next back then goes to what
 * is behind, instead of ending up in a sheet that is already closing.
 */
@Composable
fun LyricsPredictiveBackHandler(
    enabled: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        PredictiveBackHandler(enabled = enabled) { backEvents ->
            // Not 0 when the gesture begins while the sheet is still opening.
            val start = progress.value.coerceIn(0f, 1f)
            try {
                backEvents.collect { progress.snapTo(lerp(start, 1f, it.progress)) }
            } catch (e: CancellationException) {
                scope.launch { progress.animateTo(0f, tween(RETURN_DURATION_MS)) }
                throw e
            }
            onBack()
            scope.launch { progress.animateTo(1f, tween(CLOSE_DURATION_MS)) }
        }
    } else {
        BackHandler(enabled = enabled, onBack = onBack)
    }
}
