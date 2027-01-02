package com.pixel.player.desktop.preview

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.components.Notice
import com.pixel.player.desktop.ui.language.Language
import java.nio.file.Files
import java.nio.file.Path
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface

/**
 * What happens after [act], as pictures of [part] (in dp) in [columns], [stepMs] apart, from the
 * last one before it. Paused unless [isPlaying], so that only what [act] does is seen.
 */
class Strip(
    val name: String,
    val part: Rect,
    val stepMs: Long = 24,
    val count: Int = 16,
    val columns: Int = 1,
    val width: Int = 1280,
    val height: Int = 820,
    val isDark: Boolean = true,
    val isPlaying: Boolean = false,
    val playsWayOut: Boolean = false,
    val isReduced: Boolean = false,
    val arrange: Stage.() -> Unit = {},
    val act: Stage.() -> Unit,
)

private val Whole = Rect(0f, 0f, 1280f, 820f)
private val Well = Rect(212f, 62f, 1280f, 718f)
private val FooterButtons = Rect(470f, 730f, 810f, 785f)

val Strips = listOf(
    Strip("press-play", FooterButtons, stepMs = 12, columns = 2) { down(639, 753) },
    Strip("release-play", FooterButtons, stepMs = 16, columns = 2, arrange = {
        down(639, 753)
        settle()
    }) { up(639, 753) },
    Strip("press-next", FooterButtons, stepMs = 12, count = 8, columns = 2) { down(713, 753) },
    Strip("toggles", FooterButtons, stepMs = 20, columns = 2) {
        click(504, 753)
    },
    Strip("heart", Rect(190f, 745f, 240f, 795f), stepMs = 20, columns = 8, arrange = {
        app.toggleFavorite(5)
        settle()
    }) { click(216, 770) },
    Strip("switch", Rect(1160f, 90f, 1250f, 130f), stepMs = 20, columns = 4, arrange = {
        openWide(Screen.Equalizer)
    }) { click(1207, 111) },
    Strip("sidebar", Rect(0f, 80f, 220f, 560f), stepMs = 24, count = 14, columns = 7) { click(80, 217) },
    Strip("sidebar-far", Rect(0f, 80f, 220f, 560f), stepMs = 24, count = 14, columns = 7) { click(80, 470) },
    Strip("collapse", Whole, stepMs = 32, count = 9, columns = 3) { app.settings.update { copy(isSidebarCollapsed = true) } },
    Strip("expand", Whole, stepMs = 32, count = 9, columns = 3, arrange = {
        app.settings.update { copy(isSidebarCollapsed = true) }
    }) { app.settings.update { copy(isSidebarCollapsed = false) } },
    Strip("panel-tabs", Rect(960f, 60f, 1280f, 720f), stepMs = 24, count = 12, columns = 6, playsWayOut = true) { click(1100, 92) },
    Strip("panel-tabs-back", Rect(960f, 60f, 1280f, 720f), stepMs = 24, count = 12, columns = 6, playsWayOut = true, arrange = {
        app.showPanel(PanelTab.Lyrics)
    }) { click(1000, 92) },
    Strip("panel-open", Whole, stepMs = 32, count = 9, columns = 3, arrange = { app.togglePanel() }) { app.togglePanel() },
    Strip("panel-close", Whole, stepMs = 32, count = 9, columns = 3) { app.togglePanel() },
    Strip("peer", Whole, stepMs = 24, count = 9, columns = 3) { app.go(Screen.Artists) },
    Strip("deeper", Whole, stepMs = 24, count = 12, columns = 3, arrange = { app.go(Screen.Artists) }) { click(340, 180) },
    Strip("history-back", Whole, stepMs = 24, count = 12, columns = 3, arrange = {
        app.go(Screen.Artists)
        settle()
        click(340, 180)
    }) { app.back() },
    Strip("queue-next", Rect(960f, 60f, 1280f, 720f), stepMs = 24, count = 12, columns = 6) { next() },
    Strip("queue-remove", Rect(960f, 60f, 1280f, 720f), stepMs = 24, count = 12, columns = 6) { app.player.removeFromQueue(setOf(2)) },
    Strip("sort", Whole, stepMs = 24, count = 6, columns = 3) { click(510, 160) },
    Strip("album-open", Well, stepMs = 24, count = 16, columns = 4, arrange = {
        openWide(Screen.Albums)
        settle()
        hover(700, 300)
    }) { click(700, 300) },
    Strip("album-back", Well, stepMs = 24, count = 16, columns = 4, arrange = {
        openWide(Screen.Albums)
        settle()
        click(700, 300)
    }) { app.back() },
    Strip("now-open", Whole, stepMs = 24, count = 16, columns = 4) { click(53, 770) },
    Strip("now-back", Whole, stepMs = 24, count = 16, columns = 4, arrange = { click(53, 770) }) { app.restore() },
    Strip("now-open-round", Whole, stepMs = 24, count = 16, columns = 4, playsWayOut = true) { click(53, 770) },
    Strip("song-next", Rect(0f, 720f, 1280f, 820f), stepMs = 24, count = 12, columns = 2) { next() },
    Strip("song-stage", Whole, stepMs = 24, count = 12, columns = 4, arrange = { app.openNowPlaying() }) { next() },
    Strip("song-stage-round", Whole, stepMs = 24, count = 12, columns = 4, playsWayOut = true, arrange = { app.openNowPlaying() }) { next() },
    Strip("seek", Rect(350f, 780f, 930f, 812f), stepMs = 16, count = 16, columns = 1, isPlaying = true, arrange = { hover(780, 795) }) { click(780, 795) },
    Strip("pause", Rect(350f, 780f, 930f, 812f), stepMs = 16, count = 12, columns = 1, isPlaying = true) { app.togglePlay() },
    Strip("play", Rect(350f, 780f, 930f, 812f), stepMs = 16, count = 14, columns = 1) { app.togglePlay() },
    Strip("preset", Well, stepMs = 24, count = 12, columns = 3, arrange = { openWide(Screen.Equalizer) }) {
        app.player.setEqualizer(app.player.settings.value.equalizer.copy(preampDb = -4f, bandsDb = listOf(-2f, -1f, 0f, 2f, 3f, 4f, 3f, 1f, 0f, -1f)))
    },
    Strip("menu-open", Well, stepMs = 16, count = 12, columns = 4) { click(600, 245, PointerButton.Secondary) },
    Strip("menu-close", Well, stepMs = 16, count = 8, columns = 4, arrange = { click(600, 245, PointerButton.Secondary) }) { app.menus.dismiss() },
    Strip("preset-open", Well, stepMs = 16, count = 12, columns = 4, arrange = { openWide(Screen.Equalizer) }) { click(384, 171) },
    Strip("dialog-open", Whole, stepMs = 16, count = 12, columns = 4) { app.info = library.track(5) },
    Strip("dialog-close", Whole, stepMs = 16, count = 8, columns = 4, arrange = { app.info = library.track(5) }) { app.info = null },
    Strip("sleep", Whole, stepMs = 16, count = 12, columns = 4) { app.openSleepTimer(Rect(1000f, 1500f, 1060f, 1560f)) },
    Strip("notice", Well, stepMs = 16, count = 12, columns = 4) { app.notices.show(Notice("Removed from the playlist", "Undo")) },
    Strip("rows", Rect(212f, 150f, 800f, 420f), stepMs = 16, count = 8, columns = 4, arrange = { click(600, 204) }) {
        hover(600, 286)
        app.table?.select(3, isRange = false, isToggle = false)
    },
    Strip("drag", Well, stepMs = 16, count = 12, columns = 4) {
        pointer(PointerEventType.Press, 600, 245, PointerButton.Primary, isPressed = true)
        for (y in 250..300 step 10) pointer(PointerEventType.Move, 640, y, PointerButton.Primary, isPressed = true)
    },
    Strip("first-run", Whole, stepMs = 24, count = 12, columns = 4) { library.state.value.folders.forEach(library::removeFolder) },
    Strip("clear-queue", Rect(940f, 56f, 1280f, 730f), stepMs = 24, count = 12, columns = 6) { app.player.clearUpcoming() },
    Strip("lyrics-jump", Whole, stepMs = 16, count = 16, columns = 4, playsWayOut = true, arrange = { app.openNowPlaying() }) { app.clock.seekTo(190_000) },
    Strip("reduced-now-open", Whole, stepMs = 24, count = 8, columns = 4, isReduced = true) { click(53, 770) },
    Strip("reduced-now-back", Whole, stepMs = 24, count = 8, columns = 4, isReduced = true, arrange = { app.openNowPlaying() }) { app.restore() },
    Strip("reduced-deeper", Whole, stepMs = 24, count = 8, columns = 4, isReduced = true, arrange = { app.go(Screen.Artists) }) { click(340, 180) },
    Strip("reduced-song", Whole, stepMs = 24, count = 8, columns = 4, isReduced = true) { next() },
    Strip("reduced-dialog", Whole, stepMs = 24, count = 8, columns = 4, isReduced = true) { app.info = library.track(5) },
    Strip("tabs", Rect(960f, 65f, 1265f, 125f), stepMs = 16, columns = 2, arrange = { hover(1000, 300) }) { click(1100, 92) },
)

