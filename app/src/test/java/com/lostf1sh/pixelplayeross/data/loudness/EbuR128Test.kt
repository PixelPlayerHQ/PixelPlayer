package com.lostf1sh.pixelplayeross.data.loudness

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class EbuR128Test {

    @Test
    fun `K-weighting at 48 kHz matches the ITU-R BS 1770 table`() {
        val shelf = KWeighting.shelf(48_000)
        assertThat(shelf.b0).isWithin(1e-6).of(1.53512485958697)
        assertThat(shelf.b1).isWithin(1e-6).of(-2.69169618940638)
        assertThat(shelf.b2).isWithin(1e-6).of(1.19839281085285)
        assertThat(shelf.a1).isWithin(1e-6).of(-1.69065929318241)
        assertThat(shelf.a2).isWithin(1e-6).of(0.73248077421585)

        val highPass = KWeighting.highPass(48_000)
        assertThat(highPass.b0).isEqualTo(1.0)
        assertThat(highPass.b1).isEqualTo(-2.0)
        assertThat(highPass.b2).isEqualTo(1.0)
        assertThat(highPass.a1).isWithin(1e-6).of(-1.99004745483398)
        assertThat(highPass.a2).isWithin(1e-6).of(0.99007225036621)
    }

    @Test
    fun `K-weighting at 44_1 kHz keeps the analog response`() {
        val shelf = KWeighting.shelf(44_100)
        val highPass = KWeighting.highPass(44_100)
        // The -0.691 dB loudness offset exists to cancel the filter's gain at 1 kHz.
        assertThat(gainDb(shelf, highPass, 997.0, 44_100)).isWithin(0.02).of(0.691)
        // High shelf: about +4 dB well above the corner.
        assertThat(gainDb(shelf, highPass, 10_000.0, 44_100)).isWithin(0.1).of(4.0)
        // RLB high-pass: deep cut at sub-bass.
        assertThat(gainDb(shelf, highPass, 10.0, 44_100)).isLessThan(-10.0)
        // And the same curve as 48 kHz in the band both rates share.
        assertThat(gainDb(shelf, highPass, 3_000.0, 44_100))
            .isWithin(0.02).of(gainDb(KWeighting.shelf(48_000), KWeighting.highPass(48_000), 3_000.0, 48_000))
    }

    @Test
    fun `stereo 1 kHz sine at -23 dBFS reads -23 LUFS`() {
        for (rate in listOf(44_100, 48_000)) {
            val meter = LoudnessMeter(rate, 2)
            feedSine(meter, rate, channels = 2, amplitudeDbfs = -23.0, seconds = 20.0)
            assertThat(meter.result()!!.integratedLufs).isWithin(0.1).of(-23.0)
        }
    }

    @Test
    fun `relative gate drops a quiet passage`() {
        val meter = LoudnessMeter(48_000, 2)
        feedSine(meter, 48_000, channels = 2, amplitudeDbfs = -23.0, seconds = 10.0)
        // 37 LU below: inside the absolute gate, outside the relative one.
        feedSine(meter, 48_000, channels = 2, amplitudeDbfs = -60.0, seconds = 10.0)
        // Without the relative gate the mean power would read about -26 LUFS.
        assertThat(meter.result()!!.integratedLufs).isWithin(0.1).of(-23.0)
    }

    @Test
    fun `absolute gate drops digital silence`() {
        val meter = LoudnessMeter(48_000, 2)
        // Long enough that the three blocks straddling the tone's end barely move the mean.
        feedSine(meter, 48_000, channels = 2, amplitudeDbfs = -23.0, seconds = 20.0)
        meter.addInterleaved(FloatArray(48_000 * 2 * 20), 48_000 * 20)
        assertThat(meter.result()!!.integratedLufs).isWithin(0.1).of(-23.0)
    }

    @Test
    fun `silence and sub-block input have no loudness`() {
        val silent = LoudnessMeter(48_000, 2)
        silent.addInterleaved(FloatArray(48_000 * 2 * 2), 48_000 * 2)
        assertThat(silent.result()).isNull()

        val tooShort = LoudnessMeter(48_000, 2)
        feedSine(tooShort, 48_000, channels = 2, amplitudeDbfs = -10.0, seconds = 0.3)
        assertThat(tooShort.result()).isNull()
    }

    @Test
    fun `gating math on block powers`() {
        val loud = 10.0.pow((-20.0 + 0.691) / 10.0)
        val quiet = 10.0.pow((-40.0 + 0.691) / 10.0)
        val belowAbsolute = 10.0.pow((-80.0 + 0.691) / 10.0)
        val result = LoudnessMeter.gatedLoudness(doubleArrayOf(loud, loud, quiet, belowAbsolute))!!
        assertThat(result.integratedLufs).isWithin(1e-9).of(-20.0)
        assertThat(result.gatedBlockCount).isEqualTo(2)
    }

    @Test
    fun `album loudness weights tracks by gated blocks`() {
        val equal = LoudnessMeter.combine(
            listOf(LoudnessMeasurement(-14.0, 100), LoudnessMeasurement(-14.0, 300))
        )!!
        assertThat(equal.integratedLufs).isWithin(1e-9).of(-14.0)

        val weighted = LoudnessMeter.combine(
            listOf(LoudnessMeasurement(-10.0, 300), LoudnessMeasurement(-20.0, 100))
        )!!
        val expected = 10 * log10((300 * 10.0.pow(-1.0) + 100 * 10.0.pow(-2.0)) / 400)
        assertThat(weighted.integratedLufs).isWithin(1e-9).of(expected)
    }

    @Test
    fun `replay gain targets -18 LUFS`() {
        assertThat(LoudnessMeasurement(-9.5, 1).replayGainDb).isWithin(1e-6f).of(-8.5f)
        assertThat(LoudnessMeasurement(-23.0, 1).replayGainDb).isWithin(1e-6f).of(5f)
    }

    private fun feedSine(meter: LoudnessMeter, rate: Int, channels: Int, amplitudeDbfs: Double, seconds: Double) {
        val amplitude = 10.0.pow(amplitudeDbfs / 20.0)
        val frames = (rate * seconds).toInt()
        val chunk = 4_096
        val buffer = FloatArray(chunk * channels)
        var written = 0
        while (written < frames) {
            val count = minOf(chunk, frames - written)
            for (i in 0 until count) {
                val sample = (amplitude * sin(2 * PI * 1_000.0 * (written + i) / rate)).toFloat()
                for (c in 0 until channels) buffer[i * channels + c] = sample
            }
            meter.addInterleaved(buffer, count)
            written += count
        }
    }

    private fun gainDb(shelf: Biquad, highPass: Biquad, frequency: Double, rate: Int): Double =
        magnitudeDb(shelf, frequency, rate) + magnitudeDb(highPass, frequency, rate)

    private fun magnitudeDb(f: Biquad, frequency: Double, rate: Int): Double {
        val w = 2 * PI * frequency / rate
        fun mag(c0: Double, c1: Double, c2: Double): Double {
            val re = c0 + c1 * cos(w) + c2 * cos(2 * w)
            val im = -(c1 * sin(w) + c2 * sin(2 * w))
            return sqrt(re * re + im * im)
        }
        return 20 * log10(mag(f.b0, f.b1, f.b2) / mag(1.0, f.a1, f.a2))
    }
}
