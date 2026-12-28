package com.pixel.player.data.loudness

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Second-order IIR section, normalised so a0 = 1.
 */
data class Biquad(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
)

/**
 * ITU-R BS.1770-4 K-weighting: a high-shelf "head" filter followed by the RLB high-pass.
 *
 * The recommendation tabulates the coefficients for 48 kHz only; other rates use the
 * bilinear-transform design (same analog prototype as libebur128, MIT), which reproduces the
 * 48 kHz table.
 */
object KWeighting {
    private const val SHELF_FREQUENCY_HZ = 1681.974450955533
    private const val SHELF_GAIN_DB = 3.999843853973347
    private const val SHELF_Q = 0.7071752369554196
    private const val HIGH_PASS_FREQUENCY_HZ = 38.13547087602444
    private const val HIGH_PASS_Q = 0.5003270373238773

    fun shelf(sampleRate: Int): Biquad {
        val k = tan(PI * SHELF_FREQUENCY_HZ / sampleRate)
        val vh = 10.0.pow(SHELF_GAIN_DB / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1.0 + k / SHELF_Q + k * k
        return Biquad(
            b0 = (vh + vb * k / SHELF_Q + k * k) / a0,
            b1 = 2.0 * (k * k - vh) / a0,
            b2 = (vh - vb * k / SHELF_Q + k * k) / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / SHELF_Q + k * k) / a0,
        )
    }

    fun highPass(sampleRate: Int): Biquad {
        val k = tan(PI * HIGH_PASS_FREQUENCY_HZ / sampleRate)
        val a0 = 1.0 + k / HIGH_PASS_Q + k * k
        return Biquad(
            b0 = 1.0,
            b1 = -2.0,
            b2 = 1.0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / HIGH_PASS_Q + k * k) / a0,
        )
    }
}

/**
 * Integrated loudness of one programme, ITU-R BS.1770-4 / EBU R128.
 *
 * Feed interleaved float PCM with [addInterleaved]; read the result with [result]. Memory grows
 * by one double per 100 ms of audio (the gating blocks), so a whole album side stays small.
 */