private fun Stage.down(x: Int, y: Int) {
    hover(x, y)
    pointer(PointerEventType.Press, x, y, PointerButton.Primary, isPressed = true)
}

private fun Stage.up(x: Int, y: Int) = pointer(PointerEventType.Release, x, y, PointerButton.Primary)

private fun Stage.next() {
    app.player.next()
    app.player.togglePlay()
}

/** Without the side panel. */
internal fun Stage.openWide(screen: Screen) {
    app.settings.update { copy(panel = null) }
    app.go(screen)
}

internal fun Strip.film(file: Path, language: Language) = Stage(width, height, isDark, playsWayOut, language = language).use { stage ->
    Motion.isReduced = isReduced
    if (!isPlaying) stage.app.togglePlay()
    stage.settle()
    stage.arrange()
    stage.settle()
    val pictures = ArrayList<Image>()
    pictures += stage.picture()
    stage.act()
    repeat(count - 1) {
        var left = stepMs
        while (left > FRAME_MS) {
            stage.frame(FRAME_MS)
            left -= FRAME_MS
        }
        pictures += stage.picture(left)
    }
    val scale = Stage.SCALE
    val side = part.width * scale
    val high = part.height * scale
    val left = if (language.isRightToLeft) width - part.right else part.left
    val rows = (pictures.size + columns - 1) / columns
    val surface = Surface.makeRasterN32Premul(((side + GAP) * columns).toInt(), ((high + GAP) * rows).toInt())
    surface.canvas.clear(0xFFFF00FF.toInt())
    pictures.forEachIndexed { index, picture ->
        val x = index % columns * (side + GAP)
        val y = index / columns * (high + GAP)
        val from = org.jetbrains.skia.Rect.makeXYWH(left * scale, part.top * scale, side, high)
        surface.canvas.drawImageRect(picture, from, org.jetbrains.skia.Rect.makeXYWH(x, y, side, high))
    }
    Files.write(file, checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)).bytes)
}

private const val FRAME_MS = 8L
private const val GAP = 4
