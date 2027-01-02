package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.player.ReplayGainMode
import dev.nucleusframework.menu.macos.NativeKey
import dev.nucleusframework.menu.macos.NativeKeyShortcut
import dev.nucleusframework.menu.macos.NativeMenuBar

/**
 * The menu bar of macOS. There is no Edit menu: its shortcuts would be taken from the text fields,
 * which handle them themselves.
 */
@Composable
fun MenuBar(app: AppState, onMinimize: () -> Unit, onZoom: () -> Unit, onClose: () -> Unit, onQuit: () -> Unit) {
    val playback by app.player.state.collectAsState()
    val playerSettings by app.player.settings.collectAsState()
    val library by app.library.state.collectAsState()
    val settings = app.settings.value
    val hasFolder = library.folders.isNotEmpty()
    val isLibrary = hasFolder && app.mode == WindowMode.Library
    val hasSong = playback.current != null
    // In a text field, Command and an arrow move the cursor.
    fun arrow(key: String) = if (app.isEditing) null else NativeKeyShortcut(key)

    NativeMenuBar {
        Menu(Strings.AppName) {
            Menu(Strings.Appearance) {
                fun appearance(text: String, value: Appearance) =
                    RadioButtonItem(text, settings.appearance == value, onClick = { app.settings.update { copy(appearance = value) } })
                appearance(Strings.FollowSystem, Appearance.System)
                appearance(Strings.LightTheme, Appearance.Light)
                appearance(Strings.DarkTheme, Appearance.Dark)
            }
            Separator()
            Item(Strings.Quit, shortcut = NativeKeyShortcut("q"), onClick = onQuit)
        }
        Menu(Strings.FileMenu) {
            Item(Strings.NewPlaylist, enabled = isLibrary, shortcut = NativeKeyShortcut("n")) { app.playlists.startNew() }
            Item(Strings.ImportPlaylist, enabled = isLibrary) { app.playlists.import() }
            Separator()
            Item(Strings.AddMusicFolder, shortcut = NativeKeyShortcut("o")) { app.addFolder() }
            Item(Strings.ScanAgain, enabled = hasFolder, shortcut = NativeKeyShortcut("r")) { app.library.rescan() }
            Separator()
            Item(Strings.CloseWindow, shortcut = NativeKeyShortcut("w"), onClick = onClose)
        }
        Menu(Strings.PlaybackMenu) {
            Item(if (playback.isPlaying) Strings.Pause else Strings.Play, enabled = hasFolder) { app.togglePlay() }
            Item(Strings.NextSong, enabled = hasSong, shortcut = arrow(NativeKey.RIGHT)) { app.player.next() }
            Item(Strings.PreviousSong, enabled = hasSong, shortcut = arrow(NativeKey.LEFT)) { app.player.previous() }
            Separator()
            CheckboxItem(Strings.Shuffle, playback.shuffle, { app.player.setShuffle(it) })
            CheckboxItem(
                if (playback.repeat == RepeatMode.One) Strings.RepeatSong else Strings.RepeatQueue,
                playback.repeat != RepeatMode.Off,
                { app.player.cycleRepeat() },
            )
            Separator()
            Item(if (playerSettings.volume == 0f) Strings.Unmute else Strings.Mute) { app.toggleMute() }
            Menu(Strings.Crossfade) {
                for (seconds in CrossfadeSeconds) {
                    RadioButtonItem(
                        Strings.crossfade(seconds),
                        playerSettings.crossfadeMs == seconds * 1000,
                        onClick = { app.player.setCrossfade(seconds * 1000) },
                    )
                }
            }
            Menu(Strings.EvenVolume) {
                for (mode in ReplayGainMode.entries) {
                    RadioButtonItem(
                        Strings.replayGain(mode),
                        playerSettings.replayGain == mode,
                        onClick = { app.player.setReplayGain(mode) },
                    )
                }
            }
        }
        Menu(Strings.ViewMenu) {
            Item(Strings.Songs, enabled = hasFolder, shortcut = NativeKeyShortcut("1")) { app.go(Screen.Songs) }
            Item(Strings.Albums, enabled = hasFolder, shortcut = NativeKeyShortcut("2")) { app.go(Screen.Albums) }
            Item(Strings.Artists, enabled = hasFolder, shortcut = NativeKeyShortcut("3")) { app.go(Screen.Artists) }
            Item(Strings.Favorites, enabled = hasFolder, shortcut = NativeKeyShortcut("4")) { app.go(Screen.Favorites) }
            Item(Strings.Folders, enabled = hasFolder, shortcut = NativeKeyShortcut("5")) { app.go(Screen.Folder(null)) }
            Item(Strings.Equalizer, enabled = hasFolder, shortcut = NativeKeyShortcut("e")) { app.go(Screen.Equalizer) }
            Separator()
            Item(Strings.Back, enabled = isLibrary && app.navigator.canGoBack, shortcut = NativeKeyShortcut("[")) { app.back() }
            Item(Strings.Forward, enabled = isLibrary && app.navigator.canGoForward, shortcut = NativeKeyShortcut("]")) { app.forward() }
            Item(Strings.SearchLibrary, enabled = hasFolder, shortcut = NativeKeyShortcut("k")) { app.focusSearch() }
            Separator()
            Item(Strings.ToggleSidebar, enabled = isLibrary) {
                app.settings.update { copy(isSidebarCollapsed = !isSidebarCollapsed) }
            }
            Item(Strings.SidePanel, enabled = isLibrary, shortcut = NativeKeyShortcut("j")) { app.togglePanel() }
            Item(Strings.Lyrics, enabled = hasFolder && app.mode != WindowMode.Mini, shortcut = NativeKeyShortcut("l")) {
                app.showPanel(PanelTab.Lyrics)
            }
            Separator()
            CheckboxItem(
                Strings.NowPlaying,
                app.mode == WindowMode.NowPlaying,
                { if (it) app.openNowPlaying() else app.restore() },
                enabled = hasFolder,
            )
            CheckboxItem(
                Strings.MiniPlayer,
                app.mode == WindowMode.Mini,
                { app.toggleMini() },
                enabled = hasFolder,
                shortcut = NativeKeyShortcut("m", shift = true),
            )
        }
        MenuWindow(Strings.WindowMenu) {
            Item(Strings.Minimize, shortcut = NativeKeyShortcut("m"), onClick = onMinimize)
            Item(Strings.Zoom, enabled = app.mode != WindowMode.Mini, onClick = onZoom)
        }
    }
}

private val CrossfadeSeconds = listOf(0, 2, 4, 6, 8, 12)
