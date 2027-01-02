package com.pixel.player.desktop.lyrics

import com.pixel.player.data.network.lyrics.LyricsfileParser
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.server.Http
import com.pixel.player.desktop.server.HttpFailure
import com.pixel.player.desktop.server.HttpProblem
import com.pixel.player.desktop.server.HttpRequest
import dev.nucleusframework.core.runtime.NucleusApp
import java.io.IOException
import java.net.URLEncoder
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One entry of LRCLIB: the lyrics of one recording, as somebody uploaded them. [duration] is in seconds. */
@Serializable
internal data class LrcLibRecord(
    val id: Long = 0,
    @SerialName("trackName") val title: String = "",
    val artistName: String = "",
    val albumName: String = "",
    val duration: Double = 0.0,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
    val lyricsfile: String? = null,
) {
    /** With a time for each word if the entry has those, else for each line, else without. Null for an instrumental. */
    val text: String? by lazy(LazyThreadSafetyMode.NONE) {
        timedLyricsfile ?: syncedLyrics?.takeIf { it.isNotBlank() } ?: plainLyrics?.takeIf { it.isNotBlank() }
    }
    val hasLyrics: Boolean get() = text != null
    val isSynced: Boolean by lazy(LazyThreadSafetyMode.NONE) { timedLyricsfile != null || !syncedLyrics.isNullOrBlank() }
    private val timedLyricsfile: String? by lazy(LazyThreadSafetyMode.NONE) { LyricsfileParser.toEnhancedLrc(lyricsfile) }
}

/** LRCLIB did not answer. That says nothing about a song. */
internal class LrcLibFailure(val isOffline: Boolean, cause: Throwable? = null) : IOException("No answer from LRCLIB", cause)

/** Asks lrclib.net, which is free and run by volunteers: one request at a time, with a pause between two. */
internal class LrcLib(private val http: Http, private val address: String) {
    private val turn = Mutex()
    private var mayAskAt: TimeMark? = null

    suspend fun search(request: LyricsMatching.Request): List<LrcLibRecord> = turn.withLock {
        mayAskAt?.let { delay((-it.elapsedNow()).coerceAtMost(LONGEST_WAIT)) }
        if (mayAskAt?.hasPassedNow() == false) throw LrcLibFailure(isOffline = false)
        val query = listOf("q" to request.query, "track_name" to request.title, "artist_name" to request.artist)
            .mapNotNull { (name, value) -> value?.let { "$name=${URLEncoder.encode(it, Charsets.UTF_8)}" } }
            .joinToString("&")
        val answer = try {
            http.send(HttpRequest("$address/api/search?$query", headers = Headers, timeoutSeconds = TIMEOUT_S))
        } catch (e: HttpFailure) {
            throw LrcLibFailure(isOffline = e.problem == HttpProblem.Offline, e)
        } finally {
            mayAskAt = TimeSource.Monotonic.markNow() + PAUSE
        }
        if (answer.status == TOO_MANY) {
            val wait = answer.headers["retry-after"]?.trim()?.toLongOrNull() ?: DEFAULT_RETRY_S
            mayAskAt = TimeSource.Monotonic.markNow() + wait.seconds
        }
        if (answer.status == NOT_FOUND) return emptyList()
        if (!answer.isSuccess) throw LrcLibFailure(isOffline = false)
        try {
            format.decodeFromString(ListSerializer(LrcLibRecord.serializer()), answer.text()).distinctBy { it.id }
        } catch (e: SerializationException) {
            // A page of the network in between, most likely.
            throw LrcLibFailure(isOffline = false, e)
        }
    }

    private companion object {
        val PAUSE = 300.milliseconds
        /** As long as somebody would wait. After a longer block the next request fails at once. */
        val LONGEST_WAIT = 2.seconds
        const val DEFAULT_RETRY_S = 60L
        const val TIMEOUT_S = 15
        const val TOO_MANY = 429
        const val NOT_FOUND = 404
        val Headers = mapOf(
            "User-Agent" to "PixelPlayer/${NucleusApp.version ?: "dev"} (${Host.current.label}; https://github.com/PixelPlayerHQ/PixelPlayer)",
            "Accept" to "application/json",
        )
        val format = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
