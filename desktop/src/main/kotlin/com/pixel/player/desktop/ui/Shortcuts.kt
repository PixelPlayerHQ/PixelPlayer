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
import com.pixel.player.desktop.ui.components.SEEK_STEP_MS

private val isMac = System.getProperty("os.name").startsWith("Mac")

/** Command on a Mac, Control elsewhere. */
private val KeyEvent.isCommand get() = if (isMac) isMetaPressed else isCtrlPressed

/**
 * The keys of the app, for what focused controls and text fields left over. On a Mac the menu bar
 * takes its own shortcuts before they get here.
 */
fun AppState.onShortcut(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.key == Key.Escape) return escape()
    if (menus.isOpen || sleepAnchor != null || info != null || playlists.dialog != null || servers.dialog != null) return false
    if (event.isCommand) return onCommand(event)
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

/** Option and an arrow move the selected songs of a playlist. */
private fun AppState.onMoveKey(event: KeyEvent): Boolean = when (event.key) {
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
