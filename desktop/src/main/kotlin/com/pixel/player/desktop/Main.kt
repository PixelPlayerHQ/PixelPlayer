package com.pixel.player.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.pixel.player.desktop.ui.AppWindow
import dev.nucleusframework.application.NucleusApplicationScope
import dev.nucleusframework.application.nucleusApplication
import java.nio.file.Path

fun main(args: Array<String>) {
    StartTrace.mark("main")
    limitGraphicsMemory()
    nucleusApplication(args) { Application() }
}

@Composable
private fun NucleusApplicationScope.Application() {
    val scope = rememberCoroutineScope()
    val graph = remember { AppGraph(dataFolder(), scope) }
    LaunchedEffect(Unit) { System.getenv("PIXELPLAYER_ICON")?.let(::showInDock) }
    LaunchedEffect(graph) { System.getenv("PIXELPLAYER_TRIAL")?.let { Trial(graph.app).run(it.split(' ')) } }
    AppWindow(
        graph.app,
        onQuit = {
            graph.close()
            exitApplication()
        },
    )
}

/**
 * What Skia may keep for the next frame. The fullest screen needs 50 MB. By default it is 256 MB,
 * which one look through the albums fills.
 */
internal fun limitGraphicsMemory() {
    System.setProperty("skiko.gpu.resourceCacheLimit", "96m")
}

/** Where the index, the scaled covers, the queue and the settings are. Another one for tests and trials. */
private fun dataFolder(): Path =
    System.getenv("PIXELPLAYER_HOME")?.let { Path.of(it) }
        ?: Path.of(System.getProperty("user.home"), "Library", "Application Support", "com.pixel.player.desktop")
