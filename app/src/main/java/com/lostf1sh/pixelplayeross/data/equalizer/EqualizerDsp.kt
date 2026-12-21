package com.lostf1sh.pixelplayeross.data.equalizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the software effect chain should do. Units match the UI and stored preferences:
 * band levels in dB (-15..15), strengths 0..1000, loudness gain in millibels (0..1000).
 */
data class AudioEffectsSettings(
    val equalizerEnabled: Boolean = false,
    val bandLevelsDb: List<Int> = List(EqualizerDsp.BAND_COUNT) { 0 },
    val bassBoostEnabled: Boolean = false,
    val bassBoostStrength: Int = 0,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Int = 0,
    val loudnessEnabled: Boolean = false,
    val loudnessGainMb: Int = 0,
    val parametricEq: ParametricEq = ParametricEq(),
    val headphoneCorrection: HeadphoneCorrection = HeadphoneCorrection(),
    val crossfeedEnabled: Boolean = false,
    val crossfeedLevel: CrossfeedLevel = CrossfeedLevel.DEFAULT,
    val nightModeEnabled: Boolean = false,
    val nightModePreset: NightModePreset = NightModePreset.DEFAULT,
    /**
     * A/B comparison: every effect stays switched on (same processing path, seamless switch back)
     * but the chain renders the music unchanged.
     */
    val comparingOriginal: Boolean = false,
) {
    /** Any effect switched on; playback then has to stay on the PCM path (no offload). */
    val anyEnabled: Boolean
        get() = equalizerEnabled || bassBoostEnabled || virtualizerEnabled || loudnessEnabled ||
            parametricEq.isActive || headphoneCorrection.isActive || crossfeedEnabled || nightModeEnabled
}

/**
 * Software effect chain run on decoded PCM by [EqualizerAudioSink]:
 * 10 graphic bands → bass low-shelf → parametric EQ → headphone correction → mid/side widener →
 * crossfeed → headroom, preamps + loudness gain → night mode compressor → peak limiter.
 *
 * - Gains glide to new values, so slider drags and toggles don't click. Parametric filters also
 *   glide frequency and Q; a filter changing type fades out and back in with its new shape.
 * - Boosts are paid for with automatic headroom (pre-gain = peak of the response curve plus the
 *   preamps), so the EQ never clips; the limiter only catches what loudness gain, widening and
 *   night mode add on top.
 * - Filters at 0 dB are skipped, and a neutral chain reports [isBypassed] so the sink can hand the
 *   decoder's buffer through untouched.
 *
 * Runs in double precision: low bands at high sample rates are too noisy in float biquads.
 * Not thread-safe; owned by one playback thread.
 */
class EqualizerDsp {

    companion object {
        const val BAND_COUNT = 10
        const val MAX_BAND_DB = 15
        const val MAX_BASS_BOOST_DB = 12.0
        const val MAX_CORRECTION_FILTERS = 16
        private val BAND_CENTER_HZ =
            doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0)
        private const val BAND_Q = 1.41 // one octave per band
        private const val BASS_SHELF_HZ = 100.0
        private const val SHELF_Q = 0.7071067811865476 // 1/√2: cookbook shelf slope S = 1
        private const val NYQUIST_LIMIT = 0.45 // filters above this fraction of the rate are dropped
        private const val MAX_EXTRA_SIDE_GAIN = 1.0 // full virtualizer doubles the side signal
        private const val LIMITER_CEILING = 1.0 // full scale: only true overs are limited
        private const val LIMITER_RELEASE_SECONDS = 0.08
        private const val GLIDE_SECONDS = 0.025
        private const val BLOCK_FRAMES = 32
        private const val RESPONSE_POINTS = 160
        private const val SNAP = 1e-3
        private const val SNAP_LOG_HZ = 1e-4
        private const val SNAP_Q = 1e-4

        // Filter slots, in processing order.
        private const val BASS = BAND_COUNT
        private const val PARAMETRIC = BAND_COUNT + 1
        private const val CORRECTION = PARAMETRIC + ParametricEq.MAX_FILTERS
        private const val SLOT_COUNT = CORRECTION + MAX_CORRECTION_FILTERS

