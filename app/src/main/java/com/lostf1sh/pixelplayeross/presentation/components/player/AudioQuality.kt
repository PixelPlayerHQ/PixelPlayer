package com.lostf1sh.pixelplayeross.presentation.components.player

import androidx.compose.runtime.Immutable
import com.lostf1sh.pixelplayeross.utils.AudioMetaUtils
import java.util.Locale

/** Broad quality class of the playing stream, as shown on the audio info sheet. */
enum class AudioQualityTier { HI_RES_LOSSLESS, LOSSLESS, LOSSY, UNKNOWN }

/**
 * What the player knows about the playing stream: the decoder's selected track when reported,
 * else the library's scan of the file.
 */
@Immutable
data class AudioQualityInfo(
    val mimeType: String?,
    val bitrate: Int?,
    val sampleRate: Int?,
    val bitDepth: Int?,
    val channelCount: Int?,
    val filePath: String?
) {
    /** Short codec name ("FLAC", "AAC", "MP3"), or null when the MIME type is unknown. */
    val codecLabel: String? = codecLabelFor(mimeType)

    val tier: AudioQualityTier = when {
        codecLabel == null -> AudioQualityTier.UNKNOWN
        codecLabel !in LOSSLESS_CODECS -> AudioQualityTier.LOSSY
        (bitDepth ?: 0) > CD_BIT_DEPTH || (sampleRate ?: 0) > HI_RES_MIN_SAMPLE_RATE_EXCLUSIVE ->
            AudioQualityTier.HI_RES_LOSSLESS
        else -> AudioQualityTier.LOSSLESS
    }

    /**
     * Compact chip text: "FLAC 24/96" for lossless streams with a known bit depth, otherwise the
     * codec, bitrate and sample rate that are known ("MP3 · 320 kbps · 44.1 kHz").
     * Null when nothing is known.
     */
    fun chipLabel(): String? {
        val rate = sampleRate?.takeIf { it > 0 }
        val depth = bitDepth?.takeIf { it > 0 }
        if (codecLabel != null && codecLabel in LOSSLESS_CODECS && depth != null && rate != null) {
            return "$codecLabel $depth/${formatKiloHertzNumber(rate)}"
        }
        val parts = buildList {
            codecLabel?.let(::add)
            bitrate?.takeIf { it > 0 }?.let { add(formatBitrate(it)) }
            rate?.let { add(formatSampleRate(it)) }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(CHIP_SEPARATOR)
    }

    companion object {
        private const val CD_BIT_DEPTH = 16
        private const val HI_RES_MIN_SAMPLE_RATE_EXCLUSIVE = 48_000
        private const val CHIP_SEPARATOR = " \u00B7 "

        private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "AIFF", "PCM", "APE", "WV", "DSD")

        internal fun codecLabelFor(mimeType: String?): String? {
            val normalized = mimeType?.trim()?.lowercase(Locale.ROOT)?.substringBefore(';')
            if (normalized.isNullOrBlank()) return null
            // The decoder reports AAC as its elementary stream type, which the shared mapping
            // files under the M4A container name.
            if (normalized.contains("mp4a") || normalized.contains("aac")) return "AAC"
            if (normalized == "audio/raw") return "PCM"
            if (normalized.contains("ape")) return "APE"
            if (normalized.contains("wavpack")) return "WV"
            if (normalized.contains("dsd") || normalized.contains("dsf")) return "DSD"
            return AudioMetaUtils.mimeTypeToFormat(normalized)
                .takeIf { it != "-" }
                ?.uppercase(Locale.ROOT)
        }

        fun formatBitrate(bitsPerSecond: Int): String = "${bitsPerSecond / 1000} kbps"

        fun formatSampleRate(hertz: Int): String = "${formatKiloHertzNumber(hertz)} kHz"

        /** 96000 → "96", 44100 → "44.1". */
        internal fun formatKiloHertzNumber(hertz: Int): String =
            if (hertz % 1000 == 0) {
                (hertz / 1000).toString()
            } else {
                String.format(Locale.US, "%.1f", hertz / 1000.0)
            }
    }
}
