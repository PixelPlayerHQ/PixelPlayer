package com.pixel.player.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.pixel.player.desktop.ui.AppWindow
import dev.nucleusframework.application.nucleusApplication
import java.nio.file.Path

fun main(args: Array<String>) = nucleusApplication(args) {
    val scope = rememberCoroutineScope()
    val graph = remember { AppGraph(dataFolder(), scope) }
    AppWindow(
        graph.app,
        onQuit = {
            graph.close()
            exitApplication()
        },
    )
}

/** Where the index, the scaled covers, the queue and the settings are. Another one for tests and trials. */
private fun dataFolder(): Path =
    System.getenv("PIXELPLAYER_HOME")?.let { Path.of(it) }
        ?: Path.of(System.getProperty("user.home"), "Library", "Application Support", "com.pixel.player.desktop")
