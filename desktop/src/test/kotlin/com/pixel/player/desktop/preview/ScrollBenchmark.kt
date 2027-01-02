package com.pixel.player.desktop.preview

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SkiaCanvasHolder
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

private const val WIDTH = 1280
private const val HEIGHT = 820
private const val FRAMES = 1200
private const val WARM_UP = 600

/**
 * A frame has two parts. The first is what the app does on the UI thread: compose, lay out and
 * record the drawing. The second turns the recording into pixels, which the graphics card does in a
 * window and the processor does here, so it is only a bound.
 */
@OptIn(InternalComposeUiApi::class)
fun main() {
    registerSkikoComposeImplementation()
    Stage(WIDTH, HEIGHT, isDark = true, copies = 56).use { stage ->
        println("${stage.library.all.size} songs, $WIDTH x $HEIGHT at ${Stage.SCALE}x, playing, queue open")
        for ((name, step) in listOf("slow, 12 dp a frame" to 12f, "fast, 120 dp a frame" to 120f, "fling, 600 dp a frame" to 600f)) {
            measure(stage, name, step)
        }
    }
    exitProcess(0)
}

@OptIn(InternalComposeUiApi::class)
private fun measure(stage: Stage, name: String, step: Float) {
    val size = IntSize(WIDTH * Stage.SCALE, HEIGHT * Stage.SCALE)
    val recomposer = FrameRecomposer(Dispatchers.Unconfined)
    val window = object : WindowInfo {
        override val isWindowFocused = true
        override val containerSize = size
        override val containerDpSize = DpSize(WIDTH.dp, HEIGHT.dp)
    }
    val platform = object : PlatformContext by PlatformContext.Empty() {
        override val windowInfo = window
    }
    val scene = CanvasLayersComposeScene(recomposer, Density(Stage.SCALE.toFloat()), size = size, platformContext = platform)
    scene.setContent { stage.Content() }
    val surface = Surface.makeRasterN32Premul(size.width, size.height)
    val recorder = PictureRecorder()
    val holder = SkiaCanvasHolder()
    val app = LongArray(FRAMES)
    val raster = LongArray(FRAMES)
    var nanos = 0L
    var direction = 1
    for (frame in -WARM_UP until FRAMES) {
        nanos += 8_333_333
        // Back and forth through the list, so that no run stands still at an end.
        if (frame % 300 == 0) direction = -direction
        val start = System.nanoTime()
        scene.sendPointerEvent(
            PointerEventType.Scroll,
            Offset(900f, 900f),
            scrollDelta = Offset(0f, -direction * step / SCROLL_UNIT),
            timeMillis = nanos / 1_000_000,
        )
        recomposer.performFrame(nanos)
        scene.measureAndLayout()
        val canvas = recorder.beginRecording(Rect.makeWH(size.width.toFloat(), size.height.toFloat()))
        holder.drawInto(canvas) { scene.draw(this) }
        val picture = recorder.finishRecordingAsPicture()
        val recorded = System.nanoTime()
        surface.canvas.drawPicture(picture)
        val end = System.nanoTime()
        picture.close()
        if (frame >= 0) {
            app[frame] = recorded - start
            raster[frame] = end - recorded
        }
    }
    println(name)
    println("  compose, layout, record: ${summary(app)}")
    println("  pixels on the processor: ${summary(raster)}")
    println("  first visible row: ${stage.app.table?.list?.firstVisibleItemIndex}")
    scene.close()
    recomposer.close()
}

/** What one unit of a mouse wheel scrolls by on this platform, in dp. */
private const val SCROLL_UNIT = 10f

private fun summary(nanos: LongArray): String {
    nanos.sort()
    fun at(share: Double) = "%.2f".format(nanos[(nanos.size * share).toInt().coerceAtMost(nanos.lastIndex)] / 1e6)
    return "median ${at(0.5)}, 95 % ${at(0.95)}, 99 % ${at(0.99)}, max ${at(1.0)} ms"
}
