package com.pixel.player.presentation.components.player

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.pixel.player.presentation.components.rememberArtworkModelWithCacheVersion
import com.pixel.player.utils.LocalArtworkUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt

private const val BACKDROP_SIZE_PX = 96
private const val BLUR_RADIUS_PX = 9
private const val BLUR_PASSES = 3
private const val CROSSFADE_MS = 600

/**
 * How far, in CIE L*, the backdrop may leave the player's background tone. The text is on one side
 * of that tone and the toolbar, only ten away, on the other, so it has less room there.
 */
private const val MAX_SHIFT_TO_TEXT = 10.0
private const val MAX_SHIFT_TO_TOOLBAR = 3.0
private const val AVERAGE_SHIFT = (MAX_SHIFT_TO_TEXT - MAX_SHIFT_TO_TOOLBAR) / 2
private const val TONE_CONTRAST = 0.6

/** Blurring averages a cover's colors toward gray; this brings some of the color back. */
private const val COLOR_BOOST = 1.5

/** Below this luminance a cover's hue is mostly noise, so the player's own color takes over. */
private const val HUE_RELIABLE_LUMINANCE = 0.03

/**
 * The cover at [artworkUri] as a blurred backdrop for a player whose text is made for
 * [containerColor], or null without a cover. It is blurred once, small and off the main thread,
 * and then only stretched, so showing it costs no blur pass per frame. A new color, which often
 * comes a moment after the cover it was taken from, only moves its tones again.
 */
@Composable
internal fun rememberPlayerCoverBackdrop(artworkUri: String?, containerColor: Color): ImageBitmap? {
    val context = LocalContext.current
    val containerArgb = containerColor.toArgb()
    val coverModel = rememberArtworkModelWithCacheVersion(artworkUri?.takeIf { it.isNotBlank() }) as String?
    var backdrop by remember { mutableStateOf<ImageBitmap?>(null) }
    var cover by remember { mutableStateOf<BlurredCover?>(null) }
    LaunchedEffect(context, coverModel) {
        cover = coverModel?.let { BlurredCover(it, loadBlurredCover(context, it)) }
    }
    LaunchedEffect(cover, coverModel, containerArgb) {
        // The previous backdrop stays, in its own color, until the next cover is ready.
        if (cover?.model != coverModel) return@LaunchedEffect
        backdrop = cover?.pixels?.let { pixels ->
            withContext(Dispatchers.Default) {
                createBitmap(BACKDROP_SIZE_PX, BACKDROP_SIZE_PX).apply {
                    setPixels(toned(pixels, containerArgb), 0, BACKDROP_SIZE_PX, 0, 0, BACKDROP_SIZE_PX, BACKDROP_SIZE_PX)
                }.asImageBitmap()
            }
        }
    }
    return backdrop
}

/** The blurred pixels of the cover [model]; null when it could not be loaded. */
private class BlurredCover(val model: String, val pixels: IntArray?)

/** The luminance of the darkest and the lightest place a backdrop for [containerColor] can have. */
internal fun backdropLuminanceRange(containerColor: Color): ClosedFloatingPointRange<Float> {
    val tone = toneOf(containerColor.luminance().toDouble())
    val towardText = towardText(tone)
    val ends = listOf(tone + MAX_SHIFT_TO_TEXT * towardText, tone - MAX_SHIFT_TO_TOOLBAR * towardText)
        .map { luminanceOf(it.coerceIn(0.0, 100.0)).toFloat() }
    return ends.min()..ends.max()
}

