package com.pixel.player.data.navidrome.playback

import com.pixel.player.data.stream.LeadingId3StrippingInputStream
import com.pixel.player.data.stream.OggGranuleOffsetInputStream
import com.pixel.player.data.stream.StreamLength
import okio.Buffer
import java.io.InputStream
import kotlin.math.ceil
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
    /** The server has the file (an original, or a transcode it kept): forward the player's requests as they are. */
    data object PassThrough : TranscodedStreamMode

    /** A transcode with no way to seek in it: [StreamLength.Unknown]. */
    data object Unsized : TranscodedStreamMode

    /**
     * A transcode served as a file of [totalLength] bytes: [StreamLength.Estimated]. The song's
     * second t is at byte [audioStart] + t × [bytesPerSecond]. For MP3 and ADTS that is the
     * bitrate the player seeks by; Ogg seeking uses granule positions, which a restarted stream
     * gets shifted to the original timeline, so there the bytes only have to span the song.
     *
     * Without [canRestart] the server only serves transcodes from their start, and everything
     * before the requested byte is dropped.
     */
    data class Seekable(
        val totalLength: Long,
        val durationSeconds: Double,
        val bytesPerSecond: Double,
        val container: TranscodedStreamContainer,
        val canRestart: Boolean = true,
        val audioStart: Long = 0L
    ) : TranscodedStreamMode {

        /**
         * Where to restart the transcode for a request from byte [start], null for its beginning.
         * An Ogg stream that broke off where [cursor] stands goes on right after its last page;
         * its bytes say too little about the time, as Opus has a variable bitrate.
         */
        fun restartFor(start: Long, cursor: OggCursor? = null): TranscodeRestart? {
            if (!canRestart) return null
            val lastPage = cursor?.pageEnd?.takeIf { it.byte == start }
            val seconds = if (lastPage != null) {
                lastPage.granule.toDouble() / OggGranuleOffsetInputStream.OPUS_GRANULE_RATE
            } else {
                (start - audioStart) / bytesPerSecond
            }
            val lastSecond = ceil(durationSeconds).toInt() - 1
            val offsetSeconds = minOf(floor(seconds).toInt(), lastSecond)
            return if (offsetSeconds > 0) TranscodeRestart(offsetSeconds, lastPage?.granule ?: 0L) else null
        }

        /**
         * The answer for bytes [start]..[endInclusive] (open-ended when null), served from a
         * transcode restarted at [restart]. [cursor] follows an Ogg stream while it is read.
         * Null when [start] lies past the end.
         */
        fun answer(
            start: Long,
            endInclusive: Long?,
            restart: TranscodeRestart?,
            cursor: OggCursor = OggCursor()
        ): StreamLength.Estimated? {
            val end = minOf(endInclusive ?: Long.MAX_VALUE, totalLength - 1)
            if (start > end) return null
            val offsetSeconds = restart?.offsetSeconds ?: 0
            val skipBytes = when {
                restart == null -> start
                container == TranscodedStreamContainer.OGG -> 0L
                else -> (start - audioStart - offsetSeconds * bytesPerSecond).toLong()
            }
            return StreamLength.Estimated(
                start = start,
                bytes = end - start + 1,
                total = totalLength,
                isPartial = start > 0 || endInclusive != null,
                songSeconds = durationSeconds,
                skipBytes = skipBytes,
                transform = { input ->
                    if (container == TranscodedStreamContainer.OGG) cursor.moveTo(start - skipBytes)
                    transform(input, restart, cursor::onPage)
                },
                secondsLeft = { sentBytes ->
                    durationSeconds - when (container) {
                        TranscodedStreamContainer.OGG ->
                            (cursor.pageEnd?.granule ?: 0L).toDouble() / OggGranuleOffsetInputStream.OPUS_GRANULE_RATE
                        TranscodedStreamContainer.MP3, TranscodedStreamContainer.ADTS ->
                            (start + sentBytes - audioStart) / bytesPerSecond
                    }
                }
            )
        }

        private fun transform(
            input: InputStream,
            restart: TranscodeRestart?,
            onPage: (page: ByteArray, granule: Long?) -> Unit
        ): InputStream = when (container) {
            TranscodedStreamContainer.OGG -> OggGranuleOffsetInputStream(
                input = input,
                granuleOffset = (restart?.offsetSeconds ?: 0) * OggGranuleOffsetInputStream.OPUS_GRANULE_RATE,
                afterGranule = restart?.afterGranule ?: 0L,
                onPage = onPage
            )
            TranscodedStreamContainer.MP3 -> if (restart == null) input else LeadingId3StrippingInputStream(input)
            // ADTS frames carry no timestamps; the extractor resynchronises on the next frame.
            TranscodedStreamContainer.ADTS -> input
        }

        /**
         * The page that answers a request for the last bytes of an Ogg stream, null for any other
         * request. The player reads the song's length from the last page before it starts to play,
         * and [durationSeconds] says as much as another transcode of the song's end would.
         */
        fun endPageFor(start: Long): ByteArray? {
            val isStreamEnd = container == TranscodedStreamContainer.OGG &&
                totalLength > MIN_PAGES_WITH_END * OggGranuleOffsetInputStream.MAX_PAGE_SIZE &&
                start >= totalLength - OggGranuleOffsetInputStream.MAX_PAGE_SIZE
            if (!isStreamEnd) return null
            return OggGranuleOffsetInputStream.endPage(
                (durationSeconds * OggGranuleOffsetInputStream.OPUS_GRANULE_RATE).toLong()
            )
        }

        private companion object {
            /** In a shorter stream the last bytes can still hold audio. */
            const val MIN_PAGES_WITH_END = 4L
        }
    }
}

