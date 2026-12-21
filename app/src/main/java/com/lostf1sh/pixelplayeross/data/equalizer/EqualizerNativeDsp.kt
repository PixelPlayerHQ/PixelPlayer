package com.lostf1sh.pixelplayeross.data.equalizer

import java.nio.ByteBuffer

/**
 * Native C++ / ARM64 NEON `float64x2_t` SIMD backend for [EqualizerDsp] and [EqualizerAudioSink].
 *
 * Automatically falls back to the pure Kotlin DSP implementation on host JVM unit tests or
 * environments where `libpixelplayer_dsp.so` is not bundled.
 */
internal object EqualizerNativeDsp {

    val isAvailable: Boolean = runCatching {
        System.loadLibrary("pixelplayer_dsp")
        true
    }.getOrDefault(false)

    /**
     * Runs all active stereo biquad filters in place using ARM64 NEON `float64x2_t` FMA
     * (processing Left and Right channels simultaneously in a single 128-bit SIMD register).
     */
    external fun nativeRunFiltersStereo(
        samples: DoubleArray,
        startFrame: Int,
        frames: Int,
        activeSlots: IntArray,
        activeSlotCount: Int,
        coefficients: DoubleArray,
        state: DoubleArray
    )

    /**
     * Fused zero-copy direct-buffer PCM16 LE stereo fast path: reads `int16_t` directly from
     * [inputBuffer] at [inputByteOffset], runs L1-cache-tiled NEON biquads + widener + gain +
     * peak limiter, and writes `int16_t` directly into [outputBuffer] in a single JNI call.
     */
    external fun nativeProcessPcm16StereoSteady(
        inputBuffer: ByteBuffer,
        inputByteOffset: Int,
        outputBuffer: ByteBuffer,
        frames: Int,
        activeSlots: IntArray,
        activeSlotCount: Int,
        coefficients: DoubleArray,
        state: DoubleArray,
        linearGain: Double,
        sideGain: Double,
        releaseAlpha: Double,
        limiterState: DoubleArray
    ): Boolean
}
