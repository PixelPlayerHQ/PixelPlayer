package com.pixel.player.desktop.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.components.Notice
import com.pixel.player.desktop.ui.components.Tooltips
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/** Every frame that the window draws costs memory for a second, so whatever moves has to come to rest. */
class MotionTest {

    private class Step(val name: String, val act: Stage.() -> Unit)

    private val steps = listOf(
        Step("point at play") { rest(639, 753) },
        Step("hold play") { pointer(PointerEventType.Press, 639, 753, PointerButton.Primary, isPressed = true) },
        Step("let play go outside") {
            pointer(PointerEventType.Move, 639, 600, PointerButton.Primary, isPressed = true)
            pointer(PointerEventType.Release, 639, 600, PointerButton.Primary)
        },
        Step("shuffle") { click(504, 753) },
        Step("repeat") { click(775, 753) },
        Step("heart") { click(216, 770) },
        Step("heart again") { click(216, 770) },
        Step("next song") {
            app.player.next()
            app.player.togglePlay()
        },
        Step("song before") {
            app.player.previous()
            app.player.togglePlay()
        },
        Step("seek") { click(700, 795) },
        Step("back to the start from outside") { app.player.seekTo(0) },
        Step("play and pause") {
            app.togglePlay()
            frame(60)
            app.togglePlay()
        },
        Step("volume") { app.player.setVolume(0.2f) },
        Step("lyrics in the panel") { click(1100, 92) },
        Step("close the panel") { press(Key.J, isMeta = true) },
        Step("open the panel") { press(Key.J, isMeta = true) },
        Step("albums") { app.go(Screen.Albums) },
        Step("point at an album") { rest(400, 300) },
        Step("an album") { click(400, 300) },
        Step("back") { app.back() },
        Step("equalizer") { app.go(Screen.Equalizer) },
        Step("a preset") { app.player.setEqualizer(app.player.settings.value.equalizer.copy(bandsDb = List(10) { it - 5f })) },
        Step("switch it off") { app.player.setEqualizer(app.player.settings.value.equalizer.copy(isEnabled = false)) },
        Step("songs") { app.go(Screen.Songs) },
        Step("sort") { click(510, 160) },
        Step("select") { click(600, 286) },
        Step("drag") {
            pointer(PointerEventType.Press, 600, 245, PointerButton.Primary, isPressed = true)
            pointer(PointerEventType.Move, 640, 290, PointerButton.Primary, isPressed = true)
        },
        Step("cancel the drag") {
            press(Key.Escape)
            pointer(PointerEventType.Release, 640, 290, PointerButton.Primary)
        },
        Step("menu") { click(600, 245, PointerButton.Secondary) },
        Step("close the menu") { press(Key.Escape) },
        Step("song info") { app.info = library.track(5) },
        Step("close the song info") { app.info = null },
        Step("new playlist") { app.playlists.startNew() },
        Step("close that") { app.playlists.dismiss() },
        Step("sleep timer") { app.openSleepTimer(Rect(1000f, 1500f, 1060f, 1560f)) },
        Step("close the sleep timer") { app.closeSleepTimer() },
        Step("notice") { app.notices.show(Notice("Something happened", "Undo")) },
        Step("close the notice") { app.notices.dismiss() },
        Step("collapse the sidebar") { app.settings.update { copy(isSidebarCollapsed = true) } },
        Step("expand the sidebar") { app.settings.update { copy(isSidebarCollapsed = false) } },
        Step("search") { app.search("the") },
        Step("no results") { app.search("nothing like this") },
        Step("end the search") { app.search("") },
        Step("clear the queue") { player.clearUpcoming() },
        Step("now playing") { app.openNowPlaying() },
        Step("leave it") { app.restore() },
        Step("mini player") { app.openMini() },
        Step("main window") { app.restore() },
        Step("first run") { library.state.value.folders.forEach(library::removeFolder) },
    )

    @AfterEach
    fun fullMotion() {
        Motion.isReduced = false
    }

    @Test
    fun `a second after anything happened the window draws nothing`() = everythingRests()

    @Test
    fun `the same with reduced motion`() {
        Motion.isReduced = true
        everythingRests()
    }

    private fun everythingRests() = Stage(1280, 820, isDark = true).use { stage ->
        stage.settle()
        // Proves that the check below can fail. With reduced motion the wave stands still and the clock only ticks for the time.
        if (!Motion.isReduced) assertWithMessage("rests while a song plays").that(stage.rests()).isFalse()
        stage.app.togglePlay()
        for (step in steps) {
            step.act(stage)
            repeat(1_000 / FRAME_MS) { stage.frame(FRAME_MS.toLong()) }
            assertWithMessage("rests after: ${step.name}").that(stage.rests()).isTrue()
        }
    }

    /** Keeps the pointer there until its tooltip shows, which waits in real time. */
    private fun Stage.rest(x: Int, y: Int) {
        hover(x, y)
        frame()
        Thread.sleep(Tooltips.DELAY_MS + 100)
    }

    /** For a little real time, as the clock of a song waits between its frames. */
    @OptIn(InternalComposeUiApi::class)
    private fun Stage.rests() = (1..5).all {
        Thread.sleep(8)
        !scene.hasInvalidations()
    }

    private companion object {
        const val FRAME_MS = 50
    }
}