        // Scalar parameters.
        private const val GAIN = 0 // headroom + preamps + loudness, dB
        private const val SIDE = 1 // extra side gain, linear
        private const val CROSSFEED = 2 // crossfeed wet mix 0..1
        private const val NIGHT = 3 // night mode mix 0..1
        private const val NIGHT_THRESHOLD = 4
        private const val NIGHT_SLOPE = 5
        private const val NIGHT_MAKEUP = 6
        private const val CROSSFEED_LOG_HZ = 7 // log2 of the crossfeed cut frequency
        private const val CROSSFEED_FEED = 8 // crossfeed level, dB
        private const val PARAM_COUNT = 9

        /** Parameters that leave the signal unchanged at 0; the night curve only matters with [NIGHT]. */
        private val NEUTRAL_AT_ZERO = intArrayOf(GAIN, SIDE, CROSSFEED, NIGHT)
    }

    private var sampleRate = 0
    private var channelCount = 0

    private val targetType = IntArray(SLOT_COUNT)
    private val currentType = IntArray(SLOT_COUNT)
    private val targetGain = DoubleArray(SLOT_COUNT)
    private val currentGain = DoubleArray(SLOT_COUNT)
    private val targetLogHz = DoubleArray(SLOT_COUNT) // log2(Hz): frequency glides by octaves
    private val currentLogHz = DoubleArray(SLOT_COUNT)
    private val targetQ = DoubleArray(SLOT_COUNT) { 1.0 }
    private val currentQ = DoubleArray(SLOT_COUNT) { 1.0 }
    private val coefficients = DoubleArray(SLOT_COUNT * 5)
    private val responseCoefficients = DoubleArray(SLOT_COUNT * 5)
    private val responseHz = DoubleArray(RESPONSE_POINTS + SLOT_COUNT)
    private var state = DoubleArray(0) // [slot][channel][s1, s2]

    private val target = DoubleArray(PARAM_COUNT)
    private val current = DoubleArray(PARAM_COUNT)

    private val crossfeed = Crossfeed()
    private val nightCompressor = NightCompressor()

    private var glideAlpha = 0.0
    private var releaseAlpha = 0.0
    private var linearGain = 1.0
    private var limiterGain = 1.0
    private var lastNightGain = 1.0
    private var appliedSettings: AudioEffectsSettings? = null

    /** True when processing would not change the signal. */
    val isBypassed: Boolean
        get() {
            if (limiterGain != 1.0) return false
            for (s in 0 until SLOT_COUNT) {
                if (currentGain[s] != 0.0 || targetGain[s] != 0.0) return false
            }
            for (p in NEUTRAL_AT_ZERO) {
                if (current[p] != 0.0 || target[p] != 0.0) return false
            }
            return true
        }

    fun configure(sampleRate: Int, channelCount: Int) {
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        state = DoubleArray(SLOT_COUNT * channelCount * 2)
        glideAlpha = 1 - exp(-BLOCK_FRAMES / (GLIDE_SECONDS * sampleRate))
        releaseAlpha = 1 - exp(-1 / (LIMITER_RELEASE_SECONDS * sampleRate))
        nightCompressor.configure(sampleRate)
        // Usable filters, headroom and stereo effects depend on the format.
        appliedSettings?.let(::computeTargets)
        // Jump, don't glide: a filter above the new Nyquist limit is unstable at any non-zero gain.
        reset()
    }

    fun update(settings: AudioEffectsSettings) {
        if (settings === appliedSettings) return
        appliedSettings = settings
        if (sampleRate > 0) computeTargets(settings)
    }

    /** Drops filter history (seek/flush) and jumps straight to the target settings. */
    fun reset() {
        state.fill(0.0)
        limiterGain = 1.0
        targetType.copyInto(currentType)
        targetGain.copyInto(currentGain)
        targetLogHz.copyInto(currentLogHz)
        targetQ.copyInto(currentQ)
        for (s in 0 until SLOT_COUNT) designCurrent(s)
        target.copyInto(current)
        linearGain = dbToLinear(current[GAIN])
        configureCrossfeed()
        crossfeed.reset()
        nightCompressor.reset()
        lastNightGain = 1.0
    }

    /** Processes [frameCount] interleaved frames in place; samples are full scale ±1. */
    fun process(samples: DoubleArray, frameCount: Int) {
        var start = 0
        while (start < frameCount) {
            val frames = min(BLOCK_FRAMES, frameCount - start)
            glideFilters()
            glideParameters()
            runFilters(samples, start, frames)
            runOutputStage(samples, start, frames)
            start += frames
        }
    }

    private fun computeTargets(settings: AudioEffectsSettings) {
        val live = !settings.comparingOriginal
        for (b in 0 until BAND_COUNT) {
            val gain = if (live && settings.equalizerEnabled) {
                settings.bandLevelsDb.getOrElse(b) { 0 }.coerceIn(-MAX_BAND_DB, MAX_BAND_DB).toDouble()
            } else {
                0.0
            }
            setSlot(b, Biquad.PEAKING, BAND_CENTER_HZ[b], gain, BAND_Q)
        }
        val bassDb = if (live && settings.bassBoostEnabled) {
            settings.bassBoostStrength.coerceIn(0, 1000) / 1000.0 * MAX_BASS_BOOST_DB
        } else {
            0.0
        }
        setSlot(BASS, Biquad.LOW_SHELF, BASS_SHELF_HZ, bassDb, SHELF_Q)

        val parametric = settings.parametricEq.takeIf { live && it.enabled }
        setFilters(PARAMETRIC, ParametricEq.MAX_FILTERS, parametric?.filters)
        val correction = settings.headphoneCorrection.takeIf { live && it.enabled }?.profile
        setFilters(CORRECTION, MAX_CORRECTION_FILTERS, correction?.filters)

        val preampDb = (parametric?.preampDb ?: 0.0) + (correction?.preampDb ?: 0.0)
        val loudnessDb = if (live && settings.loudnessEnabled) settings.loudnessGainMb.coerceIn(0, 1000) / 100.0 else 0.0
        target[GAIN] = loudnessDb + preampDb - max(0.0, peakResponseDb() + preampDb)
        val stereo = channelCount == 2
        target[SIDE] = if (live && settings.virtualizerEnabled && stereo) {
            settings.virtualizerStrength.coerceIn(0, 1000) / 1000.0 * MAX_EXTRA_SIDE_GAIN
        } else {
            0.0
        }

        val crossfeedOn = live && settings.crossfeedEnabled && stereo
        target[CROSSFEED] = if (crossfeedOn) 1.0 else 0.0
        if (crossfeedOn) {
            // Kept when switched off, so the fade-out keeps the level that was playing.
            target[CROSSFEED_LOG_HZ] = log2(settings.crossfeedLevel.cutoffHz)
            target[CROSSFEED_FEED] = settings.crossfeedLevel.feedDb
            if (current[CROSSFEED] == 0.0) {
                // Not audible yet: start at the new level and only fade the mix in.
                current[CROSSFEED_LOG_HZ] = target[CROSSFEED_LOG_HZ]
                current[CROSSFEED_FEED] = target[CROSSFEED_FEED]
                configureCrossfeed()
            }
        }

        val nightOn = live && settings.nightModeEnabled
        target[NIGHT] = if (nightOn) 1.0 else 0.0
        if (nightOn) {
            // Kept when switched off, so the fade-out follows the curve that was playing.
            val preset = settings.nightModePreset
            target[NIGHT_THRESHOLD] = preset.thresholdDb
            target[NIGHT_SLOPE] = 1 - 1 / preset.ratio
            target[NIGHT_MAKEUP] = preset.makeupDb
            if (current[NIGHT] == 0.0) {
                // Not audible yet: start on the preset's curve and only fade the mix in.
                current[NIGHT_THRESHOLD] = preset.thresholdDb
                current[NIGHT_SLOPE] = target[NIGHT_SLOPE]
                current[NIGHT_MAKEUP] = preset.makeupDb
            }
        }
    }

    private fun setFilters(first: Int, slots: Int, filters: List<ParametricFilter>?) {
        for (i in 0 until slots) {
            val filter = filters?.getOrNull(i)?.sanitized()
            if (filter == null) {
                targetGain[first + i] = 0.0 // keep the shape so it fades out as it was
            } else {
                setSlot(first + i, filter.type.biquadType(), filter.frequencyHz, filter.gainDb, filter.q)
            }
        }
    }

    private fun setSlot(slot: Int, type: Int, hz: Double, gainDb: Double, q: Double) {
        if (gainDb == 0.0 || hz >= NYQUIST_LIMIT * sampleRate) {
            // Unusable at this rate: fade out with the current shape rather than glide towards
            // a frequency the biquad cannot represent.
            targetGain[slot] = 0.0
            return
        }
        targetType[slot] = type
        targetLogHz[slot] = log2(hz)
        targetQ[slot] = q
        targetGain[slot] = gainDb
    }

    /** Highest boost of the target filter cascade between 20 Hz and 20 kHz, in dB (>= 0). */
    private fun peakResponseDb(): Double {
        if (targetGain.none { it > 0.0 }) return 0.0 // cuts never exceed 0 dB
        val maxHz = min(20_000.0, NYQUIST_LIMIT * sampleRate)
        var points = 0
        for (i in 0 until RESPONSE_POINTS) {
            responseHz[points++] = 20.0 * (maxHz / 20.0).pow(i / (RESPONSE_POINTS - 1.0))
        }
        for (s in 0 until SLOT_COUNT) {
            if (targetGain[s] == 0.0) continue
            val hz = 2.0.pow(targetLogHz[s])
            Biquad.design(targetType[s], sampleRate, hz, targetGain[s], targetQ[s], responseCoefficients, s * 5)
            // A narrow boost can peak between grid points; its centre is where it peaks.
            if (targetGain[s] > 0.0 && targetType[s] == Biquad.PEAKING && hz in 20.0..maxHz) {
                responseHz[points++] = hz
            }
        }
        var peakDb = 0.0
        for (i in 0 until points) {
            val w = 2 * PI * responseHz[i] / sampleRate
            val cos1 = cos(w)
            val sin1 = sin(w)
            val cos2 = cos(2 * w)
            val sin2 = sin(2 * w)
            var power = 1.0
            for (s in 0 until SLOT_COUNT) {
                if (targetGain[s] == 0.0) continue
                power *= Biquad.powerGain(responseCoefficients, s * 5, cos1, sin1, cos2, sin2)
            }
            peakDb = max(peakDb, 10 * log10(power))
        }
        return peakDb
    }

    private fun glideFilters() {
        for (s in 0 until SLOT_COUNT) {
            var gain = currentGain[s]
            if (gain == 0.0) {
                if (targetGain[s] == 0.0) continue
                // A silent filter takes its new shape at once, then fades in.
                currentType[s] = targetType[s]
                currentLogHz[s] = targetLogHz[s]
                currentQ[s] = targetQ[s]
            }
            // A new filter type cannot glide: fade out, switch while silent, fade back in.
            val reshaping = currentType[s] != targetType[s]
            var changed = false
            val goal = if (reshaping) 0.0 else targetGain[s]
            if (gain != goal) {
                gain = approach(gain, goal, SNAP)
                currentGain[s] = gain
                changed = true
            }
            if (!reshaping) {
                if (currentLogHz[s] != targetLogHz[s]) {
                    currentLogHz[s] = approach(currentLogHz[s], targetLogHz[s], SNAP_LOG_HZ)
                    changed = true
                }
                if (currentQ[s] != targetQ[s]) {
                    currentQ[s] = approach(currentQ[s], targetQ[s], SNAP_Q)
                    changed = true
                }
            }
            if (!changed) continue
            designCurrent(s)
            // A 0 dB filter is skipped; restart it from silence when it comes back.
            if (gain == 0.0) state.fill(0.0, s * channelCount * 2, (s + 1) * channelCount * 2)
        }
    }

    private fun glideParameters() {
        var crossfeedLevelChanged = false
        for (p in 0 until PARAM_COUNT) {
            val t = target[p]
            val c = current[p]
            if (c == t) continue
            val next = approach(c, t, SNAP)
            current[p] = next
            when (p) {
                GAIN -> linearGain = dbToLinear(next)
                CROSSFEED -> if (next == 0.0) crossfeed.reset()
                NIGHT -> if (next == 0.0) {
                    nightCompressor.reset()
                    lastNightGain = 1.0
                }
                CROSSFEED_LOG_HZ, CROSSFEED_FEED -> crossfeedLevelChanged = true
            }
        }
        // A new level glides like any gain: the one-pole filters keep their state while their
        // coefficients move, so switching levels does not click.
        if (crossfeedLevelChanged) configureCrossfeed()
    }

    private fun configureCrossfeed() {
        if (sampleRate == 0 || current[CROSSFEED_FEED] == 0.0) return // never switched on yet
        crossfeed.configure(sampleRate, 2.0.pow(current[CROSSFEED_LOG_HZ]), current[CROSSFEED_FEED])
    }

    private fun approach(current: Double, target: Double, snap: Double): Double =
        if (abs(target - current) < snap) target else current + (target - current) * glideAlpha

    private fun designCurrent(s: Int) {
        Biquad.design(
            currentType[s], sampleRate, 2.0.pow(currentLogHz[s]), currentGain[s], currentQ[s], coefficients, s * 5
        )
    }

    private fun runFilters(samples: DoubleArray, start: Int, frames: Int) {
        val channels = channelCount
        for (s in 0 until SLOT_COUNT) {
            if (currentGain[s] == 0.0) continue
            val o = s * 5
            val b0 = coefficients[o]
            val b1 = coefficients[o + 1]
            val b2 = coefficients[o + 2]
            val a1 = coefficients[o + 3]
            val a2 = coefficients[o + 4]
            for (ch in 0 until channels) {
                val si = (s * channels + ch) * 2
                var s1 = state[si]
                var s2 = state[si + 1]
                var i = start * channels + ch
                repeat(frames) {
                    // Transposed direct form II.
                    val x = samples[i]
                    val y = b0 * x + s1
                    s1 = b1 * x - a1 * y + s2
                    s2 = b2 * x - a2 * y
                    samples[i] = y
                    i += channels
                }
                state[si] = s1
                state[si + 1] = s2
            }
        }
    }

    private fun runOutputStage(samples: DoubleArray, start: Int, frames: Int) {
        val channels = channelCount
        val gain = linearGain
        val sideGain = 1 + current[SIDE]
        val widen = channels == 2 && sideGain != 1.0
        val crossfeedMix = current[CROSSFEED]
        val crossfeedOn = channels == 2 && crossfeedMix != 0.0
        val nightMix = current[NIGHT]
        val nightThreshold = current[NIGHT_THRESHOLD]
        val nightSlope = current[NIGHT_SLOPE]
        val nightMakeup = current[NIGHT_MAKEUP]
        // Evaluate log10/pow once per block (<= 32 frames, ~0.67 ms at 48 kHz) and ramp smoothly
        // across the block while still advancing the peak envelope on every frame.
        val blockTargetNightGain = if (nightMix != 0.0) {
            dbToLinear(nightMix * nightCompressor.currentGainDb(nightThreshold, nightSlope, nightMakeup))
        } else {
            1.0
        }
        val nightStartGain = lastNightGain
        val nightStep = if (nightMix != 0.0 && frames > 0) (blockTargetNightGain - nightStartGain) / frames else 0.0
        var nightGain = nightStartGain
        var i = start * channels
        repeat(frames) {
            if (widen) {
                val mid = (samples[i] + samples[i + 1]) * 0.5
                val side = (samples[i] - samples[i + 1]) * 0.5 * sideGain
                samples[i] = mid + side
                samples[i + 1] = mid - side
            }
            if (crossfeedOn) crossfeed.process(samples, i, crossfeedMix)
            var peak = 0.0
            for (ch in i until i + channels) {
                val v = samples[ch] * gain
                samples[ch] = v
                peak = max(peak, abs(v))
            }
            if (nightMix != 0.0) {
                nightCompressor.observe(peak)
                nightGain += nightStep
                for (ch in i until i + channels) samples[ch] *= nightGain
                peak *= nightGain
            }
            // Instant attack keeps every frame under the ceiling; release glides back to unity.
            val required = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0
            limiterGain = if (required < limiterGain) {
                required
            } else {
                val released = limiterGain + (required - limiterGain) * releaseAlpha
                if (released > 0.9999) 1.0 else released
            }
            if (limiterGain != 1.0) {
                for (ch in i until i + channels) samples[ch] *= limiterGain
            }
            i += channels
        }
        if (nightMix != 0.0) lastNightGain = blockTargetNightGain
    }

    private fun dbToLinear(db: Double): Double = 10.0.pow(db / 20)
}

internal fun ParametricFilterType.biquadType(): Int = when (this) {
    ParametricFilterType.PEAKING -> Biquad.PEAKING
    ParametricFilterType.LOW_SHELF -> Biquad.LOW_SHELF
    ParametricFilterType.HIGH_SHELF -> Biquad.HIGH_SHELF
}
