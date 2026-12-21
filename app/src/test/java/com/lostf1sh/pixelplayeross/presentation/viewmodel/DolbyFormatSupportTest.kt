package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DolbyFormatSupportTest {
    @Test
    fun dolbyMimeTypesRemainDistinct() {
        assertThat(normalizeMimeType("AUDIO/EAC3-JOC; codecs=ec-3")).isEqualTo("audio/eac3-joc")
        assertThat(normalizeMimeType("audio/eac3")).isEqualTo("audio/eac3")
        assertThat(normalizeMimeType("audio/ac3")).isEqualTo("audio/ac3")
    }

    @Test
    fun ac3OnlyDeviceCannotBeReportedAsSupportingEac3OrJoc() {
        val types = setOf("audio/ac3")
        assertThat(isMimeTypeSupported("audio/ac3", types)).isTrue()
        assertThat(isMimeTypeSupported("audio/eac3", types)).isFalse()
        assertThat(isMimeTypeSupported("audio/eac3-joc", types)).isFalse()
    }

    @Test
    fun eac3DeviceCanPlayJocChannelBasedAudio() {
        val types = setOf("audio/eac3")
        assertThat(isMimeTypeSupported("audio/eac3", types)).isTrue()
        assertThat(isMimeTypeSupported("audio/eac3-joc", types)).isTrue()
        assertThat(isMimeTypeSupported("audio/ac3", types)).isFalse()
    }

    @Test
    fun jocAdvertisementDoesNotInventOtherDecoderTypes() {
        val types = setOf("audio/eac3-joc")
        assertThat(isMimeTypeSupported("audio/eac3-joc", types)).isTrue()
        assertThat(isMimeTypeSupported("audio/eac3", types)).isFalse()
        assertThat(isMimeTypeSupported("audio/ac3", types)).isFalse()
    }

    @Test
    fun deviceWithoutDolbyDecodersReportsAllThreeAsUnsupported() {
        for (mime in listOf("audio/ac3", "audio/eac3", "audio/eac3-joc")) {
            assertThat(isMimeTypeSupported(mime, setOf("audio/mp4a-latm", "audio/flac"))).isFalse()
        }
    }
}