/** A transcode started [offsetSeconds] into the song, without the Ogg pages up to [afterGranule]. */
data class TranscodeRestart(val offsetSeconds: Int, val afterGranule: Long = 0L)

/** The end of a served Ogg page: its position in the served stream and its granule position. */
data class OggPageEnd(val byte: Long, val granule: Long)

/**
 * Follows an Ogg stream while it is served, and keeps the latest pages. When the stream has to be
 * given up, the player hasn't got all of them, and only their very bytes can take it to the end
 * of the page it is in: the server's next transcode has other packets.
 */
class OggCursor {
    /** The byte of the served stream that comes next. */
    var position = 0L
        private set
    var pageEnd: OggPageEnd? = null
        private set
    private val pages = ArrayDeque<ByteArray>()
    private var keptBytes = 0L

    /** Continues at [byte], which drops the kept pages unless the stream is there already. */
    fun moveTo(byte: Long) {
        if (byte == position) return
        position = byte
        pageEnd = null
        pages.clear()
        keptBytes = 0L
    }

    fun onPage(page: ByteArray, granule: Long?) {
        position += page.size
        if (granule != null) pageEnd = OggPageEnd(position, granule)
        pages.addLast(page)
        keptBytes += page.size
        while (keptBytes - pages.first().size >= MIN_KEPT_BYTES) keptBytes -= pages.removeFirst().size
    }

    /** Whether the kept pages reach back to [start]. */
    fun holds(start: Long): Boolean = start in (position - keptBytes)..position

    /** The kept bytes from [start], which the cursor [holds], up to its position. */
    fun bytesFrom(start: Long): ByteArray {
        val kept = Buffer()
        pages.forEach { kept.write(it) }
        kept.skip(start - (position - keptBytes))
        return kept.readByteArray()
    }

    fun copy(): OggCursor = OggCursor().also {
        it.position = position
        it.pageEnd = pageEnd
        it.pages.addAll(pages)
        it.keptBytes = keptBytes
    }

    private companion object {
        /** Ktor holds up to 1 MB between the proxy and the player, and loses it with the connection. */
        const val MIN_KEPT_BYTES = 2 * 1024 * 1024L
    }
}

/**
 * Ogg Opus is variable bitrate and overshoots the one asked for by a third on some music. The
 * room only costs zeros sent over the loopback.
 */
private const val OGG_LENGTH_HEADROOM = 2.0

