package com.pixel.player.data.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ReplayGainTagsTest {

    private fun trackGain(vararg tags: Pair<String, String>): Float? =
        ReplayGainTags.gainDb(tags.associate { (name, value) -> name to arrayOf(value) }, ReplayGainTags.TRACK)

    @Test
    fun `R128 tags count 256 steps per dB from a level 5 dB lower`() {
        assertEquals(0.18f, trackGain("R128_TRACK_GAIN" to "-1234")!!, 0.01f)
        assertEquals(7f, trackGain("R128_TRACK_GAIN" to "+512")!!, 0.001f)
        assertEquals("-1234", ReplayGainTags.formatR128(trackGain("R128_TRACK_GAIN" to "-1234")!!))
    }

    @Test
    fun `ReplayGain values are read with either decimal separator and with or without a unit`() {
        for (text in listOf("-6.54 dB", "-6,54 dB", " -6.54db ", "-6.54", "-6.54 DB")) {
            assertEquals(-6.54f, trackGain("REPLAYGAIN_TRACK_GAIN" to text)!!, 0.001f, text)
        }
    }

    @Test
    fun `a value that cannot be a gain is skipped for the next tag`() {
        assertEquals(
            0.18f,
            trackGain("REPLAYGAIN_TRACK_GAIN" to "-1234.00 dB", "R128_TRACK_GAIN" to "-1234")!!,
            0.01f
        )
        assertEquals(-3f, trackGain("REPLAYGAIN_TRACK_GAIN" to "n/a", "REPLAYGAIN_TRACK_GAIN_DB" to "-3")!!, 0.001f)
        assertNull(trackGain("REPLAYGAIN_TRACK_GAIN" to "NaN"))
        assertNull(trackGain("R128_TRACK_GAIN" to "-6.5 dB"))
        assertNull(trackGain("REPLAYGAIN_ALBUM_GAIN" to "-3 dB"))
    }
}
