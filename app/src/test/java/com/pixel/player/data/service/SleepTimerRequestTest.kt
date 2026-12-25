package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SleepTimerRequestTest {

    private val now = 1_800_000_000_000L

    @Test
    fun `only music started soon after the tap gets the timer`() {
        val request = SleepTimerRequest.of(minutes = 45, nowMillis = now)

        assertThat(request.isValid(now + 10 * 60_000L)).isTrue()
        assertThat(request.isValid(now + 31 * 60_000L)).isFalse()
        // The clock was set back.
        assertThat(request.isValid(now - 24 * 60 * 60_000L)).isFalse()
    }

    @Test
    fun `a new timer replaces one that counts while the music is paused`() {
        val running = SleepTimerSession.Timer.Duration(endsAtMillis = now + 60_000L, totalMillis = 1_800_000L)

        assertThat(SleepTimerRequest.isNeeded(isMusicOn = false, runningTimer = running)).isFalse()
        assertThat(SleepTimerRequest.isNeeded(isMusicOn = false, runningTimer = null)).isTrue()
        assertThat(SleepTimerRequest.isNeeded(isMusicOn = true, runningTimer = null)).isFalse()
    }
}
