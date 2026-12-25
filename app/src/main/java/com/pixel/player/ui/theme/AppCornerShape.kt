package com.pixel.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** The "Use smooth corners" setting. */
val LocalUseSmoothCorners = compositionLocalOf { false }

private const val CornerSmoothness = 60

/**
 * The corners of cards, buttons, covers and other small surfaces: smooth if the user turned smooth
 * corners on, circular otherwise.
 *
 * Skia can't clip to smooth corners by itself. For everything drawn inside such a clip, a mask is
 * made on the CPU and uploaded in every frame. So a list, a grid or a surface the size of the screen
 * is always clipped to a plain [RoundedCornerShape], and with one radius: corners may be square, but
 * two different radii in one clip need the same masks.
 */
@Composable
fun appCornerShape(radius: Dp): Shape = appCornerShape(radius, radius, radius, radius)

/** [appCornerShape] with a radius for each corner. */
@Composable
fun appCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp
): Shape {
    val isSmooth = LocalUseSmoothCorners.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(isSmooth, isRtl, topStart, topEnd, bottomEnd, bottomStart) {
        appCornerShape(isSmooth, isRtl, topStart, topEnd, bottomEnd, bottomStart)
    }
}

/** [appCornerShape] outside of composition, for corners that are animated. */
internal fun appCornerShape(
    isSmooth: Boolean,
    isRtl: Boolean,
    topStart: Dp,
    topEnd: Dp,
    bottomEnd: Dp,
    bottomStart: Dp
): Shape = if (isSmooth) {
    AbsoluteSmoothCornerShape(
        cornerRadiusTL = if (isRtl) topEnd else topStart,
        smoothnessAsPercentTL = CornerSmoothness,
        cornerRadiusTR = if (isRtl) topStart else topEnd,
        smoothnessAsPercentTR = CornerSmoothness,
        cornerRadiusBR = if (isRtl) bottomStart else bottomEnd,
        smoothnessAsPercentBR = CornerSmoothness,
        cornerRadiusBL = if (isRtl) bottomEnd else bottomStart,
        smoothnessAsPercentBL = CornerSmoothness
    )
} else {
    RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)
}
