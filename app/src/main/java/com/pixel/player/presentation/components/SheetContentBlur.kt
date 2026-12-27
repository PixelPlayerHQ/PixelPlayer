package com.pixel.player.presentation.components

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlin.math.sqrt

/**
 * The blur that open sheets ask of the app's own content, on devices that cannot blur behind
 * windows. Every sheet has its own window, so it stays sharp itself.
 */
@Stable
internal class SheetContentBlur {
    private val radii = mutableStateMapOf<Any, Int>()

    /** Strongest radius of all open sheets, in pixels. Read it only while drawing. */
    val radiusPx: State<Float> = derivedStateOf { (radii.values.maxOrNull() ?: 0).toFloat() }

    /** For one sheet: sets its radius, and forgets the sheet at 0. */
    fun newSheet(): (Int) -> Unit {
        val key = Any()
        return { radius ->
            if (radius > 0) {
                radii[key] = radius
            } else {
                radii.remove(key)
            }
        }
    }
}

internal val LocalSheetContentBlur = staticCompositionLocalOf { SheetContentBlur() }

/**
 * Fills the window with [content] and blurs it behind open sheets if [isEnabled] and the system
 * cannot do it. The blur layers exist only while a sheet needs them.
 */
@Composable
internal fun BottomSheetBlurHost(isEnabled: Boolean, content: @Composable () -> Unit) {
    val contentBlur = remember { SheetContentBlur() }
    CompositionLocalProvider(
        LocalBottomSheetBlur provides isEnabled,
        LocalSheetContentBlur provides contentBlur
    ) {
        // Changes only when the first sheet starts to open and the last one has closed.
        val isBlurred by remember(contentBlur) { derivedStateOf { contentBlur.radiusPx.value > 0f } }
        val blurModifier = if (isBlurred && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            remember(contentBlur) { Modifier.halfResolutionBlur(contentBlur.radiusPx) }
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier),
            propagateMinConstraints = true
        ) {
            content()
        }
    }
}

/**
 * Radius left for something that has a blur of [radiusPx] of its own and is blurred again by
 * [outerRadiusPx] with everything around it. Together they look like the stronger of the two.
 */
internal fun blurRadiusInside(outerRadiusPx: Float, radiusPx: Float): Float = when {
    outerRadiusPx <= 0f -> radiusPx
    radiusPx <= outerRadiusPx -> 0f
    else -> sqrt(radiusPx * radiusPx - outerRadiusPx * outerRadiusPx)
}
