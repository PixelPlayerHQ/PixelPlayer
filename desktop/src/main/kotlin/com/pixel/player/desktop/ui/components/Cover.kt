package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.library.rememberCover
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Shader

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
    val brushes = remember { CoverBrush() }
    Spacer(
        modifier.drawWithCache {
            val brush = brushes.of(cover, CoverPlace(Rect(Offset.Zero, size), 0f, crop))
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

/** Where in its element a cover is drawn, in pixels, and which part of it. */
@Immutable
data class CoverPlace(
    val bounds: Rect,
    val radius: Float,
    val crop: BiasAlignment = CenterCrop,
    /** How far the picture is moved to the right within its bounds. */
    val shift: Float = 0f,
)

/** On the way between two places the picture keeps its proportions, and only its crop changes. */
fun lerp(from: CoverPlace, to: CoverPlace, fraction: Float) = CoverPlace(
    lerp(from.bounds, to.bounds, fraction),
    lerp(from.radius, to.radius, fraction),
    BiasAlignment(
        lerp(from.crop.horizontalBias, to.crop.horizontalBias, fraction),
        lerp(from.crop.verticalBias, to.crop.verticalBias, fraction),
    ),
)

/** Like [Cover] for large pictures of the playing song: a new one fades in over the one before. */
@Composable
fun FadingCover(
    trackId: Long?,
    side: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    crop: BiasAlignment = CenterCrop,
    direction: Int = 0,
) = FadingCover(trackId, side, modifier, direction) { size -> CoverPlace(Rect(Offset.Zero, size), radius.toPx(), crop) }

/**
 * A [FadingCover] that [place] puts somewhere in the element. Read when it draws. The next picture
 * comes from the end of a line with a [direction] of 1 and from its start with -1.
 */
@Composable
fun FadingCover(trackId: Long?, side: Dp, modifier: Modifier = Modifier, direction: Int = 0, place: Density.(size: Size) -> CoverPlace) {
    val covers = LocalCovers.current
    val palette = LocalPalette.current
    val sizePx = with(LocalDensity.current) { side.toPx().roundToInt() }
    val fade = remember(covers) { CoverFade(covers, trackId, trackId?.let { covers.cached(it, sizePx) }) }
    LaunchedEffect(fade, trackId, sizePx) {
        fade.show(trackId, trackId?.let { covers.cached(it, sizePx) ?: covers.load(it, sizePx) }, direction)
    }
    val before = remember { CoverBrush() }
    val now = remember { CoverBrush() }
    Spacer(
        modifier.drawBehind {
            val to = place(size)
            val area = to.bounds
            val corner = CornerRadius(to.radius.coerceAtMost(area.minDimension / 2))
            val fraction = fade.light.value
            val travel = fade.direction * layoutDirection.forward * (if (side <= COMPACT) 5.dp else 12.dp).toPx()
            if (fraction < 1f) {
                val brush = before.of(fade.before, to.copy(shift = -travel * fade.way.value))
                if (brush != null) {
                    drawRoundRect(brush, area.topLeft, area.size, corner)
                } else {
                    drawMissing(palette, corner, isEmpty = true, area = area)
                }
            }
            val brush = now.of(fade.now, if (fade.way.value < 1f) to.copy(shift = travel * (1f - fade.way.value)) else to)
            if (brush != null) {
                drawRoundRect(brush, area.topLeft, area.size, corner, alpha = fraction)
            } else {
                drawMissing(palette, corner, isEmpty = fade.isSettled, alpha = fraction, area = area)
            }
        },
    )
}

/**
 * A cover at its [place], which is read when it draws and may be outside of the element. Until the
 * picture for [side] is loaded, the one for [smallSide] stands in, if there is one. [light] is its opacity.
 */
@Composable
fun PlacedCover(
    trackId: Long?,
    side: Dp,
    smallSide: Dp,
    modifier: Modifier = Modifier,
    light: () -> Float = { 1f },
    place: Density.(size: Size) -> CoverPlace,
) {
    val covers = LocalCovers.current
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val large = trackId?.let { rememberCover(covers, it, with(density) { side.toPx().roundToInt() }) }
    val small = if (trackId == null || large != null) {
        null
    } else {
        val held = remember(covers, trackId) { covers.cached(trackId, with(density) { smallSide.toPx().roundToInt() }) }
        DisposableEffect(held) { onDispose { held?.let(covers::release) } }
        held
    }
    val brush = remember { CoverBrush() }
    Spacer(
        modifier.drawBehind {
            val to = place(size)
            val corner = CornerRadius(to.radius.coerceAtMost(to.bounds.minDimension / 2))
            val picture = brush.of(large ?: small, to)
            if (picture != null) {
                drawRoundRect(picture, to.bounds.topLeft, to.bounds.size, corner, light())
            } else {
                drawMissing(palette, corner, isEmpty = trackId == null, light(), to.bounds)
            }
        },
    )
}

/**
 * The last brush that was made, as most frames need the same again. To be remembered: a brush holds
 * the pixels of its cover, a megabyte of an album, until it is closed or the garbage collector
 * gets to it. What has been drawn with it stays.
 */
internal class CoverBrush : RememberObserver {
    private var bitmap: ImageBitmap? = null
    private var place: CoverPlace? = null
    private var shader: Shader? = null
    private var brush: ShaderBrush? = null

    fun of(bitmap: ImageBitmap?, place: CoverPlace): ShaderBrush? {
        if (bitmap !== this.bitmap || place.bounds != this.place?.bounds || place.crop != this.place?.crop || place.shift != this.place?.shift) {
            this.bitmap = bitmap
            this.place = place
            shader?.close()
            shader = bitmap?.toShader(place.bounds.size, place.crop, place.bounds.topLeft + Offset(place.shift, 0f))
            brush = shader?.let { ShaderBrush(it.asComposeShader()) }
        }
        return brush
    }

    /** For one that isn't remembered by itself. */
    fun close() {
        shader?.close()
        shader = null
        brush = null
        bitmap = null
    }

    override fun onRemembered() = Unit
    override fun onAbandoned() = close()
    override fun onForgotten() = close()
}

private class CoverFade(private val covers: Covers, private var trackId: Long?, initial: ImageBitmap?) : RememberObserver {
    var before: ImageBitmap? by mutableStateOf(null)
        private set
    var now: ImageBitmap? by mutableStateOf(initial)
        private set

    /** The next picture over the one before, and how far both have moved. */
    val light = AnimatedFloat(1f)
    val way = AnimatedFloat(1f)
    var direction = 0
        private set

    /** False until the first picture was looked for, so that the glyph doesn't flash up. */
    var isSettled by mutableStateOf(initial != null || trackId == null)
        private set

    suspend fun show(next: Long?, bitmap: ImageBitmap?, direction: Int) {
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
            light.snapTo(1f)
            way.snapTo(1f)
            isSettled = true
            return
        }
        before?.let(covers::release)
        before = now
        this.direction = direction
        light.snapTo(0f)
        way.snapTo(0f)
        now = bitmap
        isSettled = true
        coroutineScope {
            launch { way.animateTo(1f, Motion.move(185)) }
            light.animateTo(1f, Motion.fade(165))
        }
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

/** A picture to fill shapes with: rounded corners without a clip and without a layer. */
private fun ImageBitmap.toShader(size: Size, crop: BiasAlignment, corner: Offset): Shader {
    val scale = max(size.width / width, size.height / height)
    val x = corner.x + (size.width - width * scale) * (crop.horizontalBias + 1) / 2
    val y = corner.y + (size.height - height * scale) * (crop.verticalBias + 1) / 2
    return asSkiaBitmap().makeShader(
        FilterTileMode.CLAMP,
        FilterTileMode.CLAMP,
        // Small covers come in the size they are drawn in. Large ones are scaled down, like FilterQuality.Medium.
        // Above this scale the nearest of the smaller copies is the picture itself, and they take a third more memory.
        FilterMipmap(FilterMode.LINEAR, if (scale < HALFWAY) MipmapMode.NEAREST else MipmapMode.NONE),
        Matrix33(scale, 0f, x, 0f, scale, y, 0f, 0f, 1f),
    )
}

internal fun DrawScope.drawMissing(
    palette: Palette,
    corner: CornerRadius,
    isEmpty: Boolean,
    alpha: Float = 1f,
    area: Rect = Rect(Offset.Zero, size),
) {
    drawRoundRect(palette[ColorRole.Raised], area.topLeft, area.size, corner, alpha = alpha)
    if (!isEmpty) return
    val side = area.minDimension * if (area.minDimension > LARGE_MISSING.toPx()) 0.36f else 0.53f
    with(Glyph.Albums) {
        draw(
            palette[ColorRole.Muted].let { it.copy(alpha = it.alpha * alpha) },
            side,
            Offset(area.center.x - side / 2, area.center.y - side / 2),
        )
    }
}

/** Small pictures don't move as far. */
private val COMPACT = 70.dp

/** From here on the disc of a missing cover takes up less of it. */
private val LARGE_MISSING = 90.dp

val CenterCrop = BiasAlignment(0f, 0f)
