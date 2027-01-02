package com.pixel.player.desktop

import androidx.compose.runtime.snapshotFlow
import com.pixel.player.desktop.engine.NativeAudioEngine
import com.pixel.player.desktop.engine.NativeMediaProbe
import com.pixel.player.desktop.library.LibraryImpl
import com.pixel.player.desktop.lyrics.OnlineLyrics
import com.pixel.player.desktop.player.PlayCounter
import com.pixel.player.desktop.player.PlayerImpl
import com.pixel.player.desktop.player.SystemMedia
import com.pixel.player.desktop.server.PlayReporter
import com.pixel.player.desktop.server.SystemHttp
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.SettingsStore
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/** Everything that lives as long as the app, created in the order in which it is needed. */
class AppGraph(dataFolder: Path, parent: CoroutineScope) : AutoCloseable {
    init {
        Files.createDirectories(dataFolder)
    }

    private val scope = parent + Job(parent.coroutineContext.job)
    private var isClosed = false

    private val library = LibraryImpl(dataFolder, NativeMediaProbe)
    private val player = PlayerImpl(NativeAudioEngine(), dataFolder, songs = library.serversImpl)
    private val settings = SettingsStore(dataFolder.resolve("window.json"), scope)
    private val systemCover = SystemCover(library.covers, dataFolder.resolve("now-playing"))

    val app = AppState(player, library, library.covers, settings, OnlineLyrics(dataFolder.resolve("lyrics"), SystemHttp), scope, ::pickMusicFolder, ::showFile, ::pickPlaylist, ::pickPlaylistTarget, ::systemLanguages)

    /** Not in a silent trial run: it would take Now Playing and the media keys from what really plays. */
    private val systemMedia = if (System.getenv("PIXELPLAYER_AUDIO") == "null") {
        null
    } else {
        SystemMedia(player, onRaise = { app.raiseWindow() }, onQuit = { app.window?.quit?.invoke() }) { track -> app.coverOf(track)?.let { systemCover.urlOf(it) } }
    }

    private var accounts: List<String> = emptyList()

    init {
        StartTrace.mark("graph")
        scope.launch { app.isSystemMotionReduced = isMotionReduced() }
        scope.launch { snapshotFlow { app.isMotionReduced }.collect { Motion.isReduced = it } }
        val reporter = PlayReporter(player.state, player.jumps, player::positionMs, library.serversImpl::report)
        scope.launch(Dispatchers.Default) { reporter.run() }
        val counter = PlayCounter(player.state, player.jumps, player::positionMs) { track ->
            library.playlists.addPlay(track)
            library.serversImpl.countPlay(track, reporter.isReported(track))
        }
        scope.launch(Dispatchers.Default) { counter.run() }
        scope.launch {
            combine(library.state, library.servers.state) { shown, servers ->
                if (shown.isReady) Sources(servers[shown.source]?.server?.account.orEmpty(), servers.all.map { it.server.account }) else null
            }.filterNotNull().distinctUntilChanged().collect { sources ->
                (accounts - sources.all.toSet()).forEach(player::forgetSession)
                accounts = sources.all
                player.openSession(sources.shown)
            }
        }
    }

    /** By the accounts of the servers, whose names nothing else ever gets. This computer has an empty one. */
    private data class Sources(val shown: String, val all: List<String>)

    /** Takes as long as the disk does. Who calls it a second time waits for the first one. */
    @Synchronized
    override fun close() {
        if (isClosed) return
        isClosed = true
        settings.flush()
        // What the windows left running must not come to a closed library.
        scope.cancel()
        systemMedia?.close()
        player.close()
        library.close()
    }

    /** The file manager with [path] selected. It may take its time to answer. */
    private fun showFile(path: String) {
        scope.launch(Dispatchers.IO) {
            try {
                Host.current.showFile(path)
            } catch (e: IOException) {
                System.err.println("Can't show $path: $e")
            }
        }
    }
}
