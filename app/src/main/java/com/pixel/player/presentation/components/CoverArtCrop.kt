package com.pixel.player.presentation.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

/** Largest side of a cover written to a song: sharp on tablets, and a small part of the file. */
internal const val MAX_COVER_SIDE_PX = 1_400

/**
 * The part of a [width] x [height] image that a square frame with sides of [frameSize] shows. At a
 * [scale] of 1 the image just fills the frame; it is scaled around its center and then moved by
 * [offset]. All in pixels.
 */
internal fun visibleSquare(width: Int, height: Int, frameSize: Float, scale: Float, offset: Offset): IntRect {
    val shorterSide = minOf(width, height)
    val pixelsPerImagePixel = frameSize / shorterSide * scale
    val side = (shorterSide / scale).roundToInt().coerceIn(1, shorterSide)
    fun start(imageSide: Int, offset: Float): Int =
        ((imageSide - side) / 2f - offset / pixelsPerImagePixel).roundToInt().coerceIn(0, imageSide - side)
    return IntRect(IntOffset(start(width, offset.x), start(height, offset.y)), IntSize(side, side))
}

/**
 * The [square] of [source] as a new image of its own resolution, made smaller when it exceeds
 * [MAX_COVER_SIDE_PX]. [background] shows through transparent parts, which a JPEG cannot have.
 */
internal fun cropToSquare(source: Bitmap, square: IntRect, background: Int): Bitmap {
    val side = minOf(square.width, MAX_COVER_SIDE_PX)
    val cropped = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    Canvas(cropped).run {
        drawColor(background)
        drawBitmap(
            source,
            android.graphics.Rect(square.left, square.top, square.right, square.bottom),
            android.graphics.Rect(0, 0, side, side),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
    }
    return cropped
}

@Throws(IOException::class)
internal fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().use { output ->
    if (!compress(Bitmap.CompressFormat.JPEG, 95, output)) throw IOException("Could not encode the cover")
    output.toByteArray()
}
