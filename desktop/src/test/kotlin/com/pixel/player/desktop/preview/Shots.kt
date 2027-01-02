package com.pixel.player.desktop.preview

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.pixel.player.desktop.ui.PanelTab

/** The names match the pictures in `design/mock/out` where there is one. */
val Shots = listOf(
    Shot("songs") { designState(rowY = 285) },
    Shot("songs-light", isDark = false) { designState(rowY = 285) },
    Shot("songs-wide", 1728, 1080) { designState(rowY = 315) },
    Shot("songs-small", 900, 600) { designState(rowY = 253) },
    Shot("lyrics", playsBoutIt = true) {
        app.showPanel(PanelTab.Lyrics)
        selectRange()
    },
    Shot("menu") {
        selectRange()
        click(600, 450, PointerButton.Secondary)
        press(Key.DirectionDown)
    },
    Shot("menu-song") { click(600, 245, PointerButton.Secondary) },
    Shot("menu-settings-light", isDark = false) { click(179, 693) },
    Shot("info") { app.info = library.track(5) },
    Shot("focus") {
        repeat(3) { press(Key.Tab) }
    },
    Shot("search") {
        press(Key.K, isMeta = true)
        app.search("the")
    },
    Shot("sorted") { click(510, 160) },
    Shot("empty-favorites") {
        app.search("nothing like this")
    },
    Shot("collapsed") { app.settings.update { copy(isSidebarCollapsed = true) } },
    Shot("no-panel", 1131, 760) { app.togglePanel() },
    Shot("medium", 1100, 700),
    Shot("paused-hover") {
        app.togglePlay()
        hover(53, 770)
    },
    Shot("seek-hover") { hover(700, 795) },
    Shot("tooltip") { hover(1119, 31) },
    Shot("drag") {
        selectRange()
        pointer(PointerEventType.Move, 600, 490)
        pointer(PointerEventType.Press, 600, 490, PointerButton.Primary, isPressed = true)
        pointer(PointerEventType.Move, 800, 500, PointerButton.Primary, isPressed = true)
        pointer(PointerEventType.Move, 1100, 540, PointerButton.Primary, isPressed = true)
    },
    Shot("grey-cover") { app.play(listOf(library.track(0)), 0, "") },
    Shot("grey-cover-light", isDark = false) { app.play(listOf(library.track(0)), 0, "") },
    Shot("controls", 900, 600, content = { Controls(it) }),
    Shot("controls-light", 900, 600, isDark = false, content = { Controls(it) }),
)

/** Answer to step out! are selected, and the pointer is on Ribbon In the Sea. */
private fun Stage.designState(rowY: Int) {
    selectRange()
    hover(600, rowY)
}

private fun Stage.selectRange() {
    app.table!!.moveLeadTo(6, isRange = false)
    app.table!!.moveLeadTo(7, isRange = true)
}
