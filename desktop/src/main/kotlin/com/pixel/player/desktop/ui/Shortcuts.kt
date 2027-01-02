package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.ui.components.SEEK_STEP_MS

/**
 * The keys of the app, for what focused controls and text fields left over. On a Mac the menu bar
 * takes its own shortcuts before they get here.
 */
fun AppState.onShortcut(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    clock.attend()
    if (event.key == Key.Escape) return escape()
    if (!Host.isMac && onWindowKey(event)) return true
    if (menus.isOpen || sleepAnchor != null || info != null || playlists.dialog != null || servers.dialog != null) return false
    if (event.isCommandPressed) return onCommand(event) || !Host.isMac && onMenuCommand(event)
    if (isEditing || event.isMetaPressed || event.isCtrlPressed) return false
    if (event.isAltPressed) return onMoveKey(event)
    when (event.key) {
        Key.Spacebar -> togglePlay()
        Key.DirectionLeft -> clock.seekBy(-SEEK_STEP_MS)
        Key.DirectionRight -> clock.seekBy(SEEK_STEP_MS)
        else -> return onTableKey(event)
    }
    return true
}

private fun AppState.onCommand(event: KeyEvent): Boolean {
    when (event.key) {
        Key.K -> focusSearch()
        Key.E -> go(Screen.Equalizer)
        Key.Comma -> go(Screen.Settings)
        Key.L -> showPanel(PanelTab.Lyrics)
        Key.J -> if (mode == WindowMode.Library) togglePanel() else return false
        Key.M -> if (event.isShiftPressed) toggleMini() else return false
        Key.LeftBracket -> back()
        Key.RightBracket -> forward()
        // In a text field these move the cursor or select the text.
        Key.DirectionLeft -> if (isEditing) return false else player.previous()
        Key.DirectionRight -> if (isEditing) return false else player.next()
        Key.A -> if (isEditing || table == null) return false else table?.selectAll()
        else -> return false
    }
    return true
}

/** What works whatever is open. On a Mac the system and the menu bar have it. */
private fun AppState.onWindowKey(event: KeyEvent): Boolean {
    val window = window ?: return false
    when {
        event.key == Key.F11 -> if (mode == WindowMode.Mini) return false else window.toggleFullScreen()
        event.key == Key.F10 && !event.isShiftPressed -> if (menus.isOpen) menus.dismiss() else openAppMenu()
        event.isCommandPressed && event.key == Key.Q -> window.quit()
        event.isCommandPressed && event.key == Key.W -> if (mode == WindowMode.Mini) restore() else window.quit()
        else -> return false
    }
    return true
}

/** The shortcuts that a Mac has in its menu bar. */
private fun AppState.onMenuCommand(event: KeyEvent): Boolean {
    val isLibrary = mode == WindowMode.Library
    when (event.key) {
        Key.F -> focusSearch()
        Key.N -> if (isLibrary) playlists.startNew() else return false
        Key.O -> addFolder()
        Key.R -> refresh()
        Key.One -> go(Screen.Songs)
        Key.Two -> go(Screen.Albums)
        Key.Three -> go(Screen.Artists)
        Key.Four -> go(Screen.Favorites)
        Key.Five -> go(Screen.Folder(null))
        else -> return false
    }
    return true
}

/** Option and an arrow move the selected songs of a playlist. Elsewhere Alt and an arrow also walk through the history. */
private fun AppState.onMoveKey(event: KeyEvent): Boolean = when (event.key) {
    Key.DirectionLeft -> if (Host.isMac) null else true.also { back() }
    Key.DirectionRight -> if (Host.isMac) null else true.also { forward() }
    Key.DirectionUp -> table?.moveSelected(isUp = true)
    Key.DirectionDown -> table?.moveSelected(isUp = false)
    else -> null
} ?: false

private fun AppState.onTableKey(event: KeyEvent): Boolean {
    val table = table ?: return false
    val isRange = event.isShiftPressed
    when (event.key) {
        Key.DirectionUp -> table.moveLead(-1, isRange)
        Key.DirectionDown -> table.moveLead(1, isRange)
        Key.PageUp -> table.moveLead(-table.page, isRange)
        Key.PageDown -> table.moveLead(table.page, isRange)
        Key.MoveHome -> table.moveLeadTo(0, isRange)
        Key.MoveEnd -> table.moveLeadTo(Int.MAX_VALUE, isRange)
        Key.Enter, Key.NumPadEnter -> return table.playLead()
        Key.Backspace, Key.Delete -> return table.removeSelected()
        else -> return false
    }
    return true
}

/** One step back: a drag, a menu, a dialog, the query, a player window, the selection, the panel. */
private fun AppState.escape(): Boolean {
    when {
        drag.dragged != null -> drag.cancel()
        menus.isOpen -> menus.dismiss()
        sleepAnchor != null -> closeSleepTimer()
        info != null -> info = null
        playlists.dialog != null -> playlists.dismiss()
        servers.dialog != null -> servers.dismiss()
        lyricsSearch != null -> closeLyricsSearch()
        query.isNotEmpty() -> search("")
        mode != WindowMode.Library -> restore()
        !selection.isEmpty -> selection.clear()
        settings.value.panel != null -> togglePanel()
        else -> return false
    }
    return true
}
