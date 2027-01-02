package com.pixel.player.desktop.preview

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.pixel.player.desktop.pickMusicFolder
import com.pixel.player.desktop.pickPlaylist
import com.pixel.player.desktop.pickPlaylistTarget
import com.pixel.player.desktop.lyrics.OnlineLyrics
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.AppWindow
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.SettingsStore
import dev.nucleusframework.application.nucleusApplication
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.delay

/** The real window with the songs of the design. The player only moves its clock. */
fun main() = nucleusApplication {
    val scope = rememberCoroutineScope()
    val app = remember {
        val mock = Path.of("design/mock")
        val library = SampleLibrary(mock, copies = 56)
        val player = SamplePlayer(listOf(library.track(5), library.track(16), library.track(1), library.boutIt), position = 54_000)
        AppState(player, library, SampleCovers(library, mock), SettingsStore(null, scope),
            OnlineLyrics(Files.createTempDirectory("lyrics"), SampleLrcLib), scope, ::pickMusicFolder, {}, ::pickPlaylist, ::pickPlaylistTarget).apply {
            settings.update { copy(panel = PanelTab.Queue) }
        }
    }
    LaunchedEffect(app) {
        val player = app.player as SamplePlayer
        while (true) {
            delay(POSITION_STEP_MS)
            if (player.state.value.isPlaying) player.position += POSITION_STEP_MS
        }
    }
    AppWindow(app, onQuit = ::exitApplication)
}

private const val POSITION_STEP_MS = 50L
