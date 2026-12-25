package com.pixel.player.data.stream

import okhttp3.Response
import java.io.InputStream

/**
 * How much data the answer to a stream request holds. It decides whether the player can seek, what
 * the end of the data means and how a broken stream goes on, so the stream proxies and the
 * player's data source both go by it.
 */
sealed interface StreamLength {
    /**
     * The sender knows the length and answers ranges itself. Data that stops short of [bytes] is a
     * broken connection, and the player asks for the rest.
     */
    data class Exact(val bytes: Long) : StreamLength

    /**
     * A transcode that is still being made, so the server can only guess its size. The proxy
     * promises the player a length of its own and keeps it: the stream is cut at [bytes], or
     * filled up with zeros, which every extractor skips. A range is answered from a transcode
     * restarted at that point, and so is a connection that breaks.
     *
     * The answer holds [bytes] bytes from byte [start] of a stream of [total], taken from the
     * upstream body after [transform] and after dropping its first [skipBytes].
     *
     * @property songSeconds How long the song is. [total] stands for more, to have room for all of it.
     * @property secondsLeft Seconds of the song still to come once so many bytes were sent.
     */
    class Estimated(
        val start: Long,
        val bytes: Long,
        val total: Long,
        val isPartial: Boolean,
        val songSeconds: Double,
        val skipBytes: Long = 0L,
        val transform: (InputStream) -> InputStream = { it },
        val secondsLeft: (sentBytes: Long) -> Double = { Double.MAX_VALUE }
    ) : StreamLength {
        val endInclusive: Long
            get() = start + bytes - 1

        val contentRange: String?
            get() = if (isPartial) "bytes $start-$endInclusive/$total" else null
    }

    /** The player is told no length: it can't seek, and the song ends where the data ends. */
    data object Unknown : StreamLength

    companion object {
        /** The song's length in seconds, on the stream proxy's answers of [Estimated] length. */
        const val SONG_SECONDS_HEADER = "X-Content-Duration"

        private val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/.*")

        /** The length [response] declares for its body, in `Content-Length` or else in `Content-Range`. */
        fun of(response: Response): StreamLength {
            val bodyLength = response.body.contentLength()
            if (bodyLength >= 0L) return Exact(bodyLength)
            val (first, last) = response.header("Content-Range")
                ?.let(CONTENT_RANGE::matchEntire)
                ?.destructured
                ?: return Unknown
            val firstByte = first.toLongOrNull() ?: return Unknown
            val lastByte = last.toLongOrNull() ?: return Unknown
            return if (lastByte >= firstByte) Exact(lastByte - firstByte + 1) else Unknown
        }
    }
}
