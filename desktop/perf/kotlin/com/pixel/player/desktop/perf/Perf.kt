package com.pixel.player.desktop.perf

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.pollSystemTheme
import com.pixel.player.desktop.AppGraph
import com.pixel.player.desktop.Graphics
import com.pixel.player.desktop.StartTrace
import com.pixel.player.desktop.Trial
import com.pixel.player.desktop.ui.AppContent
import com.pixel.player.desktop.ui.AppTheme
import com.pixel.player.desktop.ui.components.LocalSystemLayers
import com.pixel.player.desktop.ui.components.SystemLayers
import dev.nucleusframework.application.internal.initializeFileKitIfPresent
import dev.nucleusframework.graalvm.GraalVmInitializer
import java.nio.file.Path
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The real app on a real library, drawn with the real pipeline, without a window, focus or sound.
 * See `perf/run.sh`. The arguments are the steps of [Trial] and these:
 *
 *     scroll=6       turns the wheel down over the content for so many seconds
 *     measure=songs  prints memory, and CPU and frames since the last step that printed
 *     watch=5        prints memory five times a second for so long
 *     menu close     covers the layers of the system, so that Compose draws again, and uncovers them
 *     snapshot=a.png what the screen would show
 *     move=700,790 press release
 *                    the pointer, in dp
 *     film=900,1560,760,60 cut=a.png
 *                    every frame of this part of the screen in between, in pixels, below each other
 *     window=1100,760  the size of the window, in dp
 *     sleep=300      waits milliseconds, for the steps between film and cut
 *     hold           keeps the process until it is killed, for footprint and vmmap
 */
fun main(args: Array<String>) {
    mark("main")
    Graphics.prepareInBackground()
    // From here on as in nucleusApplication, up to the first window.
    System.load(checkNotNull(System.getenv("PERF_LIBRARY")))
    System.getenv("PERF_ALLOCATIONS")?.let { PerfNative.trackMetal(prints = it == "print") }
    GraalVmInitializer.initialize()
    mark("platform")
    @OptIn(ExperimentalComposeUiApi::class)
    ComposeUiFlags.pollSystemTheme = false
    initializeFileKitIfPresent()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    scope.launch {
        try {
            Run(scope).steps(args.asList())
        } catch (e: Throwable) {
            e.printStackTrace()
            exitProcess(1)
        }
        exitProcess(0)
    }
    PerfNative.runMainLoop()
}

private fun mark(name: String) = StartTrace.mark(name)

private class Run(private val scope: CoroutineScope) {
    private val graph = AppGraph(Path.of(checkNotNull(System.getenv("PIXELPLAYER_HOME"))), scope)
    private val app = graph.app
    private val window = OffscreenWindow(1280, 820)
    private var last = Usage()
    private var pointerX = 0f
    private var pointerY = 0f
    private var isPressed = false
    private var film: Job? = null
    private var pictures = 0

