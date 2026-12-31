package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor

/** Silence up to this long is part of the music; longer silence is cut down to it. */
private const val KEPT_SILENCE_US = 1_000_000L

/** About -54 dBFS: below quiet passages and fades, above dither and encoder noise. */
private const val SILENCE_LEVEL: Short = 64

/**
 * Media3 1.10.1 sizes its silence buffer in frames but fills it with bytes, so in 16-bit stereo
 * the time it is given lasts only a quarter as long.
 */
private const val STEREO_BYTES_PER_FRAME = 4

/**
 * Silence skipping for songs. Media3's defaults are made for speech: they cut everything below
 * -30 dBFS, in stereo from 25 ms on, which chops up the gaps between beats.
 */
@OptIn(UnstableApi::class)
internal fun musicSilenceSkippingProcessor() = SilenceSkippingAudioProcessor(
    /* minimumSilenceDurationUs = */ KEPT_SILENCE_US * STEREO_BYTES_PER_FRAME,
    /* silenceRetentionRatio = */ 0f,
    /* maxSilenceToKeepDurationUs = */ KEPT_SILENCE_US * STEREO_BYTES_PER_FRAME,
    /* minVolumeToKeepPercentageWhenMuting = */ 0,
    /* silenceThresholdLevel = */ SILENCE_LEVEL
)

/** Media3's default chain with [musicSilenceSkippingProcessor], after [processors]. */
@OptIn(UnstableApi::class)
internal fun musicAudioProcessorChain(vararg processors: AudioProcessor) =
    DefaultAudioSink.DefaultAudioProcessorChain(
        arrayOf(*processors),
        musicSilenceSkippingProcessor(),
        SonicAudioProcessor()
    )
