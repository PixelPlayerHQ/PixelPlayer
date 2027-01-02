package com.pixel.player.desktop

import com.pixel.player.desktop.engine.NativeAudioEngine
import com.pixel.player.desktop.engine.NativeMediaProbe
import com.pixel.player.desktop.library.LibraryImpl
import com.pixel.player.desktop.player.PlayerImpl
import com.pixel.player.desktop.player.SystemMedia
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.SettingsStore
import com.pixel.player.desktop.ui.pickMusicFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Everything that lives as long as the app, created in the order in which it is needed. */
class AppGraph(dataFolder: Path, scope: CoroutineScope) : AutoCloseable {
    init {
        Files.createDirectories(dataFolder)
    }

    private val library = LibraryImpl(dataFolder, NativeMediaProbe)
    private val player = PlayerImpl(NativeAudioEngine(), dataFolder)
    private val settings = SettingsStore(dataFolder.resolve("window.json"), scope)
    private val systemCover = SystemCover(library.covers, dataFolder.resolve("now-playing"))

    val app = AppState(player, library, library.covers, settings, scope, ::pickMusicFolder, ::showInFinder)

    private val systemMedia = SystemMedia(player) { track -> app.coverOf(track)?.let { systemCover.urlOf(it) } }

    init { /*TEMP*/ System.getenv("PP_ADD")?.let { library.addFolder(it); scope.launch { kotlinx.coroutines.delay(6000); app.play(library.tracks(), 0, "x"); kotlinx.coroutines.delay(5000); app.togglePlay() } } }
    override fun close() {
        settings.flush()
        systemMedia.close()
        player.close()
        library.close()
    }
}

/** Finder with [path] selected. */
private fun showInFinder(path: String) {
    try {
        ProcessBuilder("/usr/bin/open", "-R", path).start()
    } catch (e: IOException) {
        System.err.println("Can't show $path in Finder: $e")
    }
}
