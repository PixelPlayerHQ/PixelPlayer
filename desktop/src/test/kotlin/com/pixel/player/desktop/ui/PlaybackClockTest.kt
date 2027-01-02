package com.pixel.player.desktop.ui

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.LinuxHost
import com.pixel.player.desktop.preview.Stage
import org.junit.jupiter.api.Test

/** What the seek bar shows after the song jumped. */
class PlaybackClockTest {

    private fun stage(test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.app.togglePlay()
        it.settle()
        it.test()
    }

    @Test
    fun `without a window server the wave lies still when nobody does anything, until somebody does`() = stage {
        Host.current = LinuxHost
        app.togglePlay()
        val moving = List(6) { waveAfter(100) }
        assertThat(moving.toSet().size).isGreaterThan(3)
        repeat(10) { waveAfter(1000) }
        val still = app.clock.wave
        Thread.sleep(300)
        assertThat(waveAfter(1000)).isEqualTo(still)
        app.clock.attend()
        Thread.sleep(300)
        repeat(6) { waveAfter(100) }
        assertThat(app.clock.wave).isNotEqualTo(still)
    }

    /** The clock waits in real time between two frames, whose own time is made up. */
    private fun Stage.waveAfter(ms: Long): Float {
        Thread.sleep(20)
        frame(ms)
        return app.clock.wave
    }

    private fun Stage.shown(frames: Int = 16) = List(frames) {
        frame()
        app.clock.positionMs
    }

    @Test
    fun `a seek goes there from where the thumb was`() = stage {
        val from = app.clock.positionMs
        app.clock.seekTo(from + 60_000)
        val shown = shown()
        assertThat(shown).isInOrder()
        assertThat(shown.first()).isLessThan(from + 30_000)
        assertThat(shown.last()).isEqualTo(from + 60_000)
    }

    @Test
    fun `so does a jump that something else made`() = stage {
        val from = app.clock.positionMs
        player.seekTo(0)
        val shown = shown()
        assertThat(shown.first()).isGreaterThan(from / 2)
        assertThat(shown.last()).isEqualTo(0)
    }

    @Test
    fun `another song starts at its start`() = stage {
        player.next()
        player.togglePlay()
        assertThat(shown().toSet()).containsExactly(0L)
    }
}
