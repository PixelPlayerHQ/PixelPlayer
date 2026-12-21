package com.lostf1sh.pixelplayeross.data.equalizer

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class EqualizerNativeDspTest {

    @Test
    fun nativeNeonDspMatchesKotlinReferenceWithinFloatingPointToleranceAndAcceleratesThroughput() {
        assertThat(EqualizerNativeDsp.isAvailable).isTrue()

        val settings = AudioEffectsSettings(
            equalizerEnabled = true,
            bandLevelsDb = listOf(6, 4, 2, -1, 0, 2, 4, 5, 3, 2),
            bassBoostEnabled = true,
            bassBoostStrength = 600,
            virtualizerEnabled = true,
            virtualizerStrength = 400,
            loudnessEnabled = true,
            loudnessGainMb = 300,
            parametricEq = ParametricEq(
                enabled = true,
                preampDb = -2.0,
                filters = listOf(
                    ParametricFilter(ParametricFilterType.PEAKING, 120.0, 3.5, 1.8),
                    ParametricFilter(ParametricFilterType.HIGH_SHELF, 8_000.0, 2.5, 0.71)
                )
            )
        )

        val frames = 2048
        val inputPcm = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            val l = (sin(2.0 * Math.PI * 440.0 * f / 48_000.0) * 0.45 +
                sin(2.0 * Math.PI * 100.0 * f / 48_000.0) * 0.35)
            val r = (sin(2.0 * Math.PI * 1_000.0 * f / 48_000.0) * 0.45 +
                sin(2.0 * Math.PI * 8_000.0 * f / 48_000.0) * 0.30)
            inputPcm.putShort((l * 32767.0).roundToInt().toShort())
            inputPcm.putShort((r * 32767.0).roundToInt().toShort())
        }
        inputPcm.flip()

        // 1) Double-buffer biquad parity test (nativeRunFiltersStereo vs Kotlin).
        val kotlinDsp = EqualizerDsp().apply {
            useNativeBackend = false
            configure(48_000, 2)
            update(settings)
            reset()
        }
        val nativeDsp = EqualizerDsp().apply {
            useNativeBackend = true
            configure(48_000, 2)
            update(settings)
            reset()
        }

        val samplesKotlin = DoubleArray(frames * 2)
        val samplesNative = DoubleArray(frames * 2)
        for (i in 0 until frames * 2) {
            val v = inputPcm.getShort(i * 2) / 32_768.0
            samplesKotlin[i] = v
            samplesNative[i] = v
        }
        kotlinDsp.process(samplesKotlin, frames)
        nativeDsp.process(samplesNative, frames)

        var maxDoubleDiff = 0.0
        for (i in samplesKotlin.indices) {
            maxDoubleDiff = maxOf(maxDoubleDiff, abs(samplesKotlin[i] - samplesNative[i]))
        }
        // FMA (vfmaq_f64) has single-rounding vs two-rounding scalar multiply-add -> tolerance < 1e-12.
        assertThat(maxDoubleDiff).isLessThan(1e-12)

        // 2) Fused direct-buffer PCM16 steady-state path parity test.
        val nativeOut = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val kotlinDsp2 = EqualizerDsp().apply {
            useNativeBackend = false
            configure(48_000, 2)
            update(settings)
            reset()
        }
        val nativeDsp2 = EqualizerDsp().apply {
            useNativeBackend = true
            configure(48_000, 2)
            update(settings)
            reset()
        }
        val handled = nativeDsp2.tryProcessPcm16StereoDirect(inputPcm, 0, nativeOut, frames)
        assertThat(handled).isTrue()

        val refSamples = DoubleArray(frames * 2) { i -> inputPcm.getShort(i * 2) / 32_768.0 }
        kotlinDsp2.process(refSamples, frames)
        var maxPcmDiff = 0
        for (i in 0 until frames * 2) {
            val expected = (refSamples[i] * 32_768.0).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val actual = nativeOut.getShort(i * 2).toInt()
            maxPcmDiff = maxOf(maxPcmDiff, abs(expected - actual))
        }
        assertThat(maxPcmDiff).isAtMost(1)

        // 3) Measure throughput across 400 buffers (~17 seconds of 48 kHz audio).
        val iterations = 400
        repeat(20) {
            nativeDsp2.tryProcessPcm16StereoDirect(inputPcm, 0, nativeOut, frames)
            kotlinDsp2.process(refSamples, frames)
        }
        val tKotlinStart = System.nanoTime()
        repeat(iterations) {
            for (i in 0 until frames * 2) refSamples[i] = inputPcm.getShort(i * 2) / 32_768.0
            kotlinDsp2.process(refSamples, frames)
            for (i in 0 until frames * 2) {
                nativeOut.putShort(
                    i * 2,
                    (refSamples[i] * 32_768.0).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                )
            }
        }
        val kotlinMs = (System.nanoTime() - tKotlinStart) / 1_000_000.0

        val tNativeStart = System.nanoTime()
        repeat(iterations) {
            nativeDsp2.tryProcessPcm16StereoDirect(inputPcm, 0, nativeOut, frames)
        }
        val nativeMs = (System.nanoTime() - tNativeStart) / 1_000_000.0

        android.util.Log.i(
            "EqualizerNativeDspTest",
            String.format(
                "48kHz 13-band+PEQ+Virtualizer (400x2048 frames): Kotlin=%.2fms, ARM64_NEON=%.2fms, Speedup=%.2fx, maxDoubleDiff=%.3e, maxPcmDiff=%d",
                kotlinMs,
                nativeMs,
                kotlinMs / nativeMs,
                maxDoubleDiff,
                maxPcmDiff
            )
        )
        assertThat(nativeMs).isLessThan(kotlinMs)
    }
}
