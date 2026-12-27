package com.pixel.player.presentation.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

private val BackdropBlurRadius = 24.dp

/** Enough of the theme's color for icons and labels to stay readable over any page. */
internal const val NavBarBackdropTintAlpha = 0.7f

/** The page as it was last drawn, and the blurred strip of it that the bar shows. */
@Stable
internal class NavBarBackdrop(val page: GraphicsLayer, val strip: GraphicsLayer) {
    /** For the page: draws it through [page]. */
    val source: Modifier = Modifier.drawWithContent {
        page.record { this@drawWithContent.drawContent() }
        drawLayer(page)
    }
}

/** Null, without any layer, unless [isActive] and the system can blur layers. */
@Composable
internal fun rememberNavBarBackdrop(isActive: Boolean): NavBarBackdrop? {
    if (!isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    val strip = rememberGraphicsLayer()
    return remember(page, strip) { NavBarBackdrop(page, strip) }
}

/**
 * Draws the part of the page behind the bar, blurred and tinted. The strip has half the bar's width
 * and height, so its buffer stays small. It refers to the page's layer instead of copying it: what
 * moves on the page moves here too without recording either of them again.
 *
 * @param outerBlurRadiusPx the blur of the whole app behind an open sheet, which the strip gets too.
 * @param offsetInPage where the bar's top left corner lies on the page.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal fun Modifier.navBarBackdrop(
    backdrop: NavBarBackdrop,
    tint: Color,
    outerBlurRadiusPx: State<Float>,
    offsetInPage: DrawScope.() -> Offset
): Modifier {
    val effectCache = BlurEffectCache()
    return drawBehind {
        val offset = offsetInPage()
        val strip = backdrop.strip
        strip.renderEffect = effectCache.get(
            blurRadiusInside(outerBlurRadiusPx.value, BackdropBlurRadius.toPx()) / 2f
        )
        strip.record(size = IntSize(ceil(size.width / 2f).toInt(), ceil(size.height / 2f).toInt())) {
            scale(scale = 0.5f, pivot = Offset.Zero) {
                translate(left = -offset.x, top = -offset.y) { drawLayer(backdrop.page) }
            }
        }
        scale(scale = 2f, pivot = Offset.Zero) { drawLayer(strip) }
        drawRect(tint)
    }
}
