package com.pixel.player.data.media

import java.util.Locale
import kotlin.math.roundToInt

/** Reads and formats the loudness tags of a song, in dB relative to the ReplayGain level. */
internal object ReplayGainTags {

    /** The tag names of one gain, in the order they are read. */
    class Names(val replayGain: String, val replayGainDb: String, val r128: String)

    val TRACK = Names("REPLAYGAIN_TRACK_GAIN", "REPLAYGAIN_TRACK_GAIN_DB", "R128_TRACK_GAIN")
    val ALBUM = Names("REPLAYGAIN_ALBUM_GAIN", "REPLAYGAIN_ALBUM_GAIN_DB", "R128_ALBUM_GAIN")

    /**
     * The gain under [names] in [properties]. A value that is not a gain is skipped for the next
     * tag: an R128 number that a tagger copied into a REPLAYGAIN tag would mute the song.
     */
    fun gainDb(properties: Map<String, Array<String>>, names: Names): Float? =
        properties[names.replayGain]?.firstOrNull()?.let(::parseDb)
            ?: properties[names.replayGainDb]?.firstOrNull()?.let(::parseDb)
            ?: properties[names.r128]?.firstOrNull()?.let(::parseR128)

    /** A gain such as "-6.54 dB", "+3,2 dB" or "-6.54"; null when it is not one. */
    fun parseDb(text: String): Float? = text.trim()
        .replace(',', '.')
        .replace(DB_SUFFIX, "")
        .toFloatOrNull()
        ?.takeIf { it in PLAUSIBLE_GAIN_DB }

    fun formatDb(gainDb: Float): String = String.format(Locale.US, "%.2f dB", gainDb)

    /** R128 tags hold whole 1/256 dB steps relative to -23 LUFS; ReplayGain targets -18 LUFS. */
    private fun parseR128(text: String): Float? = text.trim().toIntOrNull()
        ?.let { it / R128_STEPS_PER_DB + R128_TO_REPLAYGAIN_DB }
        ?.takeIf { it in PLAUSIBLE_GAIN_DB }

    fun formatR128(gainDb: Float): String =
        ((gainDb - R128_TO_REPLAYGAIN_DB) * R128_STEPS_PER_DB).roundToInt().toString()

    private const val R128_STEPS_PER_DB = 256f
    private const val R128_TO_REPLAYGAIN_DB = 5f
    private val PLAUSIBLE_GAIN_DB = -60f..60f
    private val DB_SUFFIX = Regex("(?i)\\s*d\\s*b\\s*$")
}
