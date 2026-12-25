package com.pixel.player.data.equalizer

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10

/**
 * Feed-forward, stereo-linked compressor for night mode: loud passages come down, quiet ones are
 * lifted by the makeup gain, so the volume can stay low without losing dialogue or quiet detail.
 *
 * The detector follows the frame peak with a short attack and a slow release, so the gain moves
 * with phrases rather than with single waveform cycles. Overshoot from the attack is left to the
 * peak limiter that runs after it.
 *
 * Not thread-safe; owned by the playback thread through [EqualizerDsp].
 */
internal class NightCompressor {

    companion object {
        private const val ATTACK_SECONDS = 0.01
        private const val RELEASE_SECONDS = 0.25
        private const val KNEE_DB = 6.0
        private const val FLOOR = 1e-6 // -120 dBFS

        /** A level (-60 dBFS) every preset leaves alone, so it says nothing about how loud a track is. */
        const val QUIET_PEAK = 1e-3

        /**
         * Static curve: how many dB a signal at [levelDb] is turned down, with a soft knee around
         * [thresholdDb]. [slope] is 1 - 1/ratio.
         */
        fun reductionDb(levelDb: Double, thresholdDb: Double, slope: Double): Double {
            val over = levelDb - thresholdDb
            return when {
                2 * over <= -KNEE_DB -> 0.0
                2 * abs(over) < KNEE_DB -> {
                    val x = over + KNEE_DB / 2
                    slope * x * x / (2 * KNEE_DB)
                }
                else -> slope * over
            }
        }
    }

    private var attack = 0.0
    private var release = 0.0
    private var envelope = 0.0

    fun configure(sampleRate: Int) {
        attack = 1 - exp(-1 / (ATTACK_SECONDS * sampleRate))
        release = 1 - exp(-1 / (RELEASE_SECONDS * sampleRate))
    }

    fun reset() {
        envelope = 0.0
    }

    /** Takes [peak] as the level that has been playing, skipping the attack. */
    fun startAt(peak: Double) {
        envelope = peak
    }

    /** Advances the peak envelope for one frame without computing transcendental gain math. */
    fun observe(peak: Double) {
        envelope += (peak - envelope) * if (peak > envelope) attack else release
    }

    /** Gain in dB for the current envelope state. */
    fun currentGainDb(thresholdDb: Double, slope: Double, makeupDb: Double): Double {
        val levelDb = if (envelope > FLOOR) 20 * log10(envelope) else -120.0
        return makeupDb - reductionDb(levelDb, thresholdDb, slope)
    }
}
