package com.pixel.player.presentation.components.player

import androidx.compose.runtime.Immutable
import com.pixel.player.utils.AudioMetaUtils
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
    val filePath: String?,
    val isCueTrack: Boolean = false
) {
    private val baseCodecLabel: String? = codecLabelFor(mimeType)

    /** Short codec name ("FLAC", "AAC", "MP3"), with " CUE" after it for a CUE sheet track. */
    val codecLabel: String? = baseCodecLabel?.let { if (isCueTrack) "$it CUE" else it }

    val tier: AudioQualityTier = when {
        baseCodecLabel == null -> AudioQualityTier.UNKNOWN
        baseCodecLabel !in LOSSLESS_CODECS -> AudioQualityTier.LOSSY
        (bitDepth ?: 0) > CD_BIT_DEPTH || (sampleRate ?: 0) > HI_RES_MIN_SAMPLE_RATE_EXCLUSIVE ->
            AudioQualityTier.HI_RES_LOSSLESS
        else -> AudioQualityTier.LOSSLESS
    }

    /** Whether everything the chip shows for this kind of file is known. */
    val isComplete: Boolean = (sampleRate ?: 0) > 0 && when (tier) {
        AudioQualityTier.UNKNOWN -> false
        AudioQualityTier.LOSSY -> (bitrate ?: 0) > 0
        AudioQualityTier.LOSSLESS, AudioQualityTier.HI_RES_LOSSLESS -> (bitDepth ?: 0) > 0
    }

    /**
     * Compact chip text: "FLAC 24/96" for lossless streams with a known bit depth, otherwise the
     * codec, bitrate and sample rate that are known ("MP3 · 320 kbps · 44.1 kHz").
     * Null when nothing is known.
     */
    fun chipLabel(): String? =
        with(chipParts) { codec + detail + rate }.takeIf { it.isNotEmpty() }

    /** [chipLabel] split where songs differ; each part brings its own separator and may be empty. */
    val chipParts: ChipParts by lazy(LazyThreadSafetyMode.NONE) { buildChipParts() }

    private fun buildChipParts(): ChipParts {
        val rate = sampleRate?.takeIf { it > 0 }
        val depth = bitDepth?.takeIf { it > 0 }
        if (baseCodecLabel != null && baseCodecLabel in LOSSLESS_CODECS && depth != null && rate != null) {
            return ChipParts(codecLabel.orEmpty(), " $depth/${formatKiloHertzNumber(rate)}", "")
        }
        val codec = codecLabel.orEmpty()
        val detail = bitrate?.takeIf { it > 0 }?.let(::formatBitrate).orEmpty()
        val rateText = rate?.let(::formatSampleRate).orEmpty()
        return ChipParts(
            codec = codec,
            detail = if (codec.isEmpty() || detail.isEmpty()) detail else CHIP_SEPARATOR + detail,
            rate = if (codec.isEmpty() && detail.isEmpty() || rateText.isEmpty()) rateText else CHIP_SEPARATOR + rateText
        )
    }

    @Immutable
    data class ChipParts(val codec: String, val detail: String, val rate: String)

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