@Composable
internal fun PlayerCoverBackdrop(backdrop: ImageBitmap?, modifier: Modifier = Modifier) {
    Crossfade(
        targetState = backdrop,
        modifier = modifier,
        animationSpec = tween(CROSSFADE_MS),
        label = "playerCoverBackdrop"
    ) { image ->
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private suspend fun loadBlurredCover(context: Context, uri: String): IntArray? {
    val request = ImageRequest.Builder(context)
        .data(uri)
        .size(BACKDROP_SIZE_PX)
        .allowHardware(false)
        .diskCachePolicy(if (LocalArtworkUri.isLocalArtworkUri(uri)) CachePolicy.DISABLED else CachePolicy.ENABLED)
        .build()
    val drawable = context.imageLoader.execute(request).drawable ?: return null
    return withContext(Dispatchers.Default) {
        val size = BACKDROP_SIZE_PX
        val cover = drawable.toBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        cover.getPixels(pixels, 0, size, 0, 0, size, size)
        blur(pixels, size)
        pixels
    }
}

/** Blurs the square image in [pixels] in place. */
internal fun blur(pixels: IntArray, size: Int) {
    val scratch = IntArray(pixels.size)
    repeat(BLUR_PASSES) {
        boxBlurTransposed(pixels, scratch, size)
        boxBlurTransposed(scratch, pixels, size)
    }
}

/**
 * The image in [pixels] with its tones moved next to [containerArgb]'s. Text made for the
 * container stays readable on it, whatever the cover looks like.
 */
internal fun toned(pixels: IntArray, containerArgb: Int): IntArray {
    val containerR = LINEAR[containerArgb shr 16 and 0xFF]
    val containerG = LINEAR[containerArgb shr 8 and 0xFF]
    val containerB = LINEAR[containerArgb and 0xFF]
    val containerLuminance = luminance(containerR, containerG, containerB)
    val containerTone = toneOf(containerLuminance)
    val towardText = towardText(containerTone)
    val averageTone = pixels.sumOf { toneOf(luminance(it)) } / pixels.size

    return IntArray(pixels.size) { i ->
        val argb = pixels[i]
        val r = LINEAR[argb shr 16 and 0xFF]
        val g = LINEAR[argb shr 8 and 0xFF]
        val b = LINEAR[argb and 0xFF]
        val y = luminance(r, g, b)
        val shift = ((toneOf(y) - averageTone) * TONE_CONTRAST * towardText + AVERAGE_SHIFT)
            .coerceIn(-MAX_SHIFT_TO_TOOLBAR, MAX_SHIFT_TO_TEXT)
        val target = luminanceOf((containerTone + shift * towardText).coerceIn(0.0, 100.0))

        // Scaling linear light keeps the hue; the two colors are mixed at the same luminance.
        val trust = (y / HUE_RELIABLE_LUMINANCE).coerceAtMost(1.0)
        val coverScale = if (y > 0.0) trust * target / y else 0.0
        val containerScale = if (containerLuminance > 0.0) (1 - trust) * target / containerLuminance else 0.0
        val gray = if (containerLuminance > 0.0) 0.0 else (1 - trust) * target
        val outR = r * coverScale + containerR * containerScale + gray
        val outG = g * coverScale + containerG * containerScale + gray
        val outB = b * coverScale + containerB * containerScale + gray

        // Moving every channel away from gray by the same factor leaves the luminance alone.
        // Stop where a channel would clip.
        val peak = maxOf(outR, outG, outB) - target
        val low = target - minOf(outR, outG, outB)
        var boost = 1 + (COLOR_BOOST - 1) * trust
        if (peak * boost > 1 - target) boost = (1 - target) / peak
        if (low * boost > target) boost = target / low
        (0xFF shl 24) or
            (encode(target + (outR - target) * boost) shl 16) or
            (encode(target + (outG - target) * boost) shl 8) or
            encode(target + (outB - target) * boost)
    }
}

/** Both themes put the text on the far side of the middle tone: light on dark, dark on light. */
private fun towardText(containerTone: Double): Double = if (containerTone < 50) 1.0 else -1.0

/** One horizontal box blur of [source] with clamped edges, written to [target] transposed. */
private fun boxBlurTransposed(source: IntArray, target: IntArray, size: Int) {
    val window = BLUR_RADIUS_PX * 2 + 1
    for (row in 0 until size) {
        val start = row * size
        var r = 0
        var g = 0
        var b = 0
        for (offset in -BLUR_RADIUS_PX..BLUR_RADIUS_PX) {
            val argb = source[start + offset.coerceIn(0, size - 1)]
            r += argb shr 16 and 0xFF
            g += argb shr 8 and 0xFF
            b += argb and 0xFF
        }
        for (column in 0 until size) {
            target[column * size + row] = (0xFF shl 24) or
                ((r + window / 2) / window shl 16) or
                ((g + window / 2) / window shl 8) or
                ((b + window / 2) / window)
            val leaving = source[start + (column - BLUR_RADIUS_PX).coerceAtLeast(0)]
            val entering = source[start + (column + BLUR_RADIUS_PX + 1).coerceAtMost(size - 1)]
            r += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
            g += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
            b += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}

private val LINEAR = DoubleArray(256) {
    val value = it / 255.0
    if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
}

private fun encode(linear: Double): Int {
    val value = if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055
    return (value * 255).roundToInt().coerceIn(0, 255)
}

private fun luminance(r: Double, g: Double, b: Double): Double = 0.2126 * r + 0.7152 * g + 0.0722 * b

private fun luminance(argb: Int): Double =
    luminance(LINEAR[argb shr 16 and 0xFF], LINEAR[argb shr 8 and 0xFF], LINEAR[argb and 0xFF])

/** CIE L* of a relative luminance, and back. */
private fun toneOf(luminance: Double): Double =
    if (luminance > 216.0 / 24389) 116 * cbrt(luminance) - 16 else luminance * 24389 / 27

private fun luminanceOf(tone: Double): Double =
    if (tone > 8) ((tone + 16) / 116).pow(3) else tone * 27 / 24389
