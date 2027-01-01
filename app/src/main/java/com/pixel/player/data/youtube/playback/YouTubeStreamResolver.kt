package com.pixel.player.data.youtube.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.innertube.InnerTubeClient
import com.pixel.player.data.youtube.innertube.InnerTubeClientInfo
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import timber.log.Timber

/** Which audio codecs this device plays, with its own decoders or with FFmpeg. */
@Singleton
class YouTubeAudioDecoders @Inject constructor() {
    private val known = ConcurrentHashMap<String, Boolean>()

    @OptIn(UnstableApi::class)
    fun canPlay(codec: String): Boolean = known.getOrPut(codec) {
        val mimeType = MimeTypes.getMediaMimeType(codec) ?: return@getOrPut false
        val hasPlatformDecoder = try {
            MediaCodecUtil.getDecoderInfos(mimeType, /* secure= */ false, /* tunneling= */ false).isNotEmpty()
        } catch (e: MediaCodecUtil.DecoderQueryException) {
            Timber.w(e, "Could not list the decoders for %s", mimeType)
            false
        }
        hasPlatformDecoder || FfmpegLibrary.supportsFormat(mimeType)
    }
}

/**
 * Finds the audio of a YouTube video: asks the clients of [YOUTUBE_STREAM_CLIENTS] one after the
 * other until one gets an address. Keeps nothing but which client to ask last; see
 * [YouTubeStreamProxy] for the addresses in use.
 */
@Singleton
class YouTubeStreamResolver @Inject constructor(
    private val innerTube: dagger.Lazy<InnerTubeClient>,
    private val preferences: YouTubeMusicPreferences,
    private val decoders: YouTubeAudioDecoders,
) {
    /** Clients whose addresses did not work, until when they are asked last. The latest of them is the very last. */
    private val askedLastUntilMs = ConcurrentHashMap<String, Long>()

    @VisibleForTesting
    internal var elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime

    /**
     * The audio of [videoId] in [quality]. With [sameAs], a stream of that same file when any
     * client offers it whose addresses work, and another one only when none does.
     *
     * @throws YouTubeException when no client gets an address.
     */
    suspend fun resolve(videoId: String, quality: YouTubeAudioQuality, sameAs: YouTubeStream? = null): YouTubeStream {
        ensureEnabled()
        var otherFile: YouTubeStream? = null
        var failure: YouTubeException? = null
        for (client in YOUTUBE_STREAM_CLIENTS.sortedBy(::askedLastUntil)) {
            // Its address for the same file would be refused again.
            if (otherFile != null && askedLastUntil(client) > 0L) break
            val streams = try {
                ask(client, videoId)
            } catch (e: YouTubeException) {
                if (e.problem == YouTubeProblem.OFFLINE) throw e
                Timber.w("YouTube client %s has no stream for %s: %s %s", client.name, videoId, e.problem, e.message)
                failure = failure.orMoreTelling(e)
                continue
            }
            if (sameAs != null) streams.find(sameAs::isSameFile)?.let { return it }
            val best = streams.bestFor(quality, decoders::canPlay)
            when {
                best == null -> Timber.w("This device plays none of the formats of %s", videoId)
                sameAs == null -> return best
                otherFile == null -> otherFile = best
            }
        }
        return otherFile ?: throw failure ?: YouTubeException(YouTubeProblem.CHANGED, "No playable format")
    }

    /** @throws YouTubeException while the beta is off. To be called before anything is asked of YouTube. */
    suspend fun ensureEnabled() {
        if (!preferences.enabled.first()) throw YouTubeException(YouTubeProblem.UNAVAILABLE, YOUTUBE_TURNED_OFF)
    }

    /** The audio to download: what the user wants to hear where data costs nothing. */
    suspend fun resolveForDownload(videoId: String): YouTubeStream = resolve(videoId, preferences.wifiQuality.first())

    /** Gets a new visitor, after YouTube refused an address it had given to the current one. */
    suspend fun replaceVisitor() {
        innerTube.get().refreshVisitorData()
    }

    /** Asks the others first for a while, after the addresses of [client] were refused. */
    fun askLast(client: String) {
        askedLastUntilMs[client] = elapsedRealtimeMs() + ASK_LAST_MS
    }

    /** 0 for a client with nothing against it. */
    private fun askedLastUntil(client: InnerTubeClientInfo): Long =
        askedLastUntilMs[client.name]?.takeIf { elapsedRealtimeMs() < it } ?: 0L

    /** One retry with a new visitor: YouTube turns some away, with an error or with an empty answer. */
    private suspend fun ask(client: InnerTubeClientInfo, videoId: String): List<YouTubeStream> = try {
        askOnce(client, videoId)
    } catch (e: YouTubeException) {
        if (e.problem != YouTubeProblem.BLOCKED && e.problem != YouTubeProblem.CHANGED) throw e
        replaceVisitor()
        askOnce(client, videoId)
    }

    private suspend fun askOnce(client: InnerTubeClientInfo, videoId: String): List<YouTubeStream> {
        val body = buildJsonObject {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        return streamsIn(innerTube.get().post("player", client, body), client.name)
    }

    /** What is wrong with the song says more than a client that was turned away, and that more than one that broke. */
    private fun YouTubeException?.orMoreTelling(other: YouTubeException): YouTubeException = when {
        this == null -> other
        problem == YouTubeProblem.UNAVAILABLE -> if (message.isNullOrEmpty() && other.problem == problem) other else this
        other.problem == YouTubeProblem.UNAVAILABLE || problem == YouTubeProblem.CHANGED -> other
        else -> this
    }

    private companion object {
        const val ASK_LAST_MS = 10 * 60_000L
    }
}