/** The encoder's bitrate is an average, met within a fraction of a percent. */
private const val ADTS_LENGTH_HEADROOM = 1.01

/** ADTS frames per second at 48 kHz, when the stream itself doesn't tell. */
private const val DEFAULT_ADTS_FRAMES_PER_SECOND = 48_000 / 1_024.0

/** Encoders add a few frames of padding. */
private const val EXTRA_SECONDS = 0.2

/** The library's durations are whole seconds, rounded down. */
private const val EXTRA_SECONDS_FOR_ROUNDED_DURATION = 1.2

/**
 * Decides from the first upstream answer how a song's stream is served. A transcode is told from a
 * file the server has by the requested container, status 200 and no `Accept-Ranges: bytes`. Its
 * length comes from the duration and the bitrate, and is rather too long than too short: what is
 * missing gets filled up, but what is too much would be cut off the end of the song.
 *
 * [measureBitRate] reads the actual bitrate from the first frames of the answer.
 */
fun decideTranscodedStreamMode(
    profile: NavidromeTranscodeProfile,
    canRestart: Boolean,
    upstreamStatus: Int,
    acceptRanges: String?,
    contentType: String?,
    contentDurationSeconds: Double?,
    songDurationMs: Long?,
    measureBitRate: (TranscodedStreamContainer) -> StreamBitRate?
): TranscodedStreamMode {
    if (profile.isOriginal || upstreamStatus != 200) return TranscodedStreamMode.PassThrough
    if (acceptRanges?.contains("bytes", ignoreCase = true) == true) return TranscodedStreamMode.PassThrough
    val container = TranscodedStreamContainer.fromContentType(contentType)
    if (container == null || container != TranscodedStreamContainer.forFormat(profile.format)) {
        return TranscodedStreamMode.PassThrough
    }
    // Finding a time in an Ogg stream takes several reads, each of which would start over.
    if (container == TranscodedStreamContainer.OGG && !canRestart) return TranscodedStreamMode.Unsized

    val exactSeconds = contentDurationSeconds?.takeIf { it > 0.0 && it.isFinite() }
    val seconds = exactSeconds
        ?: songDurationMs?.takeIf { it > 0L }?.div(1000.0)
        ?: return TranscodedStreamMode.Unsized
    val longestSeconds = seconds + if (exactSeconds != null) EXTRA_SECONDS else EXTRA_SECONDS_FOR_ROUNDED_DURATION

    val requestedRate = profile.bitRateKbps * 125.0
    val measured = measureBitRate(container)
    val audioStart = measured?.audioStart ?: 0L
    fun seekable(totalLength: Double, bytesPerSecond: Double) = TranscodedStreamMode.Seekable(
        totalLength = totalLength.toLong(),
        durationSeconds = seconds,
        bytesPerSecond = bytesPerSecond,
        container = container,
        canRestart = canRestart,
        audioStart = audioStart
    )
    return when (container) {
        TranscodedStreamContainer.OGG -> {
            val totalLength = seconds * requestedRate * OGG_LENGTH_HEADROOM
            seekable(totalLength, bytesPerSecond = totalLength / seconds)
        }
        TranscodedStreamContainer.MP3 -> {
            val bytesPerSecond = measured?.bytesPerSecond ?: requestedRate
            // A server-side player setting can cap the bitrate below the one asked for.
            val longestRate = if (measured?.isConstant == true) bytesPerSecond else max(bytesPerSecond, requestedRate)
            seekable(audioStart + longestSeconds * longestRate, bytesPerSecond)
        }
        TranscodedStreamContainer.ADTS -> {
            val framesPerSecond = measured?.framesPerSecond ?: DEFAULT_ADTS_FRAMES_PER_SECOND
            val requestedWithHeaders = requestedRate + framesPerSecond * StreamBitRate.ADTS_HEADER_SIZE
            val bytesPerSecond = measured?.bytesPerSecond ?: requestedWithHeaders
            val longestRate = max(bytesPerSecond, requestedWithHeaders) * ADTS_LENGTH_HEADROOM
            seekable(audioStart + longestSeconds * longestRate, bytesPerSecond)
        }
    }
}