class LoudnessMeter(
    private val sampleRate: Int,
    private val channelCount: Int,
) {
    init {
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(channelCount > 0) { "channelCount must be positive" }
    }

    private val shelf = KWeighting.shelf(sampleRate)
    private val highPass = KWeighting.highPass(sampleRate)
    private val weights = channelWeights(channelCount)

    // Direct form II transposed state, two sections per channel.
    private val shelfZ1 = DoubleArray(channelCount)
    private val shelfZ2 = DoubleArray(channelCount)
    private val highPassZ1 = DoubleArray(channelCount)
    private val highPassZ2 = DoubleArray(channelCount)

    /** Gating blocks are 400 ms long and start every 100 ms (75 % overlap). */
    private val subBlockFrames = (sampleRate / 10).coerceAtLeast(1)
    private var subBlockEnergy = 0.0
    private var subBlockFill = 0
    private val recentSubBlocks = DoubleArray(SUB_BLOCKS_PER_BLOCK)
    private var subBlocksSeen = 0
    private var blockPowers = DoubleArray(1024)
    private var blockCount = 0

    /** A sample was not a number, which spoils everything measured after it. */
    var hasInvalidSamples = false
        private set

    /** Takes [frameCount] frames of [samples], from [firstFrame] on. */
    fun addInterleaved(samples: FloatArray, frameCount: Int, firstFrame: Int = 0) {
        var index = firstFrame * channelCount
        for (frame in 0 until frameCount) {
            var weighted = 0.0
            for (channel in 0 until channelCount) {
                val x = samples[index++].toDouble()
                val weight = weights[channel]
                if (weight == 0.0) continue
                // Head (shelf) stage.
                val y1 = shelf.b0 * x + shelfZ1[channel]
                shelfZ1[channel] = shelf.b1 * x - shelf.a1 * y1 + shelfZ2[channel]
                shelfZ2[channel] = shelf.b2 * x - shelf.a2 * y1
                // RLB high-pass stage.
                val y2 = highPass.b0 * y1 + highPassZ1[channel]
                highPassZ1[channel] = highPass.b1 * y1 - highPass.a1 * y2 + highPassZ2[channel]
                highPassZ2[channel] = highPass.b2 * y1 - highPass.a2 * y2
                weighted += weight * y2 * y2
            }
            subBlockEnergy += weighted
            if (++subBlockFill == subBlockFrames) closeSubBlock()
        }
    }

    private fun closeSubBlock() {
        if (!subBlockEnergy.isFinite()) hasInvalidSamples = true
        recentSubBlocks[subBlocksSeen % SUB_BLOCKS_PER_BLOCK] = subBlockEnergy
        subBlocksSeen++
        subBlockEnergy = 0.0
        subBlockFill = 0
        if (subBlocksSeen >= SUB_BLOCKS_PER_BLOCK) {
            val power = recentSubBlocks.sum() / (SUB_BLOCKS_PER_BLOCK * subBlockFrames)
            if (blockCount == blockPowers.size) blockPowers = blockPowers.copyOf(blockCount * 2)
            blockPowers[blockCount++] = power
        }
    }

    /** Null while less than one full 400 ms block was fed, or when everything is gated out. */
    fun result(): LoudnessMeasurement? = gatedLoudness(blockPowers, blockCount)

    companion object {
        private const val SUB_BLOCKS_PER_BLOCK = 4
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val RELATIVE_GATE_LU = -10.0
        private const val LOUDNESS_OFFSET = -0.691

        /** BS.1770 channel weights; for 5.1 / 7.1 the fourth channel is LFE and is ignored. */
        fun channelWeights(channelCount: Int): DoubleArray = DoubleArray(channelCount) { channel ->
            when {
                channelCount >= 6 && channel == 3 -> 0.0
                channelCount >= 6 && channel >= 4 -> 1.41
                else -> 1.0
            }
        }

        fun loudnessOf(power: Double): Double = LOUDNESS_OFFSET + 10.0 * log10(power)

        private fun powerOf(loudness: Double): Double = 10.0.pow((loudness - LOUDNESS_OFFSET) / 10.0)

        /**
         * Two-stage gating of BS.1770-4: drop blocks under -70 LUFS, then blocks more than 10 LU
         * below the mean of what is left.
         */
        fun gatedLoudness(blockPowers: DoubleArray, count: Int = blockPowers.size): LoudnessMeasurement? {
            val absoluteGatePower = powerOf(ABSOLUTE_GATE_LUFS)
            var sum = 0.0
            var kept = 0
            for (i in 0 until count) {
                val power = blockPowers[i]
                if (power > absoluteGatePower) {
                    sum += power
                    kept++
                }
            }
            if (kept == 0) return null
            val relativeGatePower = powerOf(loudnessOf(sum / kept) + RELATIVE_GATE_LU)
            val gatePower = maxOf(absoluteGatePower, relativeGatePower)
            sum = 0.0
            kept = 0
            for (i in 0 until count) {
                val power = blockPowers[i]
                if (power > gatePower) {
                    sum += power
                    kept++
                }
            }
            if (kept == 0) return null
            return LoudnessMeasurement(integratedLufs = loudnessOf(sum / kept), gatedBlockCount = kept)
        }

        /**
         * Album loudness from its tracks: the gated-block mean power over all tracks. Exact when
         * every track's relative gate equals the album's, which holds closely for a typical album.
         */
        fun combine(tracks: Collection<LoudnessMeasurement>): LoudnessMeasurement? {
            var sum = 0.0
            var blocks = 0L
            for (track in tracks) {
                if (track.gatedBlockCount <= 0) continue
                sum += powerOf(track.integratedLufs) * track.gatedBlockCount
                blocks += track.gatedBlockCount
            }
            if (blocks == 0L) return null
            return LoudnessMeasurement(
                integratedLufs = loudnessOf(sum / blocks),
                gatedBlockCount = blocks.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }
    }
}

data class LoudnessMeasurement(
    val integratedLufs: Double,
    val gatedBlockCount: Int,
) {
    /** ReplayGain 2.0 gain: the change that brings this programme to -18 LUFS. */
    val replayGainDb: Float get() = (REPLAY_GAIN_REFERENCE_LUFS - integratedLufs).toFloat()

    companion object {
        const val REPLAY_GAIN_REFERENCE_LUFS = -18.0
    }
}
