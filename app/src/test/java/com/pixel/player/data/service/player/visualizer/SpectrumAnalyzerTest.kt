package com.pixel.player.data.service.player.visualizer

import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.jupiter.api.Test

class SpectrumAnalyzerTest {

    @Test
    fun fftPutsASineIntoItsBin() {
        val fft = Fft(64)
        val real = FloatArray(64) { sin(2 * PI * 5 * it / 64).toFloat() }
        val imaginary = FloatArray(64)

        fft.transform(real, imaginary)

        for (bin in 0 until 32) {
            val expected = if (bin == 5) 32f else 0f
            assertThat(hypot(real[bin], imaginary[bin])).isWithin(1e-3f).of(expected)
        }
    }

    @Test
    fun aToneIsLoudestInTheBandThatContainsIt() {
        for (sampleRate in listOf(44_100, 48_000)) {
            for (hz in listOf(60f, 110f, 440f, 1_000f, 5_000f, 12_000f)) {
                val frame = analyzed(sampleRate, tone(hz, sampleRate))
                val loudest = frame.bands.indices.maxBy { frame.bands[it] }

                // A bass tone is wider than a band, so its neighbour may be as loud.
                val from = SpectrumAnalyzer.bandEdgeHz(loudest, VISUALIZER_BANDS)
                val to = SpectrumAnalyzer.bandEdgeHz(loudest + 1, VISUALIZER_BANDS)
                val slack = 0.75f * sampleRate / SpectrumAnalyzer.WINDOW_SIZE
                assertThat(hz).isAtLeast(from - slack)
                assertThat(hz).isAtMost(to + slack)
            }
        }
    }

    @Test
    fun bandsFarFromAToneStayEmpty() {
        val frame = analyzed(48_000, tone(1_000f, 48_000))

        assertThat(frame.bands[2]).isEqualTo(0f)
        assertThat(frame.bands[VISUALIZER_BANDS - 1]).isEqualTo(0f)
    }

    @Test
    fun quietAndLoudSongsFillTheSameRange() {
        val loud = analyzed(48_000, tone(1_000f, 48_000, amplitude = 0.9f))
        val quiet = analyzed(48_000, tone(1_000f, 48_000, amplitude = 0.05f))

        assertThat(quiet.bands.max()).isWithin(0.05f).of(loud.bands.max())
        assertThat(quiet.level).isWithin(0.05f).of(loud.level)
    }

    @Test
    fun silenceShowsNothing() {
        val frame = analyzed(48_000, FloatArray(SpectrumAnalyzer.WINDOW_SIZE))

        assertThat(frame.bands.max()).isEqualTo(0f)
        assertThat(frame.level).isEqualTo(0f)
        assertThat(frame.beats).isEqualTo(0)
    }

    @Test
    fun everyKickIsOneBeat() {
        val detector = BeatDetector()
        var beats = 0
        // Ten seconds with a decaying kick every half second over a steady bass.
        for (step in 0 until 600) {
            val sinceKick = step % 30
            val bass = 0.05f + if (sinceKick < 12) 0.5f * (1f - sinceKick / 12f) else 0f
            if (detector.detect(bass, STEP) > 0f) beats++
        }

        assertThat(beats).isAtLeast(18)
        assertThat(beats).isAtMost(20)
    }

    @Test
    fun aHeldBassNoteIsNoBeat() {
        val detector = BeatDetector()
        val beats = (0 until 300).count { detector.detect(0.4f, STEP) > 0f }

        assertThat(beats).isEqualTo(0)
    }

    @Test
    fun beatsNeverComeFasterThanThreeASecond() {
        val detector = BeatDetector()
        var beats = 0
        // Ten hits a second for ten seconds.
        for (step in 0 until 600) {
            if (detector.detect(if (step % 6 < 2) 0.6f else 0.02f, STEP) > 0f) beats++
        }

        assertThat(beats).isGreaterThan(0)
        assertThat(beats).isAtMost(30)
    }

    @Test
    fun theReaderGetsTheNewestFrameAndKeepsItUntilTheNext() {
        val exchange = FrameExchange()
        exchange.writable.level = 0.2f
        exchange.publish()
        exchange.writable.level = 0.7f
        exchange.publish()

        assertThat(exchange.latest().level).isEqualTo(0.7f)
        assertThat(exchange.latest().level).isEqualTo(0.7f)

        exchange.writable.level = 0.4f
        exchange.publish()
        assertThat(exchange.latest().level).isEqualTo(0.4f)
    }

    /** What the analyzer shows once the loudness range has settled. */
    private fun analyzed(sampleRate: Int, samples: FloatArray): VisualizerFrame {
        val analyzer = SpectrumAnalyzer()
        val frame = VisualizerFrame()
        repeat(2_000) { analyzer.analyze(samples, sampleRate, STEP, frame) }
        return frame
    }

    private fun tone(hz: Float, sampleRate: Int, amplitude: Float = 0.5f) =
        FloatArray(SpectrumAnalyzer.WINDOW_SIZE) {
            (amplitude * sin(2 * PI * hz * it / sampleRate)).toFloat()
        }

    private companion object {
        const val STEP = 1f / 60
    }
}
