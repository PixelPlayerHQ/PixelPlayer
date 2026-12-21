package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.lostf1sh.pixelplayeross.data.stream.LeadingId3StrippingInputStream
import com.lostf1sh.pixelplayeross.data.stream.OggGranuleOffsetInputStream
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** Container of a transcoded Subsonic stream, from its `Content-Type`. */
enum class TranscodedStreamContainer {
    OGG,
    MP3,
    ADTS;

    companion object {
        fun fromContentType(contentType: String?): TranscodedStreamContainer? =
            when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
                "audio/ogg", "audio/opus", "application/ogg" -> OGG
                "audio/mpeg", "audio/mp3", "audio/mpeg3", "audio/x-mpeg" -> MP3
                "audio/aac", "audio/aacp", "audio/x-aac", "audio/adts" -> ADTS
                else -> null
            }

        /** Navidrome's default transcodings: opus to Ogg, aac to ADTS. */
        fun forFormat(format: NavidromeStreamFormat): TranscodedStreamContainer? = when (format) {
            NavidromeStreamFormat.OPUS -> OGG
            NavidromeStreamFormat.MP3 -> MP3
            NavidromeStreamFormat.AAC -> ADTS
            NavidromeStreamFormat.ORIGINAL -> null
        }
    }
}

/** How the stream proxy serves one song's stream, decided from the first upstream answer. */
sealed interface TranscodedStreamMode {
    /** Forward the player's requests (and `Range`) unchanged: an original file, or no way to seek. */
    data object PassThrough : TranscodedStreamMode

    /**
     * A transcode served as a file of [totalLength] bytes covering [durationSeconds]. Byte N maps
     * linearly to second N / [bytesPerSecond], which matches the player's constant-bitrate
     * seeking for MP3/ADTS; Ogg seeking uses granule positions, which the restarted stream gets
     * shifted to the original timeline.
     */
    data class Seekable(
        val totalLength: Long,
        val durationSeconds: Double,
        val container: TranscodedStreamContainer
    ) : TranscodedStreamMode {
        val bytesPerSecond: Double
            get() = totalLength / durationSeconds

        /** Whole seconds to restart the transcode at for a request starting at byte [start]. */
        fun offsetSecondsFor(start: Long): Int = floor(start / bytesPerSecond).toInt().coerceAtLeast(0)

        /**
         * The response for bytes [start]..[endInclusive] (open-ended when null), served from a
         * transcode restarted at [offsetSeconds], or from the start (skipping [start] bytes) when
         * null. Null when [start] lies past the end.
         */
        fun shape(start: Long, endInclusive: Long?, offsetSeconds: Int?): ResponseShape? {
            val end = minOf(endInclusive ?: (totalLength - 1), totalLength - 1)
            if (start > end) return null
            val partial = start > 0 || endInclusive != null
            return ResponseShape(
                partial = partial,
                contentLength = end - start + 1,
                contentRange = if (partial) "bytes $start-$end/$totalLength" else null,
                skipBytes = if (offsetSeconds == null) start else 0L,
                transform = offsetSeconds?.let { seconds -> restartTransform(seconds) }
            )
        }

        private fun restartTransform(offsetSeconds: Int): (InputStream) -> InputStream = when (container) {
            TranscodedStreamContainer.OGG -> { input ->
                OggGranuleOffsetInputStream(input, offsetSeconds * OggGranuleOffsetInputStream.OPUS_GRANULE_RATE)
            }
            TranscodedStreamContainer.MP3 -> { input -> LeadingId3StrippingInputStream(input) }
            // ADTS frames carry no timestamps; the extractor resynchronises on the next frame.
            TranscodedStreamContainer.ADTS -> { input -> input }
        }
    }

    class ResponseShape(
        val partial: Boolean,
        val contentLength: Long,
        val contentRange: String?,
        val skipBytes: Long,
        val transform: ((InputStream) -> InputStream)?
    )
}

/** Ogg Opus is variable bitrate: room so a louder-than-average track isn't cut short. */
private const val OGG_LENGTH_HEADROOM = 1.25

/**
 * Decides from the first upstream answer whether a song's stream can be served seekable.
 * Requires a transcoding profile, a server with `transcodeOffset`, a 200 answer without
 * `Accept-Ranges: bytes` (which would mean the server sent the original file), the container of
 * the requested format and a known duration.
 */
fun decideTranscodedStreamMode(
    profile: NavidromeTranscodeProfile,
    offsetSupported: Boolean,
    upstreamStatus: Int,
    acceptRanges: String?,
    contentType: String?,
    contentLength: Long?,
    contentDurationSeconds: Double?,
    songDurationMs: Long?
): TranscodedStreamMode {
    if (profile.isOriginal || !offsetSupported || upstreamStatus != 200) return TranscodedStreamMode.PassThrough
    if (acceptRanges?.contains("bytes", ignoreCase = true) == true) return TranscodedStreamMode.PassThrough
    val container = TranscodedStreamContainer.fromContentType(contentType)
        ?: return TranscodedStreamMode.PassThrough
    if (container != TranscodedStreamContainer.forFormat(profile.format)) return TranscodedStreamMode.PassThrough
    val durationSeconds = contentDurationSeconds?.takeIf { it > 0.0 && it.isFinite() }
        ?: songDurationMs?.takeIf { it > 0L }?.div(1000.0)
        ?: return TranscodedStreamMode.PassThrough
    val kbps = effectiveBitRateKbps(profile.bitRateKbps, contentLength, durationSeconds)
    val nominal = (durationSeconds * kbps * 125).toLong()
    val total = if (container == TranscodedStreamContainer.OGG) {
        max(contentLength ?: 0L, (nominal * OGG_LENGTH_HEADROOM).toLong())
    } else {
        nominal
    }
    if (total <= 0L) return TranscodedStreamMode.PassThrough
    return TranscodedStreamMode.Seekable(total, durationSeconds, container)
}

/**
 * The bitrate the server actually transcodes at. Its estimated length is duration × bitrate / 8
 * (Navidrome counts kilobits of 1024, others 1000); a value far from [requestedKbps] means a
 * server-side player setting capped it, and then the standard bitrate either reading lands on
 * most closely is taken.
 */
internal fun effectiveBitRateKbps(requestedKbps: Int, contentLength: Long?, durationSeconds: Double): Int {
    if (contentLength == null || contentLength <= 0L) return requestedKbps
    val readings = listOf(
        contentLength * 8 / (durationSeconds * 1000),
        contentLength * 8 / (durationSeconds * 1024)
    )
    if (readings.any { abs(it - requestedKbps) <= requestedKbps * 0.1 }) return requestedKbps
    return readings
        .map { reading -> STANDARD_BITRATES_KBPS.minBy { abs(it - reading) }.let { it to abs(it - reading) } }
        .minBy { it.second }
        .first
}

private val STANDARD_BITRATES_KBPS = listOf(32, 48, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
