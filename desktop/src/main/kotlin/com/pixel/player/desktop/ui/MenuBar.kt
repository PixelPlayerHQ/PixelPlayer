package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.pixel.player.desktop.hideApp
import com.pixel.player.desktop.hideOtherApps
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.player.SleepTimer
import com.pixel.player.desktop.showAllApps
import com.pixel.player.desktop.timeOfDay
import com.pixel.player.desktop.ui.sleep.SleepMinutes
import com.pixel.player.desktop.ui.sleep.sleepIn
import dev.nucleusframework.menu.macos.NativeKey
import dev.nucleusframework.menu.macos.NativeKeyShortcut
import dev.nucleusframework.menu.macos.NativeMenuBar

/** The menu bar of macOS. [isFullScreen] is about the main window, the only one that can fill a screen. */
@Composable
fun MenuBar(
    app: AppState,
    isFullScreen: Boolean,
    onFullScreen: () -> Unit,
    onMinimize: () -> Unit,
    onZoom: () -> Unit,
    onClose: () -> Unit,
    onQuit: () -> Unit,
) {
    val playback by app.player.state.collectAsState()
    val playerSettings by app.player.settings.collectAsState()
    val hasFolder = app.hasMusic()
    val isLibrary = hasFolder && app.mode == WindowMode.Library
    val hasSong = playback.current != null
    // In a text field, Command and an arrow move the cursor.
    fun arrow(key: String) = if (app.isEditing) null else NativeKeyShortcut(key)

    NativeMenuBar {
        Menu(Strings.AppName) {
            Item(Strings.AboutApp, enabled = hasFolder) { app.go(Screen.About) }
            Separator()
            Item(Strings.OpenSettings, enabled = hasFolder, shortcut = NativeKeyShortcut(",")) { app.go(Screen.Settings) }
            Separator()
            Item(Strings.Hide, shortcut = NativeKeyShortcut("h"), onClick = ::hideApp)
            Item(Strings.HideOthers, shortcut = NativeKeyShortcut("h", option = true), onClick = ::hideOtherApps)
            Item(Strings.ShowAll, onClick = ::showAllApps)
            Separator()
            Item(Strings.Quit, shortcut = NativeKeyShortcut("q"), onClick = onQuit)
        }
        Menu(Strings.FileMenu) {
            Item(Strings.NewPlaylist, enabled = isLibrary, shortcut = NativeKeyShortcut("n")) { app.playlists.startNew() }
            Item(Strings.ImportPlaylist, enabled = isLibrary) { app.playlists.import() }
            Separator()
            Item(Strings.AddMusicFolder, shortcut = NativeKeyShortcut("o")) { app.addFolder() }
            Item(Strings.AddServerMenu) { app.servers.startAdding() }
            Item(Strings.ScanAgain, enabled = hasFolder, shortcut = NativeKeyShortcut("r")) { app.refresh() }
            Separator()
            Item(Strings.CloseWindow, shortcut = NativeKeyShortcut("w"), onClick = onClose)
        }
        Menu(Strings.EditMenu) {
            val editor = app.editor
            val isEditing = editor != null
            Item(Strings.Undo, enabled = isEditing, shortcut = NativeKeyShortcut("z")) { editor?.undo() }
            Item(Strings.Redo, enabled = isEditing, shortcut = NativeKeyShortcut("z", shift = true)) { editor?.redo() }
            Separator()
            Item(Strings.Cut, enabled = isEditing && !editor.isSecret, shortcut = NativeKeyShortcut("x")) { editor?.cut() }
            Item(Strings.Copy, enabled = isEditing && !editor.isSecret, shortcut = NativeKeyShortcut("c")) { editor?.copy() }
            Item(Strings.Paste, enabled = isEditing, shortcut = NativeKeyShortcut("v")) { editor?.paste() }
            Item(Strings.SelectAll, enabled = isEditing || isLibrary, shortcut = NativeKeyShortcut("a")) {
                if (editor != null) editor.selectAll() else app.table?.selectAll()
            }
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
            Menu(Strings.SleepTimer) {
                val timer = playback.sleepTimer
                if (timer is SleepTimer.At) {
                    Item(Strings.sleepsAt(timeOfDay(timer.timeMs)), enabled = false)
                    Separator()
                }
                for (minutes in SleepMinutes) Item(Strings.minutes(minutes), enabled = hasSong) { app.player.setSleepTimer(sleepIn(minutes)) }
                CheckboxItem(
                    Strings.EndOfSong,
                    timer == SleepTimer.EndOfSong,
                    { app.player.setSleepTimer(if (it) SleepTimer.EndOfSong else null) },
                    enabled = hasSong,
                )
                Separator()
                Item(Strings.CancelTimer, enabled = timer != null) { app.player.setSleepTimer(null) }
            }
            Separator()
            Item(if (playerSettings.volume == 0f) Strings.Unmute else Strings.Mute) { app.toggleMute() }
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
            Separator()
            Item(
                if (isFullScreen) Strings.LeaveFullScreen else Strings.EnterFullScreen,
                enabled = app.mode != WindowMode.Mini,
                shortcut = NativeKeyShortcut("f", control = true),
                onClick = onFullScreen,
            )
        }
        MenuWindow(Strings.WindowMenu) {
            Item(Strings.Minimize, shortcut = NativeKeyShortcut("m"), onClick = onMinimize)
            Item(Strings.Zoom, enabled = app.mode != WindowMode.Mini, onClick = onZoom)
        }
    }
}
