package com.lostf1sh.pixelplayeross.data.service

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SleepTimerFormatTest {

    @Test
    fun `clock rounds partial seconds up so zero only shows when done`() {
        assertThat(SleepTimerFormat.clock(0L)).isEqualTo("0:00")
        assertThat(SleepTimerFormat.clock(1L)).isEqualTo("0:01")
        assertThat(SleepTimerFormat.clock(59_001L)).isEqualTo("1:00")
        assertThat(SleepTimerFormat.clock(-5L)).isEqualTo("0:00")
    }

    @Test
    fun `clock adds hours from one hour up`() {
        assertThat(SleepTimerFormat.clock(59 * 60_000L + 59_000L)).isEqualTo("59:59")
        assertThat(SleepTimerFormat.clock(90 * 60_000L)).isEqualTo("1:30:00")
    }

    @Test
    fun `minutes left keeps the last minute at one`() {
        assertThat(SleepTimerFormat.minutesLeft(1L)).isEqualTo(1)
        assertThat(SleepTimerFormat.minutesLeft(60_000L)).isEqualTo(1)
        assertThat(SleepTimerFormat.minutesLeft(60_001L)).isEqualTo(2)
        assertThat(SleepTimerFormat.minutesLeft(0L)).isEqualTo(0)
    }
}
