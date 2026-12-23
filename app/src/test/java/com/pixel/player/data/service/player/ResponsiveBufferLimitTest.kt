package com.pixel.player.data.service.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ResponsiveBufferLimitTest {

    @Test
    fun `the buffer is short only while effects are edited`() {
        val limit = ResponsiveBufferLimit()
        assertThat(limit.update(responsive = false) { 0 }).isFalse()
        assertThat(limit.update(responsive = true) { 0 }).isTrue()
        assertThat(limit.isShort).isTrue()
        assertThat(limit.update(responsive = true) { 0 }).isFalse()
        assertThat(limit.update(responsive = false) { 0 }).isTrue()
        assertThat(limit.isShort).isFalse()
    }

    @Test
    fun `running dry once keeps the full buffer for the rest of the track`() {
        val limit = ResponsiveBufferLimit()
        limit.update(responsive = true) { 2 }
        assertThat(limit.update(responsive = true) { 3 }).isTrue()
        assertThat(limit.isShort).isFalse()

        limit.update(responsive = false) { 3 }
        assertThat(limit.update(responsive = true) { 3 }).isFalse()
        assertThat(limit.isShort).isFalse()
    }

    @Test
    fun `underruns from before the buffer was shortened do not count`() {
        val limit = ResponsiveBufferLimit()
        limit.update(responsive = false) { 5 }
        assertThat(limit.update(responsive = true) { 5 }).isTrue()
        assertThat(limit.update(responsive = true) { 5 }).isFalse()
        assertThat(limit.isShort).isTrue()
    }

    @Test
    fun `the short buffer holds a tenth of a second and never more than the track`() {
        assertThat(responsiveBufferFrames(sampleRate = 44_100, fullFrames = 17_680)).isEqualTo(4_410)
        assertThat(responsiveBufferFrames(sampleRate = 192_000, fullFrames = 76_800)).isEqualTo(19_200)
        assertThat(responsiveBufferFrames(sampleRate = 48_000, fullFrames = 2_000)).isEqualTo(2_000)
    }
}
