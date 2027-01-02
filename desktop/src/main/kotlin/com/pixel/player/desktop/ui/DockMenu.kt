package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.pixel.player.desktop.ui.language.appLanguage
import dev.nucleusframework.launcher.macos.DockMenuItem
import dev.nucleusframework.launcher.macos.DockMenuListener
import dev.nucleusframework.launcher.macos.MacOsDockMenu

/** What a secondary click on the icon in the Dock offers, over what macOS adds by itself. */
@Composable
fun DockMenu(app: AppState) {
    val playback by app.player.state.collectAsState()
    val library by app.library.state.collectAsState()
    val hasSong = playback.current != null
    val canPlay = hasSong || library.folders.isNotEmpty()
    DisposableEffect(app) {
        MacOsDockMenu.listener = DockMenuListener { item ->
            when (item) {
                PLAY -> app.togglePlay()
                NEXT -> app.player.next()
                PREVIOUS -> app.player.previous()
            }
        }
        onDispose {
            MacOsDockMenu.clearDockMenu()
            MacOsDockMenu.listener = null
        }
    }
    LaunchedEffect(playback.isPlaying, hasSong, canPlay, appLanguage) {
        MacOsDockMenu.setDockMenu(
            listOf(
                DockMenuItem(PLAY, if (playback.isPlaying) Strings.Pause else Strings.Play, canPlay),
                DockMenuItem(NEXT, Strings.NextSong, hasSong),
                DockMenuItem(PREVIOUS, Strings.PreviousSong, hasSong),
            ),
        )
    }
}

private const val PLAY = 1
private const val NEXT = 2
private const val PREVIOUS = 3
