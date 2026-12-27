package com.pixel.player.data.service.player.visualizer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Hands the visualizer the PCM that the players send to the output. Closed, which is nearly
 * always, it costs the audio thread one volatile read per buffer and holds no memory.
 *
 * During a crossfade both players write, each into a ring of its own. The visualizer follows the
 * one that started last, the incoming song, as the session does.
 */
class VisualizerTap internal constructor() {
    private val taps = CopyOnWriteArrayList<PcmTap>()
    private var isOpen = false

    /** The tap of a new player's sink. The sink releases it. */
    internal fun newPlayerTap(): PcmTap = synchronized(this) {
        PcmTap(onRelease = { taps.remove(it) }).also {
            if (isOpen) it.open()
            taps += it
        }
    }

    internal fun open() = synchronized(this) {
        isOpen = true
        for (tap in taps) tap.open()
    }

    internal fun close() = synchronized(this) {
        isOpen = false
        for (tap in taps) tap.close()
    }

    /**
     * Fills [out] with the samples around what is heard [leadUs] from now and returns their
     * sample rate, or 0 while nothing plays. For one reading thread at a time.
     */
    internal fun readHeard(out: FloatArray, leadUs: Long, nowNanos: Long = System.nanoTime()): Int {
        var playing: PcmTap? = null
        for (tap in taps) {
            if (tap.isAdvancing(nowNanos) && (playing == null || tap.advancingSinceNanos > playing.advancingSinceNanos)) {
                playing = tap
            }
        }
        return playing?.readHeard(out, leadUs, nowNanos) ?: 0
    }
}

/** One player's end of [VisualizerTap]. All but the reading functions run on its playback thread. */
@OptIn(UnstableApi::class)
class PcmTap internal constructor(private val onRelease: (PcmTap) -> Unit) {
    /** Null while no visualizer is on screen. Allocated by whoever opens the tap. */
    @Volatile
    private var ring: PcmRing? = null

    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = C.ENCODING_INVALID

    private var lastPositionUs = AudioSink.CURRENT_POSITION_NOT_SET

    /** Presentation time of the sample that is heard, minus the clock at that moment. */
    @Volatile
    private var heardOffsetUs = 0L

    @Volatile
    private var lastAdvanceNanos = 0L

    @Volatile
    private var hasAdvanced = false

    @Volatile
    internal var advancingSinceNanos = 0L
        private set

    internal fun open() {
        hasAdvanced = false
        ring = PcmRing()
    }

    internal fun close() {
        ring = null
    }

    /** [encoding] is [C.ENCODING_INVALID] for encoded audio, which cannot be shown. */
    fun configure(sampleRate: Int, channelCount: Int, encoding: Int) {
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        this.encoding = encoding
    }

    /** Copies a buffer on its way to the output. It is left as it was. */
    fun write(buffer: ByteBuffer, presentationTimeUs: Long) {
        val ring = ring ?: return
        ring.write(buffer, presentationTimeUs, sampleRate, channelCount, encoding)
    }

    /**
     * Passes on the sink's position. It is what comes out of the speaker, on the clock of the
     * buffers' times, so it already contains the latency of the output.
     */
    fun onPosition(positionUs: Long, nowNanos: Long = System.nanoTime()) {
        if (ring == null || positionUs == AudioSink.CURRENT_POSITION_NOT_SET) return
        val isMoving = lastPositionUs != AudioSink.CURRENT_POSITION_NOT_SET && positionUs > lastPositionUs
        lastPositionUs = positionUs
        if (!isMoving) return
        heardOffsetUs = positionUs - nowNanos / 1_000
        if (!isAdvancing(nowNanos)) advancingSinceNanos = nowNanos
        lastAdvanceNanos = nowNanos
        hasAdvanced = true
    }

    fun flush() {
        lastPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        hasAdvanced = false
        ring?.flush()
    }

    fun release() {
        ring = null
        onRelease(this)
    }

    internal fun isAdvancing(nowNanos: Long): Boolean =
        hasAdvanced && nowNanos - lastAdvanceNanos < STANDSTILL_NANOS

    internal fun readHeard(out: FloatArray, leadUs: Long, nowNanos: Long): Int =
        ring?.read(heardOffsetUs + nowNanos / 1_000 + leadUs, out) ?: 0

    private companion object {
        /** The sink reports its position every few milliseconds while it plays. */
        const val STANDSTILL_NANOS = 250_000_000L
    }
}
