package com.pixel.player.data.resume

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.LongAudioResumeMode
import com.pixel.player.data.preferences.LongAudioResumeSettings
import org.junit.jupiter.api.Test

class LongAudioResumeTest {

    private val settings = LongAudioResumeSettings(mode = LongAudioResumeMode.AUTOMATIC)

    @Test
    fun `the place in a 20 minute song is kept from 30 s until 30 s before its end`() {
        val durationMs = 20 * 60_000L

        assertThat(LongAudioResume.updateFor(29_999, durationMs)).isEqualTo(PositionUpdate.KEEP)
        assertThat(LongAudioResume.updateFor(30_000, durationMs)).isEqualTo(PositionUpdate.STORE)
        assertThat(LongAudioResume.updateFor(durationMs - 30_000, durationMs)).isEqualTo(PositionUpdate.STORE)
        assertThat(LongAudioResume.updateFor(durationMs - 29_999, durationMs)).isEqualTo(PositionUpdate.FORGET)
    }

    @Test
    fun `a song of several hours counts as finished when 2 percent are left`() {
        val durationMs = 10 * 3_600_000L

        assertThat(LongAudioResume.updateFor(durationMs - 720_000, durationMs)).isEqualTo(PositionUpdate.STORE)
        assertThat(LongAudioResume.updateFor(durationMs - 719_999, durationMs)).isEqualTo(PositionUpdate.FORGET)
    }

    @Test
    fun `resuming goes back by the rewind but not before the start`() {
        val stored = LongAudioPosition("1", 40_000, HOUR)

        assertThat(LongAudioResume.resumePositionMs(stored, HOUR, settings)).isEqualTo(35_000)
        assertThat(LongAudioResume.resumePositionMs(stored, HOUR, settings.copy(rewindSeconds = 0))).isEqualTo(40_000)
        assertThat(LongAudioResume.resumePositionMs(stored.copy(positionMs = 30_000), HOUR, settings.copy(rewindSeconds = 30)))
            .isEqualTo(0)
    }

    @Test
    fun `nothing is resumed when it is off, the song is short or another file got its id`() {
        val stored = LongAudioPosition("1", 600_000, HOUR)

        assertThat(LongAudioResume.resumePositionMs(null, HOUR, settings)).isNull()
        assertThat(LongAudioResume.resumePositionMs(stored, HOUR, LongAudioResumeSettings())).isNull()
        assertThat(LongAudioResume.resumePositionMs(stored, HOUR, settings.copy(minMinutes = 70))).isNull()
        assertThat(LongAudioResume.resumePositionMs(stored, HOUR, settings.copy(minMinutes = 60))).isNotNull()
        assertThat(LongAudioResume.resumePositionMs(stored, HOUR + 60_000, settings)).isNull()
    }

    @Test
    fun `unknown stored settings fall back to the defaults`() {
        assertThat(LongAudioResumeMode.fromStorageKey("sometimes")).isEqualTo(LongAudioResumeMode.OFF)
        assertThat(LongAudioResumeSettings.sanitizeMinMinutes(25)).isEqualTo(20)
        assertThat(LongAudioResumeSettings.sanitizeMinMinutes(190)).isEqualTo(20)
        assertThat(LongAudioResumeSettings.sanitizeRewindSeconds(7)).isEqualTo(5)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
