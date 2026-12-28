package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AudioQualityInfoTest {

    private fun info(
        mimeType: String? = null,
        bitrate: Int? = null,
        sampleRate: Int? = null,
        bitDepth: Int? = null,
        isCueTrack: Boolean = false
    ) = AudioQualityInfo(
        mimeType = mimeType,
        bitrate = bitrate,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        channelCount = null,
        filePath = null,
        isCueTrack = isCueTrack
    )

    @Test
    fun `24-bit 96 kHz FLAC is hi-res lossless with a compact depth and rate label`() {
        val flac = info("audio/flac", bitrate = 3_100_000, sampleRate = 96_000, bitDepth = 24)

        assertThat(flac.tier).isEqualTo(AudioQualityTier.HI_RES_LOSSLESS)
        assertThat(flac.chipLabel()).isEqualTo("FLAC 24/96")
    }

    @Test
    fun `CD quality FLAC is lossless, not hi-res`() {
        val flac = info("audio/flac", sampleRate = 44_100, bitDepth = 16)

        assertThat(flac.tier).isEqualTo(AudioQualityTier.LOSSLESS)
        assertThat(flac.chipLabel()).isEqualTo("FLAC 16/44.1")
    }

    @Test
    fun `a CUE track keeps its codec label and says CUE`() {
        val flac = info(
            "audio/flac",
            sampleRate = 96_000,
            bitDepth = 24,
            isCueTrack = true
        )

        assertThat(flac.codecLabel).isEqualTo("FLAC CUE")
        assertThat(flac.tier).isEqualTo(AudioQualityTier.HI_RES_LOSSLESS)
        assertThat(flac.chipLabel()).isEqualTo("FLAC CUE 24/96")
    }

    @Test
    fun `a sample rate above 48 kHz makes lossless hi-res even without a known bit depth`() {
        assertThat(info("audio/alac", sampleRate = 88_200).tier)
            .isEqualTo(AudioQualityTier.HI_RES_LOSSLESS)
    }

    @Test
    fun `lossless without a bit depth falls back to bitrate and rate parts`() {
        assertThat(info("audio/flac", bitrate = 900_000, sampleRate = 44_100).chipLabel())
            .isEqualTo("FLAC · 900 kbps · 44.1 kHz")
    }

    @Test
    fun `decoder AAC stream type is labelled AAC and is lossy`() {
        val aac = info("audio/mp4a-latm", bitrate = 256_000, sampleRate = 44_100)

        assertThat(aac.codecLabel).isEqualTo("AAC")
        assertThat(aac.tier).isEqualTo(AudioQualityTier.LOSSY)
        assertThat(aac.chipLabel()).isEqualTo("AAC · 256 kbps · 44.1 kHz")
    }

    @Test
    fun `a high bit depth does not make a lossy codec hi-res`() {
        assertThat(info("audio/mpeg", sampleRate = 96_000, bitDepth = 24).tier)
            .isEqualTo(AudioQualityTier.LOSSY)
    }

    @Test
    fun `decoded PCM counts as lossless`() {
        assertThat(info("audio/raw", sampleRate = 48_000, bitDepth = 16).tier)
            .isEqualTo(AudioQualityTier.LOSSLESS)
    }

    @Test
    fun `unknown stream has no tier and no label`() {
        val unknown = info()

        assertThat(unknown.tier).isEqualTo(AudioQualityTier.UNKNOWN)
        assertThat(unknown.chipLabel()).isNull()
    }

    @Test
    fun `whole kilohertz rates drop the decimal`() {
        assertThat(AudioQualityInfo.formatSampleRate(48_000)).isEqualTo("48 kHz")
        assertThat(AudioQualityInfo.formatSampleRate(22_050)).isEqualTo("22.1 kHz")
    }

    @Test
    fun `quality is complete once everything the chip shows is known`() {
        assertThat(info("audio/flac").isComplete).isFalse()
        assertThat(info("audio/flac", bitrate = 1_026_000, sampleRate = 44_100).isComplete).isFalse()
        assertThat(info("audio/flac", sampleRate = 44_100, bitDepth = 16).isComplete).isTrue()
        assertThat(info("audio/mpeg", sampleRate = 44_100).isComplete).isFalse()
        assertThat(info("audio/mpeg", bitrate = 320_000, sampleRate = 44_100).isComplete).isTrue()
        assertThat(info(bitrate = 320_000, sampleRate = 44_100).isComplete).isFalse()
    }

    @Test
    fun `parts that two songs share are equal`() {
        val first = info("audio/mpeg", bitrate = 320_000, sampleRate = 44_100).chipParts
        val second = info("audio/mpeg", bitrate = 256_000, sampleRate = 44_100).chipParts

        assertThat(second.codec).isEqualTo(first.codec)
        assertThat(second.rate).isEqualTo(first.rate)
        assertThat(second.detail).isNotEqualTo(first.detail)
    }

    @Test
    fun `a label never starts with a separator when parts are missing`() {
        assertThat(info(bitrate = 320_000, sampleRate = 44_100).chipLabel()).isEqualTo("320 kbps · 44.1 kHz")
        assertThat(info(sampleRate = 44_100).chipLabel()).isEqualTo("44.1 kHz")
        assertThat(info("audio/mpeg", sampleRate = 44_100).chipLabel()).isEqualTo("MP3 · 44.1 kHz")
        assertThat(info().chipLabel()).isNull()
    }
}
