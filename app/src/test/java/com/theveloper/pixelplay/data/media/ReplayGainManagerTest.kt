package com.theveloper.pixelplay.data.media

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ReplayGainManagerTest {

    private val manager = ReplayGainManager()

    @Test
    fun parseGainTagValue_convertsOpusR128Q78FixedPointWithoutMuting() {
        // -1536 in Q7.8 = -6.0 dB relative to -23 LUFS -> -1.0 dB relative to ReplayGain -18 LUFS.
        val trackGainDb = manager.parseGainTagValue("R128_TRACK_GAIN", "-1536")
        val albumGainDb = manager.parseGainTagValue("R128_ALBUM_GAIN", "-2048")

        assertThat(trackGainDb).isWithin(0.01f).of(-1.0f)
        assertThat(albumGainDb).isWithin(0.01f).of(-3.0f)

        val volume = manager.gainDbToVolume(trackGainDb!!)
        assertThat(volume).isGreaterThan(0.8f)
        assertThat(volume).isLessThan(1.0f)
    }

    @Test
    fun parseGainTagValue_parsesStandardReplayGainDbStrings() {
        assertThat(manager.parseGainTagValue("REPLAYGAIN_TRACK_GAIN", "-6.54 dB"))
            .isWithin(0.001f).of(-6.54f)
        assertThat(manager.parseGainTagValue("REPLAYGAIN_ALBUM_GAIN", "+2.25 dB"))
            .isWithin(0.001f).of(2.25f)
    }

    @Test
    fun gainDbToVolume_guardsNonFiniteValues() {
        assertThat(manager.gainDbToVolume(Float.NaN)).isEqualTo(1f)
        assertThat(manager.gainDbToVolume(Float.NEGATIVE_INFINITY)).isEqualTo(1f)
    }
}
