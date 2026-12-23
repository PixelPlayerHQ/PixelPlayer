package com.pixel.player.data.service.player

import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioOutputProvider.OutputConfig
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber
import java.nio.ByteBuffer

/**
 * Keeps less audio queued behind the equalizer while [responsive] is true, so a change is heard
 * soon after it is made. Effects run before the AudioTrack buffer, which normally holds a quarter
 * of a second or more.
 *
 * The buffer keeps its full capacity and only its fill level is limited, so it switches without a
 * gap and playback has its usual reserve again as soon as nobody is editing.
 */
@OptIn(UnstableApi::class)
internal class ResponsiveAudioOutputProvider(
    delegate: AudioOutputProvider,
    private val responsive: StateFlow<Boolean>,
) : ForwardingAudioOutputProvider(delegate) {

    override fun getAudioOutput(config: OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        // Offloaded audio is still encoded and has no effects to wait for.
        if (output !is AudioTrackAudioOutput || output.isOffloadedPlayback) return output
        return ResponsiveAudioOutput(output, output.audioTrack, responsive)
    }
}

/** Used on the playback thread only. */
@OptIn(UnstableApi::class)
private class ResponsiveAudioOutput(
    output: AudioOutput,
    private val track: AudioTrack,
    private val responsive: StateFlow<Boolean>,
) : ForwardingAudioOutput(output) {

    private val fullFrames = track.bufferSizeInFrames
    private val limit = ResponsiveBufferLimit()

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        // Reading the underrun count is a shared memory access; it matters only while short.
        if (limit.update(responsive.value) { track.underrunCount }) {
            val frames = if (limit.isShort) responsiveBufferFrames(track.sampleRate, fullFrames) else fullFrames
            // The platform raises a value that is too small for the output, and returns what it set.
            val applied = track.setBufferSizeInFrames(frames)
            Timber.tag("ResponsiveAudio").d("Buffer limit %d of %d frames", applied, fullFrames)
        }
        return super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
    }
}

/**
 * Whether one track's buffer should be short. A phone that runs dry even once with the short
 * buffer keeps the full one for the rest of the track: a late change is better than a gap.
 */
internal class ResponsiveBufferLimit {
    var isShort = false
        private set
    private var underrunsBefore = 0
    private var ranDry = false

    /** Returns whether [isShort] changed. */
    fun update(responsive: Boolean, underruns: () -> Int): Boolean {
        if (isShort && underruns() > underrunsBefore) ranDry = true
        val wanted = responsive && !ranDry
        if (wanted == isShort) return false
        if (wanted) underrunsBefore = underruns()
        isShort = wanted
        return true
    }
}

/** Frames to keep queued while effects are edited; never more than the track holds anyway. */
internal fun responsiveBufferFrames(sampleRate: Int, fullFrames: Int): Int =
    (sampleRate * RESPONSIVE_BUFFER_MS / 1_000).coerceAtMost(fullFrames)

private const val RESPONSIVE_BUFFER_MS = 100
