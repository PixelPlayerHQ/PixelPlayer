package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.library.rememberCover
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import kotlin.math.max
import kotlin.math.roundToInt

val LocalCovers = staticCompositionLocalOf<Covers> { error("No covers") }

/**
 * The cover of [trackId], cropped to the bounds that [modifier] gives. [side] is the longer side
 * of those bounds and decides the size that is decoded.
 *
 * What is in memory is there in the first frame. Null draws the album glyph. For a song, take the
 * id from `AppState.coverOf`: a file without a picture shows the one of its album.
 */
@Composable
fun Cover(
    trackId: Long?,
    side: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    crop: BiasAlignment = CenterCrop,
) = Cover(trackId, side, { radius }, NoHover, modifier, crop)

/**
 * A [Cover] that changes under the pointer. [radius] and [hover], 0..1, are read when it draws.
 * Rounded covers have a line inside their edge in the light theme, where a white one has no end.
 */
@Composable
fun Cover(
    trackId: Long?,
    side: Dp,
    radius: () -> Dp,
    hover: () -> Float,
    modifier: Modifier = Modifier,
    crop: BiasAlignment = CenterCrop,
) {
    val sizePx = with(LocalDensity.current) { side.toPx().roundToInt() }
    val cover = if (trackId == null) null else rememberCover(LocalCovers.current, trackId, sizePx)
    val palette = LocalPalette.current
    Spacer(
        modifier.drawWithCache {
            val brush = cover?.toBrush(size, crop)
            val line = 1.dp.toPx()
            val lineSize = Size(size.width - line, size.height - line)
            val stroke = Stroke(line)
            onDrawBehind {
                val corner = CornerRadius(radius().toPx().coerceAtMost(size.minDimension / 2))
                if (brush != null) drawRoundRect(brush, cornerRadius = corner) else drawMissing(palette, corner, trackId == null)
                val hovered = hover()
                if (hovered > 0f) drawRoundRect(Color.Black, cornerRadius = corner, alpha = HOVER_SHADE * hovered)
                val isLight = !palette.colors.isDark
                if (corner.x > 0f && (hovered > 0f || isLight && brush != null)) {
                    val rest = palette[ColorRole.Ink].copy(alpha = if (isLight) LINE_ALPHA else 0f)
                    drawRoundRect(
                        lerp(rest, palette[ColorRole.Primary].copy(alpha = HOVER_LINE_ALPHA), hovered),
                        Offset(line / 2, line / 2),
                        lineSize,
                        CornerRadius(corner.x - line / 2),
                        stroke,
                    )
                }
            }
        },
    )
}

private const val HALFWAY = 0.707f
private val NoHover = { 0f }
private const val HOVER_SHADE = 0.12f
private const val LINE_ALPHA = 0.12f
private const val HOVER_LINE_ALPHA = 0.4f

/** Like [Cover] for large pictures of the playing song: a new one fades in over the one before. */
@Composable
fun FadingCover(
    trackId: Long?,
    side: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    crop: BiasAlignment = CenterCrop,
) {
    val covers = LocalCovers.current
    val palette = LocalPalette.current
    val sizePx = with(LocalDensity.current) { side.toPx().roundToInt() }
    val fade = remember(covers) { CoverFade(covers, trackId, trackId?.let { covers.cached(it, sizePx) }) }
    LaunchedEffect(fade, trackId, sizePx) {
        fade.show(trackId, trackId?.let { covers.cached(it, sizePx) ?: covers.load(it, sizePx) })
    }
    Spacer(
        modifier.drawWithCache {
            val before = fade.before?.toBrush(size, crop)
            val now = fade.now?.toBrush(size, crop)
            val corner = CornerRadius(radius.toPx().coerceAtMost(size.minDimension / 2))
            onDrawBehind {
                val fraction = fade.fraction
                if (fraction < 1f) {
                    if (before != null) drawRoundRect(before, cornerRadius = corner) else drawMissing(palette, corner, isEmpty = true)
                }
                if (now != null) {
                    drawRoundRect(now, cornerRadius = corner, alpha = fraction)
                } else {
                    drawMissing(palette, corner, isEmpty = fade.isSettled, alpha = fraction)
                }
            }
        },
    )
}

private class CoverFade(private val covers: Covers, private var trackId: Long?, initial: ImageBitmap?) : RememberObserver {
    var before: ImageBitmap? by mutableStateOf(null)
        private set
    var now: ImageBitmap? by mutableStateOf(initial)
        private set
    var fraction by mutableFloatStateOf(1f)
        private set

    /** False until the first picture was looked for, so that the glyph doesn't flash up. */
    var isSettled by mutableStateOf(initial != null || trackId == null)
        private set

    suspend fun show(next: Long?, bitmap: ImageBitmap?) {
        val isSameSong = next == trackId
        trackId = next
        if (bitmap === now) {
            bitmap?.let(covers::release)
            isSettled = true
            return
        }
        if (isSameSong) {
            now?.let(covers::release)
            now = bitmap
            fraction = 1f
            isSettled = true
            return
        }
        before?.let(covers::release)
        before = now
        fraction = 0f
        now = bitmap
        isSettled = true
        animate(0f, 1f, animationSpec = Motion.tween(Motion.TRACK)) { value, _ -> fraction = value }
        before?.let(covers::release)
        before = null
    }

    override fun onRemembered() = Unit
    override fun onAbandoned() = onForgotten()
    override fun onForgotten() {
        before?.let(covers::release)
        now?.let(covers::release)
    }
}

/** A picture as a brush: rounded corners without a clip and without a layer. */
private fun ImageBitmap.toBrush(size: Size, crop: BiasAlignment): ShaderBrush {
    val scale = max(size.width / width, size.height / height)
    val x = (size.width - width * scale) * (crop.horizontalBias + 1) / 2
    val y = (size.height - height * scale) * (crop.verticalBias + 1) / 2
    val shader = asSkiaBitmap().makeShader(
        FilterTileMode.CLAMP,
        FilterTileMode.CLAMP,
        // Small covers come in the size they are drawn in. Large ones are scaled down, like FilterQuality.Medium.
        // Above this scale the nearest of the smaller copies is the picture itself, and they take a third more memory.
        FilterMipmap(FilterMode.LINEAR, if (scale < HALFWAY) MipmapMode.NEAREST else MipmapMode.NONE),
        Matrix33(scale, 0f, x, 0f, scale, y, 0f, 0f, 1f),
    )
    return ShaderBrush(shader.asComposeShader())
}

private fun DrawScope.drawMissing(palette: Palette, corner: CornerRadius, isEmpty: Boolean, alpha: Float = 1f) {
    drawRoundRect(palette[ColorRole.Raised], cornerRadius = corner, alpha = alpha)
    if (!isEmpty) return
    val side = size.minDimension * if (size.minDimension > LARGE_MISSING.toPx()) 0.36f else 0.53f
    with(Glyph.Albums) {
        draw(
            palette[ColorRole.Muted].let { it.copy(alpha = it.alpha * alpha) },
            side,
            Offset((size.width - side) / 2, (size.height - side) / 2),
        )
    }
}

/** From here on the disc of a missing cover takes up less of it. */
private val LARGE_MISSING = 90.dp

val CenterCrop = BiasAlignment(0f, 0f)
