package com.pixel.player.desktop.ui

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.TextEditor

/** What only the window itself can do. */
@Immutable
class WindowCommands(val isFullScreen: Boolean, val toggleFullScreen: () -> Unit, val quit: () -> Unit)

/** The commands that a Mac has in its menu bar and that have no button of their own. */
internal fun AppState.openAppMenu() {
    val anchor = when (mode) {
        WindowMode.Library -> menuButton.bounds
        WindowMode.NowPlaying -> stageMenuButton.bounds
        WindowMode.Mini -> return
    }
    if (!anchor.isEmpty) menus.open(anchor, appMenu(), isMain = true)
}

private fun AppState.appMenu(): List<MenuEntry> = buildList {
    if (mode == WindowMode.Library) {
        add(MenuEntry.Item(Strings.NewPlaylist, hint = Strings.command("N")) { playlists.startNew() })
        add(MenuEntry.Item(Strings.ImportPlaylist) { playlists.import() })
        add(MenuEntry.Divider)
    }
    add(MenuEntry.Item(Strings.AddMusicFolder, hint = Strings.command("O"), onClick = ::addFolder))
    add(MenuEntry.Item(Strings.AddServerMenu, onClick = servers::startAdding))
    add(MenuEntry.Item(Strings.ScanAgain, hint = Strings.command("R"), onClick = ::refresh))
    add(MenuEntry.Divider)
    window?.let { add(MenuEntry.Item(if (it.isFullScreen) Strings.LeaveFullScreen else Strings.EnterFullScreen, hint = "F11", onClick = it.toggleFullScreen)) }
    add(MenuEntry.Item(Strings.Settings, hint = Strings.command(",")) { go(Screen.Settings) })
    add(MenuEntry.Item(Strings.AboutApp) { go(Screen.About) })
    window?.let {
        add(MenuEntry.Divider)
        add(MenuEntry.Item(Strings.Quit, hint = Strings.command("Q"), onClick = it.quit))
    }
}

/** What a secondary click on a text field offers where no menu bar has it: only what it can do now. */
internal fun TextEditor.menu(): List<MenuEntry> = buildList {
    if (text.undoState.canUndo) add(MenuEntry.Item(Strings.Undo, hint = Strings.command("Z"), onClick = ::undo))
    if (text.undoState.canRedo) add(MenuEntry.Item(Strings.Redo, hint = Strings.command("Shift+Z"), onClick = ::redo))
    if (isNotEmpty()) add(MenuEntry.Divider)
    if (!isSecret && !text.selection.collapsed) {
        add(MenuEntry.Item(Strings.Cut, hint = Strings.command("X"), onClick = ::cut))
        add(MenuEntry.Item(Strings.Copy, hint = Strings.command("C"), onClick = ::copy))
    }
    add(MenuEntry.Item(Strings.Paste, hint = Strings.command("V"), onClick = ::paste))
    if (text.text.isNotEmpty()) add(MenuEntry.Item(Strings.SelectAll, hint = Strings.command("A"), onClick = ::selectAll))
}
