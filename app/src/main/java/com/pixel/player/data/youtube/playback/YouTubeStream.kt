package com.pixel.player.data.youtube.playback

import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One audio file of a song, and where it can be read for a while. */
data class YouTubeStream(
    val url: String,
    /** YouTube's number for the format. */
    val itag: Int,
    /** Of the container, such as `audio/webm`. */
    val mimeType: String,
    /** Such as `opus` or `mp4a.40.2`. */
    val codec: String,
    val bitrate: Int,
    val contentLength: Long,
    /** How much louder than YouTube's target the song is. */
    val loudnessDb: Float?,
    /** How long [url] works, from the moment YouTube answered. */
    val expiresInMs: Long,
    /** Name of the client that got [url]. */
    val client: String,
) {
    /** Whether a position in [other] is at the same byte here. */
    fun isSameFile(other: YouTubeStream): Boolean = itag == other.itag && contentLength == other.contentLength

    /**
     * The `Range` header for the next piece from byte [start] on, up to byte [end] at most. YouTube
     * sends a request without a range, or for more than about 11 MB, no faster than a song plays.
     */
    fun pieceFrom(start: Long, end: Long = contentLength - 1): String =
        "bytes=$start-${minOf(end, start + PIECE_BYTES - 1)}"

    internal companion object {
        const val PIECE_BYTES = 8L * 1024 * 1024
    }
}

/** Formats from best to worst for each quality. 774 and 141 need a subscription today. */
private val ITAGS = mapOf(
    YouTubeAudioQuality.LOW to listOf(249, 139, 250, 140, 251),
    YouTubeAudioQuality.MEDIUM to listOf(250, 140, 251, 249, 139),
    YouTubeAudioQuality.HIGH to listOf(774, 141, 251, 140, 250, 249, 139),
)

/** The bitrate that decides between formats this version does not know. */
private fun YouTubeAudioQuality.targetBitrate(): Long = when (this) {
    YouTubeAudioQuality.LOW -> 50_000L
    YouTubeAudioQuality.MEDIUM -> 128_000L
    YouTubeAudioQuality.HIGH -> Int.MAX_VALUE.toLong()
}

/** The stream for [quality] among those whose codec the device [canPlay]; null without any. */
internal fun List<YouTubeStream>.bestFor(quality: YouTubeAudioQuality, canPlay: (codec: String) -> Boolean): YouTubeStream? {
    val playable = filter { canPlay(it.codec) }
    return ITAGS.getValue(quality).firstNotNullOfOrNull { itag -> playable.find { it.itag == itag } }
        ?: playable.minByOrNull { abs(quality.targetBitrate() - it.bitrate) }
}

/**
 * The audio files in [answer], what the player endpoint said to the client called [client].
 *
 * @throws YouTubeException when there are none.
 */
internal fun streamsIn(answer: JsonObject, client: String): List<YouTubeStream> {
    val playability = answer.objectAt("playabilityStatus")
        ?: throw YouTubeException(YouTubeProblem.CHANGED, "$client: no playability status")
    val status = playability.text("status")
    if (status != "OK") throw refusal(playability, client, status)

    val data = answer.objectAt("streamingData")
    val expiresInMs = (data?.text("expiresInSeconds")?.toLongOrNull() ?: DEFAULT_EXPIRY_SECONDS) * 1_000L
    val songLoudnessDb = answer.objectAt("playerConfig")?.objectAt("audioConfig")?.text("loudnessDb")?.toFloatOrNull()
    val formats = (data?.get("adaptiveFormats") as? JsonArray).orEmpty()
        .filterIsInstance<JsonObject>()
        // A second version of the song with its dynamics compressed.
        .filterNot { it.text("isDrc") == "true" }
    val (original, dubbed) = formats.partition { format ->
        format.objectAt("audioTrack")?.let { it.text("audioIsDefault") == "true" } ?: true
    }
    val streams = original.ifEmpty { dubbed }.mapNotNull { format ->
        val (mimeType, codec) = AUDIO_TYPE.matchEntire(format.text("mimeType").orEmpty())?.destructured
            ?: return@mapNotNull null
        YouTubeStream(
            url = format.text("url") ?: return@mapNotNull null,
            itag = format.text("itag")?.toIntOrNull() ?: return@mapNotNull null,
            mimeType = mimeType,
            codec = codec,
            bitrate = format.text("averageBitrate")?.toIntOrNull() ?: format.text("bitrate")?.toIntOrNull() ?: 0,
            contentLength = format.text("contentLength")?.toLongOrNull() ?: return@mapNotNull null,
            loudnessDb = format.text("loudnessDb")?.toFloatOrNull() ?: songLoudnessDb,
            expiresInMs = expiresInMs,
            client = client,
        )
    }
    if (streams.isNotEmpty()) return streams
    if (answer.objectAt("videoDetails")?.text("isLive") == "true") {
        throw YouTubeException(YouTubeProblem.UNAVAILABLE, "")
    }
    throw YouTubeException(YouTubeProblem.CHANGED, "$client: no audio addresses")
}

/** The message of [YouTubeProblem.UNAVAILABLE] is YouTube's reason in the user's language, or empty. */
private fun refusal(playability: JsonObject, client: String, status: String?): YouTubeException {
    val message = ((playability["messages"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull
    // A private or age-restricted video asks for a login as well, but says why.
    val isBotCheck = status == "LOGIN_REQUIRED" && message == null && "desktopLegacyAgeGateReason" !in playability
    return if (isBotCheck) {
        YouTubeException(YouTubeProblem.BLOCKED, "$client: bot check")
    } else {
        YouTubeException(YouTubeProblem.UNAVAILABLE, (message ?: playability.text("reason")).orEmpty())
    }
}

private val AUDIO_TYPE = Regex("""(audio/[\w.+-]+); *codecs="([^"]+)"""")
private const val DEFAULT_EXPIRY_SECONDS = 3_600L

private fun JsonObject.objectAt(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
