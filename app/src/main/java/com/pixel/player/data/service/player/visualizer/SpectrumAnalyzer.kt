package com.pixel.player.data.service.player.visualizer

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Number of frequency bands a visualizer draws. */
const val VISUALIZER_BANDS = 28

/** What one moment of the music looks like. Everything runs from 0 to 1. */
class VisualizerFrame internal constructor(bandCount: Int = VISUALIZER_BANDS) {
    /** From bass to treble. */
    val bands = FloatArray(bandCount)
    var level = 0f
        internal set

    /** Counts the beats; a change means there was one, as strong as [beatStrength]. */
    var beats = 0
        internal set
    var beatStrength = 0f
        internal set

    /** Written, and not taken by the reader yet. */
    internal var isFresh = false

    internal fun silence() {
        bands.fill(0f)
        level = 0f
        beatStrength = 0f
    }
}

/** Passes frames from one thread to another without locks or copies; a newer one replaces an old one. */
internal class FrameExchange {
    private val shared = AtomicReference(VisualizerFrame())

    /** Belongs to the writer until [publish]. */
    var writable = VisualizerFrame()
        private set
    private var readable = VisualizerFrame()

    fun publish() {
        writable.isFresh = true
        writable = shared.getAndSet(writable)
    }

    fun latest(): VisualizerFrame {
        if (shared.get().isFresh) {
            readable.isFresh = false
            readable = shared.getAndSet(readable)
        }
        return readable
    }
}

/**
 * Turns samples into [VisualizerFrame]s: log-spaced bands from an FFT, the overall level and
 * beats in the bass. Loudness follows the song slowly, so quiet and loud ones fill the same range.
 */
internal class SpectrumAnalyzer(private val bandCount: Int = VISUALIZER_BANDS) {
    private val fft = Fft(WINDOW_SIZE)
    private val window = FloatArray(WINDOW_SIZE) {
        (0.5 - 0.5 * cos(2.0 * PI * it / WINDOW_SIZE)).toFloat()
    }
    private val real = FloatArray(WINDOW_SIZE)
    private val imaginary = FloatArray(WINDOW_SIZE)
    private val amplitudes = FloatArray(WINDOW_SIZE / 2)
    private val decibels = FloatArray(bandCount)

    private val bandRange = LoudnessRange(spanDb = 44f)
    private val levelRange = LoudnessRange(spanDb = 30f)
    private val beatDetector = BeatDetector()
    private var beats = 0

    /** Analyzes [WINDOW_SIZE] [samples]; [elapsedSeconds] is the time since the previous call. */
    fun analyze(samples: FloatArray, sampleRate: Int, elapsedSeconds: Float, out: VisualizerFrame) {
        var energy = 0f
        for (i in 0 until WINDOW_SIZE) {
            val sample = samples[i]
            energy += sample * sample
            real[i] = sample * window[i]
        }
        imaginary.fill(0f)
        fft.transform(real, imaginary)
        // The window halves the amplitude of a tone, and the other half is in the mirrored bins.
        val scale = 4f / WINDOW_SIZE
        for (i in amplitudes.indices) {
            amplitudes[i] = sqrt(real[i] * real[i] + imaginary[i] * imaginary[i]) * scale
        }

        val binHz = sampleRate.toFloat() / WINDOW_SIZE
        var loudest = SILENCE_DB
        for (band in 0 until bandCount) {
            val low = bandEdgeHz(band, bandCount)
            val high = bandEdgeHz(band + 1, bandCount)
            val db = toDb(peakBetween(low / binHz, high / binHz)) + tiltDb(sqrt(low * high))
            decibels[band] = db
            if (db > loudest) loudest = db
        }
        bandRange.follow(loudest, elapsedSeconds)
        for (band in 0 until bandCount) out.bands[band] = bandRange.normalize(decibels[band])

        val levelDb = toDb(sqrt(energy / WINDOW_SIZE))
        levelRange.follow(levelDb, elapsedSeconds)
        out.level = levelRange.normalize(levelDb)

        val strength = beatDetector.detect(bassAmplitude(binHz), elapsedSeconds)
        if (strength > 0f) {
            beats++
            out.beatStrength = strength
        }
        out.beats = beats
    }

    /** For a moment without audio. */
    fun silence(out: VisualizerFrame) {
        out.silence()
        out.beats = beats
        beatDetector.reset()
    }

