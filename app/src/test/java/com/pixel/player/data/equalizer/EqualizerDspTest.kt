package com.pixel.player.data.equalizer

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class EqualizerDspTest {

    private val rate = 48_000

    @Test
    fun neutralOrFlatSettings_bypassProcessing() {
        val dsp = dsp(AudioEffectsSettings())
        assertThat(dsp.isBypassed).isTrue()

        dsp.update(AudioEffectsSettings(equalizerEnabled = true, loudnessEnabled = true))
        assertThat(dsp.isBypassed).isTrue()
    }

    @Test
    fun bandBoost_liftsItsBandByTheSetAmount_withHeadroomKeepingItNearUnity() {
        val settings = AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = bands(5 to 12))

        val at1k = steadyGainDb(settings, hz = 1_000.0)
        val at100 = steadyGainDb(settings, hz = 100.0)

        assertThat(at1k - at100).isWithin(0.5).of(12.0)
        assertThat(at1k).isWithin(0.5).of(0.0) // auto headroom paid for the boost
    }

    @Test
    fun bassBoost_liftsLowsOverHighs() {
        val settings = AudioEffectsSettings(bassBoostEnabled = true, bassBoostStrength = 1000)

        val difference = steadyGainDb(settings, hz = 30.0) - steadyGainDb(settings, hz = 5_000.0)

        assertThat(difference).isWithin(1.0).of(EqualizerDsp.MAX_BASS_BOOST_DB)
    }

    @Test
    fun everythingMaxedOnFullScaleInput_neverExceedsFullScale() {
        val dsp = dsp(
            AudioEffectsSettings(
                equalizerEnabled = true,
                bandLevelsDb = List(EqualizerDsp.BAND_COUNT) { 15 },
                bassBoostEnabled = true,
                bassBoostStrength = 1000,
                virtualizerEnabled = true,
                virtualizerStrength = 1000,
                loudnessEnabled = true,
                loudnessGainMb = 1000,
            )
        )
        val frames = rate
        val samples = DoubleArray(frames * 2) { i ->
            val t = (i / 2).toDouble() / rate
            val left = sin(2 * PI * 60 * t)
            if (i % 2 == 0) left else -left // anti-phase: worst case for the widener
        }

        dsp.process(samples, frames)

        assertThat(samples.maxOf { abs(it) }).isAtMost(1.0)
    }

    @Test
    fun droppingToARateBelowABoostedBand_staysStableAndWithinFullScale() {
        val dsp = dsp(AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = bands(9 to 6)), channels = 1)
        dsp.process(sine(hz = 1_000.0, seconds = 0.2), (rate * 0.2).toInt()) // 16 kHz band now at +6 dB

        dsp.configure(sampleRate = 24_000, channelCount = 1) // 16 kHz is above the new Nyquist limit
        val output = DoubleArray(12_000) { 0.5 * sin(2 * PI * 1_000 * it / 24_000) }
        dsp.process(output, output.size)

        assertThat(output.all { it.isFinite() && abs(it) <= 1.0 }).isTrue()
    }

    @Test
    fun disablingEffects_returnsToBypassAfterTheGlide() {
        val dsp = dsp(AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = bands(2 to -9)), channels = 1)
        dsp.process(sine(hz = 440.0, seconds = 0.2), (rate * 0.2).toInt())
        assertThat(dsp.isBypassed).isFalse()

        dsp.update(AudioEffectsSettings(equalizerEnabled = false, bandLevelsDb = bands(2 to -9)))
        dsp.process(sine(hz = 440.0, seconds = 0.5), rate / 2)

        assertThat(dsp.isBypassed).isTrue()
    }

    @Test
    fun virtualizer_keepsMonoIntactAndWidensTheSide() {
        val dsp = dsp(AudioEffectsSettings(virtualizerEnabled = true, virtualizerStrength = 1000))
        dsp.reset() // skip the glide
        val mono = doubleArrayOf(0.3, 0.3, -0.2, -0.2)
        val side = doubleArrayOf(0.25, -0.25)

        dsp.process(mono, 2)
        dsp.process(side, 1)

        assertThat(mono.toList()).containsExactly(0.3, 0.3, -0.2, -0.2).inOrder()
        assertThat(side[0]).isWithin(1e-9).of(0.5)
        assertThat(side[1]).isWithin(1e-9).of(-0.5)
    }

    @Test
    fun neutralParametricLayers_bypassProcessing() {
        val dsp = dsp(AudioEffectsSettings(parametricEq = ParametricEq(enabled = true)))
        assertThat(dsp.isBypassed).isTrue()

        dsp.update(AudioEffectsSettings(parametricEq = ParametricEq(enabled = true, filters = listOf(ParametricFilter(gainDb = 0.0)))))
        assertThat(dsp.isBypassed).isTrue()

        dsp.update(AudioEffectsSettings(headphoneCorrection = HeadphoneCorrection(enabled = false, profile = profile)))
        assertThat(dsp.isBypassed).isTrue()
    }

    @Test
    fun parametricPeak_liftsItsFrequency_withHeadroomKeepingItNearUnity() {
        val settings = AudioEffectsSettings(
            parametricEq = ParametricEq(
                enabled = true,
                filters = listOf(ParametricFilter(ParametricFilterType.PEAKING, 3_000.0, 9.0, 2.0)),
            )
        )

        val at3k = steadyGainDb(settings, hz = 3_000.0)
        val at300 = steadyGainDb(settings, hz = 300.0)

        assertThat(at3k - at300).isWithin(0.3).of(9.0)
        assertThat(at3k).isWithin(0.3).of(0.0)
    }

    @Test
    fun headphoneCorrectionPreamp_paysForItsOwnBoost() {
        val settings = AudioEffectsSettings(headphoneCorrection = HeadphoneCorrection(enabled = true, profile = profile))

        val at5k = steadyGainDb(settings, hz = 5_000.0)
        val at30 = steadyGainDb(settings, hz = 30.0)

        assertThat(at5k).isWithin(0.2).of(-6.0) // the profile's preamp, no extra headroom on top
        assertThat(at30 - at5k).isGreaterThan(5.0)
        assertThat(at30).isAtMost(0.0)
    }

    @Test
    fun changingAFilterType_staysStableAndSettlesOnTheNewShape() {
        fun settings(type: ParametricFilterType) = AudioEffectsSettings(
            parametricEq = ParametricEq(enabled = true, filters = listOf(ParametricFilter(type, 1_000.0, 6.0, 0.7)))
        )

        fun gainAfterSwitch(hz: Double): Double {
            val dsp = dsp(settings(ParametricFilterType.PEAKING), channels = 1)
            dsp.process(sine(hz, seconds = 0.2), (rate * 0.2).toInt())
            dsp.update(settings(ParametricFilterType.HIGH_SHELF))
            val input = sine(hz, seconds = 1.0, amplitude = 0.1)
            val output = input.copyOf()
            dsp.process(output, output.size)
            assertThat(output.all { it.isFinite() && abs(it) <= 1.0 }).isTrue()
            val settled = input.size / 2 until input.size
            return 20 * log10(rms(output, settled) / rms(input, settled))
        }

        assertThat(gainAfterSwitch(12_000.0) - gainAfterSwitch(100.0)).isWithin(0.5).of(6.0)
    }

    @Test
    fun crossfeed_sendsHardPannedBassToTheOtherEarButNotTreble() {
        fun earsDb(hz: Double): Pair<Double, Double> {
            val dsp = dsp(AudioEffectsSettings(crossfeedEnabled = true, crossfeedLevel = CrossfeedLevel.MEDIUM))
            dsp.reset() // skip the glide
            val frames = rate
            val samples = DoubleArray(frames * 2) { i -> if (i % 2 == 0) 0.5 * sin(2 * PI * hz * (i / 2) / rate) else 0.0 }
            dsp.process(samples, frames)
            val left = rmsOfChannel(samples, 0)
            val right = rmsOfChannel(samples, 1)
            return 20 * log10(left / (0.5 / sqrt(2.0))) to 20 * log10(right / left)
        }

        val (_, bassCrossDb) = earsDb(100.0)
        val (_, trebleCrossDb) = earsDb(10_000.0)

        assertThat(bassCrossDb).isWithin(2.0).of(-6.0) // the Medium (Chu Moy) feed level
        assertThat(trebleCrossDb).isLessThan(-20.0)
    }

    @Test
    fun crossfeed_keepsMonoBassAtUnityAndSkipsMonoStreams() {
        val dsp = dsp(AudioEffectsSettings(crossfeedEnabled = true))
        dsp.reset()
        val frames = rate
        val samples = DoubleArray(frames * 2) { i -> 0.5 * sin(2 * PI * 60.0 * (i / 2) / rate) }
        dsp.process(samples, frames)

        assertThat(20 * log10(rmsOfChannel(samples, 0) / (0.5 / sqrt(2.0)))).isWithin(0.5).of(0.0)
        assertThat(dsp(AudioEffectsSettings(crossfeedEnabled = true), channels = 1).isBypassed).isTrue()
    }

    @Test
    fun nightMode_liftsQuietPassagesAndLowersLoudOnes() {
        val preset = NightModePreset.MEDIUM
        val settings = AudioEffectsSettings(nightModeEnabled = true, nightModePreset = preset)

        val quietGain = steadyGainDb(settings, hz = 1_000.0, amplitude = 0.01)
        val loudGain = steadyGainDb(settings, hz = 1_000.0, amplitude = 0.9)

        assertThat(quietGain).isWithin(0.5).of(preset.makeupDb)
        val loudLevelDb = 20 * log10(0.9)
        val expectedLoud = preset.makeupDb - (1 - 1 / preset.ratio) * (loudLevelDb - preset.thresholdDb)
        assertThat(loudGain).isWithin(1.0).of(expectedLoud)
    }

    @Test
    fun nightMode_doesNotLetALoudPassageThroughAfterASeek() {
        val settings = AudioEffectsSettings(nightModeEnabled = true, nightModePreset = NightModePreset.STRONG)
        val dsp = dsp(settings, channels = 1)
        val loud = sine(hz = 1_000.0, seconds = 1.0, amplitude = 0.9)
        val playing = loud.copyOf()
        dsp.process(playing, playing.size)
        val steadyPeak = playing.takeLast(rate / 10).maxOf { abs(it) }

        // The seek lands on music at once, or after the silence a decoder starts with.
        for (silence in listOf(0, 1_105)) {
            dsp.reset()
            dsp.process(DoubleArray(silence), silence)
            val afterSeek = loud.copyOf(2_048)
            dsp.process(afterSeek, afterSeek.size)

            assertThat(afterSeek.maxOf { abs(it) }).isAtMost(steadyPeak * 1.1)
        }
    }

    @Test
    fun steepCuttingShelf_getsHeadroomForTheFrequenciesItBoosts() {
        fun shelf(type: ParametricFilterType, hz: Double, q: Double) = AudioEffectsSettings(
            parametricEq = ParametricEq(enabled = true, filters = listOf(ParametricFilter(type, hz, -6.0, q)))
        )

        val low = shelf(ParametricFilterType.LOW_SHELF, 100.0, q = 5.0)
        assertThat((110..135).maxOf { steadyGainDb(low, it.toDouble()) }).isWithin(0.3).of(0.0)
        val high = shelf(ParametricFilterType.HIGH_SHELF, 8_000.0, q = 10.0)
        assertThat((6_600..7_200 step 25).maxOf { steadyGainDb(high, it.toDouble()) }).isWithin(0.3).of(0.0)

        // Without a resonance nothing is boosted, so nothing is turned down for it.
        val gentle = shelf(ParametricFilterType.LOW_SHELF, 100.0, q = 0.7)
        assertThat(steadyGainDb(gentle, 5_000.0)).isWithin(0.05).of(0.0)
    }

    @Test
    fun comparingOriginal_bypassesEveryEffectWhileTheyStaySwitchedOn() {
        val settings = AudioEffectsSettings(
            equalizerEnabled = true,
            bandLevelsDb = List(EqualizerDsp.BAND_COUNT) { 6 },
            loudnessEnabled = true,
            loudnessGainMb = 500,
            parametricEq = ParametricEq(enabled = true, preampDb = -3.0, filters = listOf(ParametricFilter(gainDb = 4.0))),
            headphoneCorrection = HeadphoneCorrection(enabled = true, profile = profile),
            crossfeedEnabled = true,
            nightModeEnabled = true,
            comparingOriginal = true,
        )

        assertThat(settings.anyEnabled).isTrue()
        assertThat(dsp(settings).isBypassed).isTrue()
    }

    @Test
    fun eachNewEffect_keepsPlaybackOnThePcmPath() {
        assertThat(AudioEffectsSettings(parametricEq = ParametricEq(enabled = true, filters = listOf(ParametricFilter(gainDb = -2.0)))).anyEnabled).isTrue()
        assertThat(AudioEffectsSettings(parametricEq = ParametricEq(enabled = true, preampDb = -3.0)).anyEnabled).isTrue()
        assertThat(AudioEffectsSettings(headphoneCorrection = HeadphoneCorrection(true, profile)).anyEnabled).isTrue()
        assertThat(AudioEffectsSettings(crossfeedEnabled = true).anyEnabled).isTrue()
        assertThat(AudioEffectsSettings(nightModeEnabled = true).anyEnabled).isTrue()
        // Nothing to apply without a picked headphone.
        assertThat(AudioEffectsSettings(headphoneCorrection = HeadphoneCorrection(enabled = true)).anyEnabled).isFalse()
    }

    @Test
    fun neutralParametricEq_doesNotKeepPlaybackOffOffload() {
        val empty = ParametricEq(enabled = true)
        val flat = ParametricEq(enabled = true, filters = List(3) { ParametricFilter(gainDb = 0.0, frequencyHz = 100.0 * (it + 1)) })

        assertThat(AudioEffectsSettings(parametricEq = empty).anyEnabled).isFalse()
        assertThat(AudioEffectsSettings(parametricEq = flat).anyEnabled).isFalse()
        assertThat(dsp(AudioEffectsSettings(parametricEq = flat)).isBypassed).isTrue()
    }

    @Test
    fun switchingCrossfeedLevel_doesNotClick() {
        val before = AudioEffectsSettings(crossfeedEnabled = true, crossfeedLevel = CrossfeedLevel.LIGHT)
        val after = before.copy(crossfeedLevel = CrossfeedLevel.STRONG)

        assertThat(largestStepAtSwitch(before, after)).isLessThan(CLICK_THRESHOLD)
    }

    @Test
    fun switchingNightModePreset_doesNotClick() {
        val before = AudioEffectsSettings(nightModeEnabled = true, nightModePreset = NightModePreset.LIGHT)
        val after = before.copy(nightModePreset = NightModePreset.STRONG)

        assertThat(largestStepAtSwitch(before, after)).isLessThan(CLICK_THRESHOLD)
    }

    @Test
    fun headphoneCorrectionSanitized_clampsNonFinitePreampAndExcessFilters() {
        val dirty = HeadphoneCorrection(
            enabled = true,
            profile = profile.copy(
                preampDb = Double.NaN,
                filters = List(25) { ParametricFilter(ParametricFilterType.PEAKING, 1_000.0, 50.0, 0.0) },
            ),
        )
        val clean = dirty.sanitized()
        assertThat(clean.profile!!.preampDb).isEqualTo(0.0)
        assertThat(clean.profile!!.filters).hasSize(EqualizerDsp.MAX_CORRECTION_FILTERS)
        assertThat(clean.profile!!.filters.first().gainDb).isEqualTo(ParametricFilter.MAX_GAIN_DB)

        val positive = dirty.copy(profile = profile.copy(preampDb = 12.0)).sanitized()
        assertThat(positive.profile!!.preampDb).isEqualTo(0.0)
    }

    /**
     * Largest second difference of the left channel after switching from [before] to [after]
     * mid-way through a hard-panned 200 Hz sine. A smooth sine of amplitude 0.5 stays near
     * 0.5·(2π·200/48000)² ≈ 3.4e-4 and the per-block glide steps add a few 1e-3; switching
     * instantly jumps by 0.06 (crossfeed Light → Strong) or 0.15 (night mode Light → Strong).
     */
    private fun largestStepAtSwitch(before: AudioEffectsSettings, after: AudioEffectsSettings): Double {
        val dsp = dsp(before)
        val frames = rate / 2
        fun chunk(offset: Int) = DoubleArray(frames * 2) { i ->
            if (i % 2 == 0) 0.5 * sin(2 * PI * 200.0 * (offset + i / 2) / rate) else 0.0
        }
        val first = chunk(0)
        dsp.process(first, frames)
        dsp.update(after)
        val second = chunk(frames)
        dsp.process(second, frames)
        val left = DoubleArray(64 + frames) { i ->
            if (i < 64) first[(frames - 64 + i) * 2] else second[(i - 64) * 2]
        }
        return (1 until left.size - 1).maxOf { abs(left[it + 1] - 2 * left[it] + left[it - 1]) }
    }

    private companion object {
        const val CLICK_THRESHOLD = 1e-2
    }

    private val profile = HeadphoneProfile(
        name = "Test Phones",
        source = "oratory1990",
        rig = "over-ear",
        preampDb = -6.0,
        filters = listOf(
            ParametricFilter(ParametricFilterType.LOW_SHELF, 105.0, 5.5, 0.7),
            ParametricFilter(ParametricFilterType.PEAKING, 500.0, -3.0, 1.5),
        ),
    )

    private fun rmsOfChannel(samples: DoubleArray, channel: Int): Double {
        val frames = samples.size / 2
        val settled = (frames / 2 until frames)
        return sqrt(settled.sumOf { samples[it * 2 + channel].let { v -> v * v } } / settled.count())
    }

    private fun dsp(settings: AudioEffectsSettings, channels: Int = 2) = EqualizerDsp().apply {
        configure(rate, channels)
        update(settings)
    }

    private fun bands(vararg levels: Pair<Int, Int>): List<Int> =
        List(EqualizerDsp.BAND_COUNT) { band -> levels.firstOrNull { it.first == band }?.second ?: 0 }

    /** Output/input level of a mono sine once the glide has settled, in dB. */
    private fun steadyGainDb(settings: AudioEffectsSettings, hz: Double, amplitude: Double = 0.1): Double {
        val dsp = dsp(settings, channels = 1)
        val input = sine(hz, seconds = 1.0, amplitude = amplitude)
        val output = input.copyOf()
        dsp.process(output, input.size)
        val settled = input.size / 2 until input.size
        return 20 * log10(rms(output, settled) / rms(input, settled))
    }

    private fun sine(hz: Double, seconds: Double, amplitude: Double = 0.5): DoubleArray =
        DoubleArray((rate * seconds).toInt()) { amplitude * sin(2 * PI * hz * it / rate) }

    private fun rms(samples: DoubleArray, range: IntRange): Double =
        sqrt(range.sumOf { samples[it] * samples[it] } / range.count())
}
