package com.pixel.player.desktop.library

import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.CubicResampler
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

/** What the colors and shapes of the app take from a cover. [seedColor] is null for a grey one. */
internal class CoverLook(val seedColor: Int?, val isRound: Boolean)

/**
 * The pixel work on covers. Every bitmap that comes back belongs to the caller and can't be changed
 * any more: Compose makes an image of it for each draw, which copies the pixels of any other bitmap.
 */
internal object CoverImages {
    private const val BYTES_PER_PIXEL = 4
    private const val LARGE_DECODE_BYTES = 16 shl 20

    /** The pixels of a CD cover that was scanned with 1200 dpi. */
    private const val MAX_DECODE_BYTES = 128 shl 20

    /** A progressive JPEG needs up to six bytes for each pixel, whatever size it is decoded to. */
    private const val MAX_JPEG_PIXELS = 64 shl 20
    private const val WEBP_QUALITY = 90

    private const val BACKDROP_SIZE = 64
    private const val BACKDROP_BLUR = 9f

    private val oneLargeDecode = Any()
    private val boxFilter = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
    private val catmullRom = CubicResampler(0f, 0.5f)

    /** The middle square of an encoded cover at [size], or at its own size when that is smaller. Null if it is broken. */
    fun scaled(encoded: ByteArray, size: Int): Bitmap? = decode(encoded, minSide = size * 2)?.use { scaled(it, size) }

    fun scaled(source: Bitmap, size: Int): Bitmap {
        var side = min(source.width, source.height)
        var square = Rect.makeXYWH((source.width - side) / 2f, (source.height - side) / 2f, side.toFloat(), side.toFloat())
        var current = source
        // Halving averages every pixel. One step to the end would skip most of them, which shows as
        // jagged edges that shimmer while a list scrolls.
        while (side > size * 2) {
            val half = (side + 1) / 2
            val next = current.draw(square, half, boxFilter)
            if (current !== source) current.close()
            current = next
            side = half
            square = Rect.makeWH(side.toFloat(), side.toFloat())
        }
        val target = min(side, size)
        val result = current.draw(square, target, if (target < side) catmullRom else SamplingMode.DEFAULT)
        if (current !== source) current.close()
        return result
    }

    fun encodeWebp(bitmap: Bitmap): ByteArray? = Image.makeFromBitmap(bitmap).use { image ->
        image.encodeToData(EncodedImageFormat.WEBP, WEBP_QUALITY)?.use { it.bytes }
    }

    /** Null when [encoded] is not an image Skia can read to its end, and for one that would take too much memory. */
    fun decode(encoded: ByteArray, minSide: Int = Int.MAX_VALUE): Bitmap? = try {
        Data.makeFromBytes(encoded).use { data ->
            Codec.makeFromData(data).use { codec ->
                val isJpeg = codec.encodedImageFormat == EncodedImageFormat.JPEG
                val eighths = if (isJpeg) {
                    ceil(minSide * 8f / min(codec.width, codec.height)).toInt().coerceIn(1, 8)
                } else {
                    8
                }
                // A JPEG is decoded right to a fraction of its size, which takes far less memory and time.
                val info = infoFor((codec.width * eighths + 7) / 8, (codec.height * eighths + 7) / 8, codec.isOpaque)
                val origin = codec.encodedOrigin
                val bytes = info.width.toLong() * info.height * BYTES_PER_PIXEL * if (origin == EncodedOrigin.TOP_LEFT) 1 else 2
                if (bytes > MAX_DECODE_BYTES || isJpeg && codec.width.toLong() * codec.height > MAX_JPEG_PIXELS) {
                    logWarning("A cover of ${codec.width} x ${codec.height} pixels is too large")
                    return null
                }
                allowingOneLarge(bytes) {
                    val bitmap = newBitmap(info).also { codec.readPixels(it) }.setImmutable()
                    if (origin == EncodedOrigin.TOP_LEFT) bitmap else bitmap.use { upright(it, origin) }
                }
            }
        }
    } catch (e: IllegalArgumentException) {
        logWarning("Broken cover: ${e.message}")
        null
    }

    /** A photo says how the camera was held. */
    private fun upright(photo: Bitmap, origin: EncodedOrigin): Bitmap {
        val isTurned = origin.swapsWidthHeight()
        val width = if (isTurned) photo.height else photo.width
        val height = if (isTurned) photo.width else photo.height
        val result = newBitmap(infoFor(width, height, photo.isOpaque))
        Image.makeFromBitmap(photo).use { image ->
            Canvas(result).use { canvas ->
                canvas.concat(origin.toMatrix(width, height))
                canvas.drawImage(image, 0f, 0f)
            }
        }
        return result.setImmutable()
    }

    private inline fun allowingOneLarge(bytes: Long, decode: () -> Bitmap): Bitmap =
        if (bytes > LARGE_DECODE_BYTES) synchronized(oneLargeDecode, decode) else decode()