    suspend fun steps(steps: List<String>) {
        mark("surface")
        var isComposed = false
        window.onPresent = {
            mark("frame ${window.frameCount}")
            if (window.frameCount == 4) window.onPresent = {}
        }
        window.setContent {
            val scope = rememberCoroutineScope()
            // PERF_LAYERS=off draws the seek bar as before there were layers.
            val layers = remember { if (System.getenv("PERF_LAYERS") == "off") null else SystemLayers(window.view, scope, app::isCovered) }
            CompositionLocalProvider(LocalSystemLayers provides layers) { AppTheme(app) { AppContent(app) } }
            SideEffect {
                if (!isComposed) mark("composition")
                isComposed = true
            }
        }
        Trial(app).run(steps) { name, value ->
            if (film?.isActive == true) println("film ${pictures + 1} $name $value")
            when (name) {
                "scroll" -> repeat(value.toInt() * 60) {
                    window.scroll(600, 450, 6f)
                    delay(16.milliseconds)
                }
                "measure" -> measure(value)
                "watch" -> repeat(value.toInt() * 5) {
                    val (footprint, graphics, _, metal) = PerfNative.memory().map { it / MB }
                    println("watch frame %4d  %4.0f MB, graphics %4.0f, metal %4.0f".format(window.frameCount, footprint, graphics, metal))
                    delay(200.milliseconds)
                }
                "menu" -> app.menus.open(Rect.Zero, emptyList())
                "close" -> app.menus.dismiss()
                "snapshot" -> PerfNative.snapshot(window.view, value)
                "window" -> value.split(',').map(String::toInt).let { (width, height) -> window.resize(width, height) }
                "sleep" -> delay(value.toLong().milliseconds)
                "move" -> {
                    val (x, y) = value.split(',').map(String::toFloat)
                    pointerX = x
                    pointerY = y
                    window.pointer(PointerEventType.Move, x, y, isPressed)
                }
                "press", "release" -> {
                    isPressed = name == "press"
                    window.pointer(if (isPressed) PointerEventType.Press else PointerEventType.Release, pointerX, pointerY, isPressed)
                }
                "film" -> {
                    val (x, y, width, height) = value.split(',').map(String::toInt)
                    PerfNative.startFilm(window.view, x, y, width, height)
                    film = scope.launch {
                        while (true) {
                            pictures = PerfNative.shoot()
                            delay(FILM_PAUSE_MS.milliseconds)
                        }
                    }
                }
                "cut" -> {
                    film?.cancelAndJoin()
                    PerfNative.saveFilm(value)
                }
                "hold" -> {
                    println("holding ${ProcessHandle.current().pid()}")
                    awaitCancellation()
                }
                else -> error("Unknown step $name")
            }
        }
        graph.close()
    }

    private fun measure(name: String) {
        val now = Usage.now(window)
        val (footprint, graphics, peak, metal) = PerfNative.memory().map { it / MB }
        val java = Runtime.getRuntime().run { "%.0f of %.0f".format((totalMemory() - freeMemory()) / MB, totalMemory() / MB) }
        println(
            "%-14s %4.0f MB, graphics %4.0f, rest %4.0f, peak %4.0f | metal %4.0f, skia %4.0f, java %s".format(
                name, footprint, graphics, footprint - graphics, peak, metal, window.skiaCacheBytes / MB, java,
            ),
        )
        val seconds = (now.nanos - last.nanos) / 1e9
        val frames = now.frames - last.frames
        if (last.nanos != 0L) {
            val cpu = now.threads.mapValues { (id, thread) -> thread.copy(second = thread.second - (last.threads[id]?.second ?: 0)) }.values
            // What ended in between is in no list any more, and the harness has no such threads but its helpers.
            val total = cpu.sumOf { it.second }
            println(
                "               cpu %4.1f %%, %5.1f frames/s, %.2f ms and %.2f megapixels a frame | %s".format(
                    total / 1e4 / seconds,
                    frames / seconds,
                    if (frames == 0) 0.0 else total / 1e3 / frames,
                    if (frames == 0) 0.0 else (now.pixels - last.pixels) / 1e6 / frames,
                    cpu.groupBy({ it.first.ifEmpty { "other" } }, { it.second }).mapValues { it.value.sum() }.entries
                        .sortedByDescending { it.value }.take(7).joinToString { "%s %.1f %%".format(it.key, it.value / 1e4 / seconds) },
                ),
            )
        }
        PerfNative.metalResources().takeIf { it.isNotEmpty() }?.let(::print)
        last = Usage.now(window)
    }
}

private class Usage(
    val nanos: Long = 0,
    val frames: Int = 0,
    val pixels: Long = 0,
    val threads: Map<String, Pair<String, Long>> = emptyMap(),
) {
    companion object {
        fun now(window: OffscreenWindow) = Usage(
            System.nanoTime(),
            window.frameCount,
            window.paintedPixels,
            PerfNative.threads().lines().filter { it.isNotEmpty() }.associate { line ->
                val (id, name, micros) = line.split('\t')
                id to (name to micros.toLong())
            },
        )
    }
}

private const val MB = 1048576.0

/** With the time that a picture takes, at least as often as a fast screen shows one. */
private const val FILM_PAUSE_MS = 4
