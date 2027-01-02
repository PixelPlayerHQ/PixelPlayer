package com.pixel.player.desktop.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.pixel.player.desktop.ui.AppContent
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.components.Tooltips
import com.pixel.player.desktop.ui.Screen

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
    Shot("tooltip") {
        hover(1143, 31)
        // The delay of a tooltip runs in real time.
        Thread.sleep(Tooltips.DELAY_MS + 200)
    },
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
    Shot("now", playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-light", isDark = false, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-wide", 1728, 1080, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-small", 900, 600, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-cover") { app.openNowPlaying() },
    Shot("now-cover-light", isDark = false) { app.openNowPlaying() },
    Shot("now-cover-wide", 1728, 1080) { app.openNowPlaying() },
    Shot("now-cover-small", 900, 600) { app.openNowPlaying() },
    Shot("albums") { open(Screen.Albums) },
    Shot("albums-light", isDark = false) { open(Screen.Albums) },
    Shot("albums-small", 900, 600) { open(Screen.Albums) },
    Shot("album") { open(Screen.Album(library.track(6).albumId)) },
    Shot("album-light", isDark = false) { open(Screen.Album(library.track(6).albumId)) },
    Shot("album-small", 900, 600) { open(Screen.Album(library.track(6).albumId)) },
    Shot("artists") { open(Screen.Artists) },
    Shot("artists-light", isDark = false) { open(Screen.Artists) },
    Shot("eq") { open(Screen.Equalizer) },
    Shot("eq-light", isDark = false) { open(Screen.Equalizer) },
    Shot("eq-small", 900, 600) { open(Screen.Equalizer) },
    Shot("empty") { showFirstRun() },
    Shot("empty-light", isDark = false) { showFirstRun() },
    Shot("empty-small", 900, 600) { showFirstRun() },
    Shot("mini", 408, 148, content = { Mini(it) }),
    Shot("mini-light", 408, 148, isDark = false, content = { Mini(it) }),
    Shot("now-paused") {
        app.openNowPlaying()
        app.togglePlay()
        app.player.setShuffle(true)
        app.player.cycleRepeat()
        app.toggleFavorite(5)
    },
    Shot("now-no-lyrics") {
        app.openNowPlaying()
        app.showPanel(PanelTab.Lyrics)
    },
    Shot("now-free", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        scroll(1000, 400, 6f)
        hover(800, 400)
    },
    Shot("now-end", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        scroll(1000, 400, 30f)
    },
    Shot("now-nothing") {
        app.openNowPlaying()
        player.play(emptyList())
    },
    Shot("now-menu") {
        app.openNowPlaying()
        settle()
        click(1100, 40)
    },
    Shot("now-focus", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        repeat(5) { press(Key.Tab) }
    },
    Shot("albums-hover") {
        open(Screen.Albums)
        settle()
        hover(700, 300)
    },
    Shot("albums-compact") {
        app.settings.update { copy(hasSmallAlbums = true) }
        open(Screen.Albums)
    },
    Shot("albums-wide", 1728, 1080) { open(Screen.Albums) },
    Shot("albums-narrow", 900, 600) { app.go(Screen.Albums) },
    Shot("album-narrow", 900, 600) { app.go(Screen.Album(library.track(6).albumId)) },
    Shot("eq-off") {
        open(Screen.Equalizer)
        settle()
        click(1200, 111)
    },
    Shot("eq-narrow", 900, 600) { app.go(Screen.Equalizer) },
    Shot("eq-presets") {
        open(Screen.Equalizer)
        settle()
        click(380, 179)
    },
    Shot("empty-wide", 1728, 1080) { showFirstRun() },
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

/** The small window from its first frame on, as the app opens it. */
@Composable
private fun Mini(app: AppState) {
    remember { app.openMini() }
    AppContent(app)
}

private fun Stage.open(screen: Screen) {
    app.settings.update { copy(panel = null) }
    app.go(screen)
}

private fun Stage.showFirstRun() {
    library.state.value.folders.forEach(library::removeFolder)
    player.play(emptyList())
}
