package com.pixel.player.data.equalizer

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ParametricFilterType {
    @SerialName("peaking") PEAKING,
    @SerialName("low_shelf") LOW_SHELF,
    @SerialName("high_shelf") HIGH_SHELF,
}

/** One user or AutoEq filter: RBJ cookbook biquad at [frequencyHz] with [gainDb] and [q]. */
@Immutable
@Serializable
data class ParametricFilter(
    val type: ParametricFilterType = ParametricFilterType.PEAKING,
    val frequencyHz: Double = 1_000.0,
    val gainDb: Double = 0.0,
    val q: Double = DEFAULT_Q,
) {
    /** The same filter with every value in its supported range. */
    fun sanitized(): ParametricFilter = copy(
        frequencyHz = frequencyHz.finiteOr(1_000.0).coerceIn(MIN_FREQUENCY_HZ, MAX_FREQUENCY_HZ),
        gainDb = gainDb.finiteOr(0.0).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB),
        q = q.finiteOr(DEFAULT_Q).coerceIn(MIN_Q, MAX_Q),
    )

    companion object {
        const val MIN_FREQUENCY_HZ = 20.0
        const val MAX_FREQUENCY_HZ = 20_000.0
        const val MAX_GAIN_DB = 24.0
        const val MIN_Q = 0.1
        const val MAX_Q = 10.0
        const val DEFAULT_Q = 0.707
    }
}

/** User-defined parametric EQ: an independent layer on top of the graphic EQ. */
@Immutable
@Serializable
data class ParametricEq(
    val enabled: Boolean = false,
    val preampDb: Double = 0.0,
    val filters: List<ParametricFilter> = emptyList(),
) {
    /**
     * Switched on and changing the signal. A neutral set (every gain and the preamp at 0 dB)
     * counts as off, so it does not keep playback off offload.
     */
    val isActive: Boolean
        get() = enabled && (preampDb != 0.0 || filters.any { it.gainDb != 0.0 })

    fun sanitized(): ParametricEq = copy(
        preampDb = preampDb.finiteOr(0.0).coerceIn(-MAX_PREAMP_DB, 0.0),
        filters = filters.take(MAX_FILTERS).map { it.sanitized() },
    )

    companion object {
        const val MAX_FILTERS = 16
        /** Largest cut. Boosting preamps are not offered: automatic headroom would take them back. */
        const val MAX_PREAMP_DB = 24.0
    }
}

/** A headphone's AutoEq parametric correction (github.com/jaakkopasanen/AutoEq, MIT). */
@Immutable
@Serializable
data class HeadphoneProfile(
    val name: String,
    /** Who measured it, e.g. "oratory1990". */
    val source: String,
    /** Measurement rig and form factor, e.g. "GRAS 43AG-7 over-ear" or "in-ear". */
    val rig: String,
    val preampDb: Double,
    val filters: List<ParametricFilter>,
    /** AutoEq's pick when several measurements of this headphone exist. */
    val recommended: Boolean = false,
) {
    /** Stable identity of this measurement across asset updates. */
    val id: String get() = "$source/$rig/$name"

    fun sanitized(): HeadphoneProfile = copy(
        preampDb = preampDb.finiteOr(0.0).coerceIn(-ParametricEq.MAX_PREAMP_DB, 0.0),
        filters = filters.take(EqualizerDsp.MAX_CORRECTION_FILTERS).map { it.sanitized() },
    )
}

/** The chosen headphone profile and whether it is applied. Kept when switched off. */
@Immutable
@Serializable
data class HeadphoneCorrection(
    val enabled: Boolean = false,
    val profile: HeadphoneProfile? = null,
) {
    val isActive: Boolean get() = enabled && profile != null

    fun sanitized(): HeadphoneCorrection = copy(profile = profile?.sanitized())
}

/**
 * bs2b crossfeed levels (cut frequency, feed level), the three presets of libbs2b:
 * Light = Jan Meier, Medium = Chu Moy, Strong = bs2b default. A higher feed level mixes less of
 * the other channel in.
 */
enum class CrossfeedLevel(val storageKey: String, val cutoffHz: Double, val feedDb: Double) {
    LIGHT("light", 650.0, 9.5),
    MEDIUM("medium", 700.0, 6.0),
    STRONG("strong", 700.0, 4.5);

    companion object {
        val DEFAULT = LIGHT
        fun fromStorageKey(key: String?): CrossfeedLevel = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/**
 * Night mode compressor settings: above [thresholdDb] the level rises by 1/[ratio], and quiet
 * passages are lifted by [makeupDb].
 */
enum class NightModePreset(
    val storageKey: String,
    val thresholdDb: Double,
    val ratio: Double,
    val makeupDb: Double,
) {
    LIGHT("light", -18.0, 2.0, 3.0),
    MEDIUM("medium", -24.0, 3.0, 6.0),
    STRONG("strong", -30.0, 4.0, 10.0);

    companion object {
        val DEFAULT = MEDIUM
        fun fromStorageKey(key: String?): NightModePreset = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

private fun Double.finiteOr(fallback: Double): Double = if (isFinite()) this else fallback
