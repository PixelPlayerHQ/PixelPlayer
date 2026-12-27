package com.pixel.player.data.service.player.visualizer

import androidx.media3.common.C
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Test

class VisualizerTapTest {

    private val samples = FloatArray(16)

    @Test
    fun aClosedTapKeepsNothing() {
        val tap = VisualizerTap()
        val player = tap.newPlayerTap().apply { configure(RATE, 1, C.ENCODING_PCM_16BIT) }

        player.play(value = 1_000)

        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW)).isEqualTo(0)
    }

    @Test
    fun theHeardPositionPicksTheSamples() {
        val tap = VisualizerTap()
        val player = tap.newPlayerTap().apply { configure(RATE, 1, C.ENCODING_PCM_16BIT) }
        tap.open()
        // The output is 300 ms behind: the second buffer is written but not heard.
        player.write(constant(1_000), 0)
        player.write(constant(9_000), 300_000)
        player.onPosition(90_000, NOW - 10_000_000)
        player.onPosition(100_000, NOW)

        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW)).isEqualTo(RATE)
        assertThat(samples[8] * 32_768f).isWithin(0.5f).of(1_000f)

        // The position goes on by the clock between two reports.
        val later = NOW + 220_000_000
        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = later)).isEqualTo(RATE)
        assertThat(samples[15] * 32_768f).isWithin(0.5f).of(9_000f)
    }

    @Test
    fun aCrossfadeShowsTheIncomingSong() {
        val tap = VisualizerTap()
        tap.open()
        val outgoing = tap.newPlayerTap().apply { configure(RATE, 1, C.ENCODING_PCM_16BIT) }
        val incoming = tap.newPlayerTap().apply { configure(RATE, 1, C.ENCODING_PCM_16BIT) }

        outgoing.write(constant(1_000), 0)
        incoming.write(constant(5_000), 0)
        outgoing.onPosition(50_000, NOW - 200_000_000)
        outgoing.onPosition(60_000, NOW - 190_000_000)
        // Loaded, but waiting for its turn.
        incoming.onPosition(0, NOW - 200_000_000)
        incoming.onPosition(0, NOW - 100_000_000)
        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW - 100_000_000)).isEqualTo(RATE)
        assertThat(samples[8] * 32_768f).isWithin(0.5f).of(1_000f)

        outgoing.onPosition(250_000, NOW)
        incoming.onPosition(100_000, NOW)
        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW)).isEqualTo(RATE)
        assertThat(samples[8] * 32_768f).isWithin(0.5f).of(5_000f)
    }

    @Test
    fun aPausedPlayerShowsNothing() {
        val tap = VisualizerTap()
        val player = tap.newPlayerTap().apply { configure(RATE, 1, C.ENCODING_PCM_16BIT) }
        tap.open()
        player.play(value = 1_000)
        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW)).isEqualTo(RATE)

        assertThat(tap.readHeard(samples, leadUs = 0, nowNanos = NOW + 300_000_000)).isEqualTo(0)
    }

    private fun PcmTap.play(value: Int) {
        write(constant(value), 0)
        onPosition(90_000, NOW - 10_000_000)
        onPosition(100_000, NOW)
    }

    /** 300 ms of one value. */
    private fun constant(value: Int): ByteBuffer {
        val frames = RATE * 300 / 1_000
        val buffer = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { buffer.putShort(value.toShort()) }
        buffer.flip()
        return buffer
    }

    private companion object {
        const val RATE = 8_000
        const val NOW = 10_000_000_000L
    }
}
