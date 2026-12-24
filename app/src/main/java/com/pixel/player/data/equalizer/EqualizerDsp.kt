package com.pixel.player.data.equalizer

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
    /**
     * Any effect switched on and set to something; playback then has to stay on the PCM path (no
     * offload). An effect at neutral, such as a flat curve, counts as off.
     */
    val anyEnabled: Boolean
        get() = (equalizerEnabled && bandLevelsDb.any { it != 0 }) ||
            (bassBoostEnabled && bassBoostStrength > 0) ||
            (virtualizerEnabled && virtualizerStrength > 0) ||
            (loudnessEnabled && loudnessGainMb > 0) ||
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

    // Compact list of slots with non-zero currentGain so runFilters skips all neutral slots,
    // and gliding flags so steady-state audio never scans 37+ slots 1,500 times/sec.
    private val activeSlots = IntArray(SLOT_COUNT)
    private var activeSlotCount = 0
    private var filtersGliding = false
    private var paramsGliding = false

    private val crossfeed = Crossfeed()
    private val nightCompressor = NightCompressor()

    private var glideAlpha = 0.0
    private var releaseAlpha = 0.0
    private var linearGain = 1.0
    private var limiterGain = 1.0
    private val nativeLimiterBox = DoubleArray(1)
    private var lastNightGain = 1.0
    private var isNightLevelKnown = false
    private var appliedSettings: AudioEffectsSettings? = null
    internal var useNativeBackend: Boolean = EqualizerNativeDsp.isAvailable

    /** True when processing would not change the signal (O(1) steady-state check). */
    val isBypassed: Boolean
        get() = limiterGain == 1.0 &&
            activeSlotCount == 0 &&
            !filtersGliding &&
            !paramsGliding &&
            current[GAIN] == 0.0 &&
            current[SIDE] == 0.0 &&
            current[CROSSFEED] == 0.0 &&
            current[NIGHT] == 0.0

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
        isNightLevelKnown = false
        filtersGliding = false
        paramsGliding = false
        rebuildActiveSlots()
    }

    private fun rebuildActiveSlots() {
        var count = 0
        for (s in 0 until SLOT_COUNT) {
            if (currentGain[s] != 0.0) activeSlots[count++] = s
        }
        activeSlotCount = count
    }

    /**
     * Fused zero-copy native path for steady-state stereo PCM16 LE direct buffers (the ~95%
     * playback case: no gliding, no crossfeed, no night mode). Returns true when handled natively.
     */
    internal fun tryProcessPcm16StereoDirect(
        input: java.nio.ByteBuffer,
        inputByteOffset: Int,
        output: java.nio.ByteBuffer,
        frameCount: Int
    ): Boolean {
        if (!useNativeBackend ||
            channelCount != 2 ||
            frameCount <= 0 ||
            filtersGliding ||
            paramsGliding ||
            current[CROSSFEED] != 0.0 ||
            current[NIGHT] != 0.0 ||
            !input.isDirect ||
            !output.isDirect
        ) {
            return false
        }
        nativeLimiterBox[0] = limiterGain
        val handled = EqualizerNativeDsp.nativeProcessPcm16StereoSteady(
            inputBuffer = input,
            inputByteOffset = inputByteOffset,
            outputBuffer = output,
            frames = frameCount,
            activeSlots = activeSlots,
            activeSlotCount = activeSlotCount,
            coefficients = coefficients,
            state = state,
            linearGain = linearGain,
            sideGain = 1.0 + current[SIDE],
            releaseAlpha = releaseAlpha,
            limiterState = nativeLimiterBox
        )
        if (handled) {
            limiterGain = nativeLimiterBox[0]
        }
        return handled
    }

    /** Processes [frameCount] interleaved frames in place; samples are full scale ±1. */
    fun process(samples: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        // Steady state: run the filters over the entire buffer in one contiguous pass instead of
        // slicing it into 32-frame blocks, and the output stage too unless night mode needs blocks.
        val isSteady = !filtersGliding && !paramsGliding
        if (isSteady) {
            runFilters(samples, 0, frameCount)
            runStereoEffects(samples, 0, frameCount)
            if (current[NIGHT] == 0.0) {
                runOutputStage(samples, 0, frameCount)
                return
            }
            if (!isNightLevelKnown) {
                startNightLevel(samples, 0, frameCount)
                lastNightGain = nightGain()
            }
        }
        var start = 0
        while (start < frameCount) {
            val frames = min(BLOCK_FRAMES, frameCount - start)
            if (!isSteady) {
                if (filtersGliding) glideFilters()
                if (paramsGliding) glideParameters()
                runFilters(samples, start, frames)
                runStereoEffects(samples, start, frames)
                if (!isNightLevelKnown && current[NIGHT] != 0.0) startNightLevel(samples, start, frames)
            }
            runOutputStage(samples, start, frames)
            start += frames
        }
    }

    /**
     * Starts the compressor on the level of the audio it is about to hear. Attacking from silence
     * instead would let a loud passage through at full makeup gain after every seek.
     */
    private fun startNightLevel(samples: DoubleArray, start: Int, frames: Int) {
        var peak = 0.0
        for (i in start * channelCount until (start + frames) * channelCount) peak = max(peak, abs(samples[i]))
        peak *= linearGain
        nightCompressor.startAt(peak)
        // A silent lead-in, like a decoder's delay, leaves the level open for what follows it.
        isNightLevelKnown = peak > NightCompressor.QUIET_PEAK
    }

    /** Linear night mode gain for the compressor's current level; 1 while night mode is off. */
    private fun nightGain(): Double {
        val mix = current[NIGHT]
        if (mix == 0.0) return 1.0
        return dbToLinear(
            mix * nightCompressor.currentGainDb(current[NIGHT_THRESHOLD], current[NIGHT_SLOPE], current[NIGHT_MAKEUP])
        )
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
        // Mark glide state precisely so neutral updates keep isBypassed O(1) true.
        var anyFilterDiff = false
        for (s in 0 until SLOT_COUNT) {
            if (currentGain[s] != targetGain[s] ||
                (currentGain[s] != 0.0 && (
                    currentType[s] != targetType[s] ||
                        currentLogHz[s] != targetLogHz[s] ||
                        currentQ[s] != targetQ[s]
                    ))
            ) {
                anyFilterDiff = true
                break
            }
        }
        filtersGliding = anyFilterDiff
        var anyParamDiff = false
        for (p in 0 until PARAM_COUNT) {
            if (current[p] != target[p]) {
                anyParamDiff = true
                break
            }
        }
        paramsGliding = anyParamDiff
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
        if ((0 until SLOT_COUNT).none { targetGain[it] > 0.0 || isResonantShelf(it) }) return 0.0
        // Up to Nyquist, not just to [NYQUIST_LIMIT]: a filter below that limit can boost above it.
        val maxHz = min(20_000.0, sampleRate / 2.0)
        var points = 0
        for (i in 0 until RESPONSE_POINTS) {
            responseHz[points++] = 20.0 * (maxHz / 20.0).pow(i / (RESPONSE_POINTS - 1.0))
        }
        for (s in 0 until SLOT_COUNT) {
            if (targetGain[s] == 0.0) continue
            val hz = 2.0.pow(targetLogHz[s])
            Biquad.design(targetType[s], sampleRate, hz, targetGain[s], targetQ[s], responseCoefficients, s * 5)
            // A narrow boost can peak between grid points, so its own peak is checked as well.
            val peakHz = when {
                isResonantShelf(s) -> Biquad.shelfPeakHz(targetType[s], sampleRate, hz, targetGain[s], targetQ[s])
                targetGain[s] > 0.0 && targetType[s] == Biquad.PEAKING -> hz
                else -> continue
            }
            if (peakHz in 20.0..maxHz) responseHz[points++] = peakHz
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

    /** Above this Q even a cutting shelf boosts the frequencies next to its corner. */
    private fun isResonantShelf(s: Int): Boolean =
        targetGain[s] != 0.0 && targetType[s] != Biquad.PEAKING && targetQ[s] > SHELF_Q

    private fun glideFilters() {
        var stillGliding = false
        var activeTopologyChanged = false
        for (s in 0 until SLOT_COUNT) {
            val prevGain = currentGain[s]
            var gain = prevGain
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
            if (changed) {
                designCurrent(s)
                if ((prevGain == 0.0) != (gain == 0.0)) {
                    activeTopologyChanged = true
                }
                // A 0 dB filter is skipped; restart it from silence when it comes back.
                if (gain == 0.0) state.fill(0.0, s * channelCount * 2, (s + 1) * channelCount * 2)
            }
            if (currentGain[s] != targetGain[s] ||
                (currentGain[s] != 0.0 && (
                    currentType[s] != targetType[s] ||
                        currentLogHz[s] != targetLogHz[s] ||
                        currentQ[s] != targetQ[s]
                    ))
            ) {
                stillGliding = true
            }
        }
        if (activeTopologyChanged) rebuildActiveSlots()
        filtersGliding = stillGliding
    }

    private fun glideParameters() {
        var crossfeedLevelChanged = false
        var stillGliding = false
        for (p in 0 until PARAM_COUNT) {
            val t = target[p]
            val c = current[p]
            if (c == t) continue
            val next = approach(c, t, SNAP)
            current[p] = next
            if (next != t) stillGliding = true
            when (p) {
                GAIN -> linearGain = dbToLinear(next)
                CROSSFEED -> if (next == 0.0) crossfeed.reset()
                NIGHT -> if (next == 0.0) {
                    nightCompressor.reset()
                    lastNightGain = 1.0
                    isNightLevelKnown = false
                }
                CROSSFEED_LOG_HZ, CROSSFEED_FEED -> crossfeedLevelChanged = true
            }
        }
        // A new level glides like any gain: the one-pole filters keep their state while their
        // coefficients move, so switching levels does not click.
        if (crossfeedLevelChanged) configureCrossfeed()
        paramsGliding = stillGliding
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
        val count = activeSlotCount
        if (count == 0) return
        val channels = channelCount
        val coeffs = coefficients
        val st = state
        val slots = activeSlots
        if (channels == 2) {
            if (useNativeBackend) {
                EqualizerNativeDsp.nativeRunFiltersStereo(
                    samples = samples,
                    startFrame = start,
                    frames = frames,
                    activeSlots = activeSlots,
                    activeSlotCount = count,
                    coefficients = coeffs,
                    state = st
                )
                return
            }
            val begin = start shl 1
            val end = begin + (frames shl 1)
            for (idx in 0 until count) {
                val s = slots[idx]
                val o = s * 5
                val b0 = coeffs[o]
                val b1 = coeffs[o + 1]
                val b2 = coeffs[o + 2]
                val a1 = coeffs[o + 3]
                val a2 = coeffs[o + 4]
                val si = s shl 2 // s * 2 channels * 2 states
                var s1L = st[si]
                var s2L = st[si + 1]
                var s1R = st[si + 2]
                var s2R = st[si + 3]
                var i = begin
                while (i < end) {
                    val xL = samples[i]
                    val yL = b0 * xL + s1L
                    s1L = b1 * xL - a1 * yL + s2L
                    s2L = b2 * xL - a2 * yL
                    samples[i] = yL

                    val xR = samples[i + 1]
                    val yR = b0 * xR + s1R
                    s1R = b1 * xR - a1 * yR + s2R
                    s2R = b2 * xR - a2 * yR
                    samples[i + 1] = yR
                    i += 2
                }
                st[si] = s1L
                st[si + 1] = s2L
                st[si + 2] = s1R
                st[si + 3] = s2R
            }
            return
        }

        for (idx in 0 until count) {
            val s = slots[idx]
            val o = s * 5
            val b0 = coeffs[o]
            val b1 = coeffs[o + 1]
            val b2 = coeffs[o + 2]
            val a1 = coeffs[o + 3]
            val a2 = coeffs[o + 4]
            for (ch in 0 until channels) {
                val si = (s * channels + ch) * 2
                var s1 = st[si]
                var s2 = st[si + 1]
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
                st[si] = s1
                st[si + 1] = s2
            }
        }
    }

    /** Mid/side widener, then crossfeed; both exist for stereo only. */
    private fun runStereoEffects(samples: DoubleArray, start: Int, frames: Int) {
        val sideGain = 1 + current[SIDE]
        val crossfeedMix = current[CROSSFEED]
        val widen = sideGain != 1.0
        val crossfeedOn = crossfeedMix != 0.0
        if (channelCount != 2 || (!widen && !crossfeedOn)) return
        val end = (start + frames) shl 1
        for (i in (start shl 1) until end step 2) {
            if (widen) {
                val l = samples[i]
                val r = samples[i + 1]
                val mid = (l + r) * 0.5
                val side = (l - r) * 0.5 * sideGain
                samples[i] = mid + side
                samples[i + 1] = mid - side
            }
            if (crossfeedOn) crossfeed.process(samples, i, crossfeedMix)
        }
    }

    private fun runOutputStage(samples: DoubleArray, start: Int, frames: Int) {
        val channels = channelCount
        val gain = linearGain
        val nightMix = current[NIGHT]
        // Evaluate log10/pow once per block (<= 32 frames, ~0.67 ms at 48 kHz) and ramp smoothly
        // across the block while still advancing the peak envelope on every frame.
        val blockTargetNightGain = nightGain()
        val nightStartGain = lastNightGain
        val nightStep = if (nightMix != 0.0 && frames > 0) (blockTargetNightGain - nightStartGain) / frames else 0.0
        var nightGain = nightStartGain
        val relAlpha = releaseAlpha
        var limGain = limiterGain

        if (channels == 2) {
            var i = start shl 1
            val end = i + (frames shl 1)
            while (i < end) {
                var vL = samples[i] * gain
                var vR = samples[i + 1] * gain
                var peak = max(abs(vL), abs(vR))
                if (nightMix != 0.0) {
                    nightCompressor.observe(peak)
                    nightGain += nightStep
                    vL *= nightGain
                    vR *= nightGain
                    peak *= nightGain
                }
                if (peak > LIMITER_CEILING || limGain != 1.0) {
                    val required = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0
                    limGain = if (required < limGain) {
                        required
                    } else {
                        val released = limGain + (required - limGain) * relAlpha
                        if (released > 0.9999) 1.0 else released
                    }
                    if (limGain != 1.0) {
                        vL *= limGain
                        vR *= limGain
                    }
                }
                samples[i] = vL
                samples[i + 1] = vR
                i += 2
            }
            limiterGain = limGain
            if (nightMix != 0.0) lastNightGain = blockTargetNightGain
            return
        }

        var i = start * channels
        repeat(frames) {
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
            if (peak > LIMITER_CEILING || limGain != 1.0) {
                val required = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0
                limGain = if (required < limGain) {
                    required
                } else {
                    val released = limGain + (required - limGain) * relAlpha
                    if (released > 0.9999) 1.0 else released
                }
                if (limGain != 1.0) {
                    for (ch in i until i + channels) samples[ch] *= limGain
                }
            }
            i += channels
        }
        limiterGain = limGain
        if (nightMix != 0.0) lastNightGain = blockTargetNightGain
    }

    private fun dbToLinear(db: Double): Double = 10.0.pow(db / 20)
}

internal fun ParametricFilterType.biquadType(): Int = when (this) {
    ParametricFilterType.PEAKING -> Biquad.PEAKING
    ParametricFilterType.LOW_SHELF -> Biquad.LOW_SHELF
    ParametricFilterType.HIGH_SHELF -> Biquad.HIGH_SHELF
}
