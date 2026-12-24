package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.radio.RadioStationMedia
import org.junit.jupiter.api.Test

class PlaybackSpeedPolicyTest {

    @Test
    fun `a live station plays at 1x whatever speed was chosen, and a song's own speed is only its own`() {
        val station = RadioStationMedia.mediaId("960e57c5")

        assertThat(playbackSpeedFor(station, songOverride = null, defaultSpeed = 1.25f)).isEqualTo(1f)
        assertThat(playbackSpeedFor(station, songOverride = station to 1.5f, defaultSpeed = 1.25f)).isEqualTo(1f)
        assertThat(playbackSpeedFor("7", songOverride = "7" to 1.5f, defaultSpeed = 1.25f)).isEqualTo(1.5f)
        assertThat(playbackSpeedFor("8", songOverride = "7" to 1.5f, defaultSpeed = 1.25f)).isEqualTo(1.25f)
    }
}