    /** Bass bands are narrower than a bin, so the spectrum is also read between bins. */
    private fun peakBetween(low: Float, high: Float): Float {
        val center = (low + high) / 2f
        val below = floor(center).toInt()
        if (below + 1 >= amplitudes.size) return 0f
        val share = center - below
        var peak = amplitudes[below] * (1f - share) + amplitudes[below + 1] * share
        for (bin in ceil(low).toInt()..minOf(floor(high).toInt(), amplitudes.size - 1)) {
            if (amplitudes[bin] > peak) peak = amplitudes[bin]
        }
        return peak
    }

    private fun bassAmplitude(binHz: Float): Float {
        val first = ceil(BASS_LOW_HZ / binHz).toInt().coerceAtLeast(1)
        val last = floor(BASS_HIGH_HZ / binHz).toInt().coerceIn(first, amplitudes.size - 1)
        var sum = 0f
        for (bin in first..last) sum += amplitudes[bin]
        return sum
    }

    companion object {
        const val WINDOW_SIZE = 2_048
        private const val LOWEST_HZ = 40f
        private const val HIGHEST_HZ = 16_000f
        private const val BASS_LOW_HZ = 35f
        private const val BASS_HIGH_HZ = 140f

        /** Music gets quieter towards the treble by about this much; the bands even it out. */
        private const val TILT_DB_PER_OCTAVE = 3f

        fun bandEdgeHz(edge: Int, bandCount: Int): Float =
            LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(edge.toFloat() / bandCount)

        private fun tiltDb(hz: Float): Float = TILT_DB_PER_OCTAVE * ln(hz / 1_000f) / LN_2

        private fun toDb(amplitude: Float): Float = 20f * log10(amplitude + 1e-6f)

        private const val LN_2 = 0.6931472f
    }
}

private const val SILENCE_DB = -120f

/** Maps decibels to 0..1 below a top that jumps up to the loudest sound and slowly sinks again. */
internal class LoudnessRange(private val spanDb: Float) {
    private var topDb = -20f

    fun follow(loudestDb: Float, elapsedSeconds: Float) {
        val wanted = (loudestDb + HEADROOM_DB).coerceIn(LOWEST_TOP_DB, HIGHEST_TOP_DB)
        topDb = if (wanted > topDb) {
            minOf(wanted, topDb + RISE_DB_PER_SECOND * elapsedSeconds)
        } else {
            maxOf(wanted, topDb - FALL_DB_PER_SECOND * elapsedSeconds)
        }
    }

    fun normalize(db: Float): Float = ((db - topDb + spanDb) / spanDb).coerceIn(0f, 1f)

    private companion object {
        const val HEADROOM_DB = 3f
        /** Quieter than this is noise and silence, not music to blow up to full size. */
        const val LOWEST_TOP_DB = -46f
        const val HIGHEST_TOP_DB = 12f
        const val RISE_DB_PER_SECOND = 80f
        const val FALL_DB_PER_SECOND = 2f
    }
}

/**
 * Finds the start of kicks and bass notes: a rise over the last few calls that stands out from
 * what the bass usually does in this song.
 */
internal class BeatDetector {
    private val recent = FloatArray(4)
    private var next = 0
    private var recentCount = 0
    private var average = 0f
    private var sinceBeatSeconds = MIN_INTERVAL_SECONDS

    /** Returns the strength of a beat that starts now, up to 1, or 0. */
    fun detect(bass: Float, elapsedSeconds: Float): Float {
        sinceBeatSeconds += elapsedSeconds
        var before = bass
        for (i in 0 until recentCount) before = minOf(before, recent[i])
        val isWarm = recentCount == recent.size
        recent[next] = bass
        next = (next + 1) % recent.size
        if (!isWarm) recentCount++

        average += (bass - average) * (1f - 1f / (1f + elapsedSeconds / AVERAGE_SECONDS))
        val rise = bass - before
        val isBeat = isWarm &&
            sinceBeatSeconds >= MIN_INTERVAL_SECONDS &&
            bass > MIN_AMPLITUDE &&
            bass > average * 1.15f &&
            rise > average * 0.4f
        if (!isBeat) return 0f
        sinceBeatSeconds = 0f
        return (rise / bass).coerceIn(0.4f, 1f)
    }

    fun reset() {
        next = 0
        recentCount = 0
        average = 0f
    }

    companion object {
        /** At most three pulses a second, whatever the music does: faster ones can be harmful. */
        const val MIN_INTERVAL_SECONDS = 0.34f
        private const val AVERAGE_SECONDS = 0.8f
        private const val MIN_AMPLITUDE = 0.004f
    }
}
