package com.pixel.player.desktop.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.player.SleepTimer
import com.pixel.player.desktop.preview.Stage
import org.junit.jupiter.api.Test

/** The popover in the middle of a window: 326 wide, its first row of choices 136 below its top. */
class SleepPopoverTest {

    private fun stage(test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.app.openNowPlaying()
        it.settle()
        it.app.openSleepTimer(Rect(1800f, 1200f, 1800f, 1200f))
        it.settle()
        it.test()
    }

    /** The button to start ends 21 above the lower edge, which is 7 above the anchor at (900, 600). */
    private fun Stage.start() = click(820, 552)
    private val Stage.minutesLeft get() = ((player.state.value.sleepTimer as SleepTimer.At).timeMs - System.currentTimeMillis()) / 60_000.0

    @Test
    fun `choosing is not starting`() = stage {
        click(773, 412)
        assertThat(player.state.value.sleepTimer).isNull()
        start()
        assertThat(minutesLeft).isWithin(0.1).of(45.0)
        assertThat(app.sleepAnchor).isNull()
    }

    @Test
    fun `a duration of one's own takes whole minutes up to twelve hours`() = stage {
        click(700, 500)
        settle()
        start()
        assertThat(player.state.value.sleepTimer).isNull()
        app.editor!!.text.setTextAndPlaceCursorAtEnd("900")
        settle()
        start()
        assertThat(player.state.value.sleepTimer).isNull()
        press(Key.Backspace)
        press(Key.Enter)
        assertThat(minutesLeft).isWithin(0.1).of(90.0)
    }

    @Test
    fun `Escape and a press outside leave the music alone`() = stage {
        press(Key.Spacebar)
        press(Key.Escape)
        assertThat(app.sleepAnchor).isNull()
        assertThat(app.mode).isEqualTo(WindowMode.NowPlaying)
        app.openSleepTimer(Rect(1800f, 1200f, 1800f, 1200f))
        settle()
        click(200, 760)
        assertThat(app.sleepAnchor).isNull()
        assertThat(player.state.value.isPlaying).isTrue()
    }
}