    fun blurred(source: Bitmap): Bitmap {
        val size = min(source.width, BACKDROP_SIZE)
        val bounds = IRect.makeWH(size, size)
        val blur = BACKDROP_BLUR * size / BACKDROP_SIZE
        return ImageFilter.makeBlur(blur, blur, FilterTileMode.CLAMP, null, bounds).use { filter ->
            Paint().use { paint ->
                paint.imageFilter = filter
                source.draw(Rect.makeWH(source.width.toFloat(), source.height.toFloat()), size, boxFilter, paint)
            }
        }
    }

    private fun Bitmap.draw(from: Rect, size: Int, sampling: SamplingMode, paint: Paint? = null): Bitmap {
        val result = newBitmap(infoFor(size, size, isOpaque))
        Image.makeFromBitmap(this).use { image ->
            Canvas(result).use { canvas ->
                canvas.drawImageRect(image, from, Rect.makeWH(size.toFloat(), size.toFloat()), sampling, paint, true)
            }
        }
        return result.setImmutable()
    }

    private fun newBitmap(info: ImageInfo): Bitmap = Bitmap().apply {
        check(allocPixels(info)) { "No memory for ${info.width} x ${info.height} pixels" }
        if (!info.isOpaque) erase(0)
    }

    private fun infoFor(width: Int, height: Int, isOpaque: Boolean) = ImageInfo(
        ColorInfo(ColorType.N32, if (isOpaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL, ColorSpace.sRGB),
        width,
        height,
    )

    // Color and shape

    private const val LOOK_SIZE = 64
    private const val MAX_COLORS = 64

    /** Below this share of colorful pixels a cover is grey, whatever color its specks have. */
    private const val MIN_COLORFUL_SHARE = 0.01
    private const val COLORFUL_CHROMA = 12.0

    fun lookOf(cover: Bitmap): CoverLook {
        val small = scaled(cover, LOOK_SIZE)
        val size = small.width
        val pixels = small.use(::argb)
        val radius = circleRadius(pixels, size)
        val visible = pixels.filterIndexed { index, color ->
            val isInside = radius == null || distanceToCenter(index % size, index / size, size) < radius
            isInside && color ushr 24 == 0xFF
        }
        return CoverLook(seedColor(visible.toIntArray()), isRound = radius != null)
    }

    private fun seedColor(pixels: IntArray): Int? {
        if (pixels.isEmpty()) return null
        val colors = QuantizerCelebi.quantize(pixels, MAX_COLORS)
        val colorful = colors.entries.sumOf { (color, count) -> if (Hct.fromInt(color).chroma >= COLORFUL_CHROMA) count else 0 }
        if (colorful < pixels.size * MIN_COLORFUL_SHARE) return null
        return Score.score(colors, 1, NO_COLOR).first().takeIf { it != NO_COLOR }
    }

    /**
     * The radius of a centered circle that is all there is on a background of one color, or null.
     * It looks inwards from the edge in every direction: in a circle the picture begins equally far
     * from the center everywhere.
     */
    private fun circleRadius(pixels: IntArray, size: Int): Double? {
        val corners = listOf(0, size - 1, size * (size - 1), size * size - 1).map { pixels[it] }
        val background = corners[0]
        if (corners.any { !isSimilar(it, background) }) return null

        val radii = DoubleArray(DIRECTIONS) { direction ->
            val angle = 2 * Math.PI * direction / DIRECTIONS
            var radius = size * 0.71
            while (radius > 0) {
                val x = (size / 2.0 + cos(angle) * radius - 0.5).roundToInt()
                val y = (size / 2.0 + sin(angle) * radius - 0.5).roundToInt()
                if (x in 0..<size && y in 0..<size && !isSimilar(pixels[y * size + x], background)) break
                radius -= 0.25
            }
            radius
        }
        val median = radii.sorted()[DIRECTIONS / 2]
        val onCircle = radii.count { abs(it - median) <= MAX_RADIUS_ERROR }
        return median.takeIf { it >= size * MIN_RADIUS && onCircle >= DIRECTIONS * MIN_ROUND_SHARE }
    }

    private fun distanceToCenter(x: Int, y: Int, size: Int): Double = hypot(x + 0.5 - size / 2.0, y + 0.5 - size / 2.0)

    private fun isSimilar(a: Int, b: Int): Boolean = (0..24 step 8).all { shift ->
        abs((a ushr shift and 0xFF) - (b ushr shift and 0xFF)) <= MAX_BACKGROUND_NOISE
    }

    /** Not premultiplied, except that nothing is left of the color of a clear pixel. */
    private fun argb(bitmap: Bitmap): IntArray {
        val info = ImageInfo(
            ColorInfo(ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB), bitmap.width, bitmap.height,
        )
        val bytes = checkNotNull(bitmap.readPixels(info, bitmap.width * BYTES_PER_PIXEL, 0, 0))
        return IntArray(bitmap.width * bitmap.height).also {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(it)
        }
    }

    private const val NO_COLOR = 0
    private const val DIRECTIONS = 128
    private const val MIN_RADIUS = 0.35
    private const val MAX_RADIUS_ERROR = 1.5
    private const val MIN_ROUND_SHARE = 0.9
    private const val MAX_BACKGROUND_NOISE = 14
}
