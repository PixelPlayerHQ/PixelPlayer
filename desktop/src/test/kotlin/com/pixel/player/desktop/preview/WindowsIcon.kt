package com.pixel.player.desktop.preview

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.path.Path
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM

/** The sizes that Windows asks for, from 100 to 400 percent. Each is drawn for itself. */
private val Sizes = listOf(16, 20, 24, 30, 32, 36, 40, 48, 64, 96, 128, 256)

/** Makes the .ico of the app out of its SVG: ./gradlew windowsIcon */
fun main(args: Array<String>) {
    val (source, target) = args
    val svg = SVGDOM(Data.makeFromBytes(Path(source).readBytes()))
    val pictures = Sizes.map { side -> side to if (side < 256) bitmap(svg, side) else png(svg, side) }
    val head = 6 + 16 * pictures.size
    val file = ByteBuffer.allocate(head + pictures.sumOf { it.second.size }).order(ByteOrder.LITTLE_ENDIAN)
    file.putShort(0).putShort(1).putShort(pictures.size.toShort())
    var offset = head
    for ((side, bytes) in pictures) {
        // 256 is written as 0.
        file.put(side.toByte()).put(side.toByte()).putShort(0).putShort(1).putShort(32).putInt(bytes.size).putInt(offset)
        offset += bytes.size
    }
    pictures.forEach { file.put(it.second) }
    Path(target).writeBytes(file.array())
}

private fun draw(svg: SVGDOM, side: Int): Surface = Surface.makeRasterN32Premul(side, side).apply {
    canvas.scale(side / 1024f, side / 1024f)
    svg.setContainerSize(1024f, 1024f)
    svg.render(canvas)
}

private fun png(svg: SVGDOM, side: Int): ByteArray =
    checkNotNull(draw(svg, side).makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)).bytes

/** A bitmap without its file header, from the bottom up, and then the mask of the times before alpha. */
private fun bitmap(svg: SVGDOM, side: Int): ByteArray {
    val info = ImageInfo(side, side, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
    val pixels = org.jetbrains.skia.Bitmap().apply {
        allocPixels(info)
        draw(svg, side).readPixels(this, 0, 0)
    }.readPixels()!!
    val maskRow = (side + 31) / 32 * 4
    val out = ByteBuffer.allocate(40 + pixels.size + maskRow * side).order(ByteOrder.LITTLE_ENDIAN)
    out.putInt(40).putInt(side).putInt(side * 2).putShort(1).putShort(32).putInt(0).putInt(pixels.size + maskRow * side)
    out.putInt(0).putInt(0).putInt(0).putInt(0)
    for (y in side - 1 downTo 0) out.put(pixels, y * side * 4, side * 4)
    return out.array()
}
