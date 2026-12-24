package com.pixel.player.data.musicbrainz

import android.os.SystemClock
import com.pixel.player.BuildConfig
import com.pixel.player.utils.splitUntaggedTitle
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

data class MusicBrainzMatch(
    val recordingId: String,
    val releaseId: String?,
    val artistId: String?,
    val title: String,
    val artist: String,
    val album: String,
    val year: Int,
    val durationMs: Long?,
    /** How well the match fits, from 0 to 100. */
    val score: Int,
    val disambiguation: String?
)

@Singleton
class MusicBrainzApiService @Inject constructor(
    baseClient: OkHttpClient
) {
    private val client = baseClient.newBuilder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "PixelPlayer/${BuildConfig.VERSION_NAME} " +
                            "(https://github.com/PixelPlayerHQ/PixelPlayer)"
                    )
                    .header("Accept", "application/json")
                    .build()
            )
        }
        .build()
    private val requestMutex = Mutex()
    private var lastRequestStartedAt = 0L

    /** Null [artist] or [album]: the song has no such tag. */
    suspend fun searchRecording(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long?
    ): List<MusicBrainzMatch> = requestMutex.withLock {
        val elapsed = SystemClock.elapsedRealtime() - lastRequestStartedAt
        if (elapsed in 0 until MIN_REQUEST_INTERVAL_MS) {
            delay(MIN_REQUEST_INTERVAL_MS - elapsed)
        }
        lastRequestStartedAt = SystemClock.elapsedRealtime()

        val untagged = if (artist == null) splitUntaggedTitle(title) else null
        val query = buildRecordingQuery(title, artist, album, durationMs)
        // Many artists record a song of the same name, and all of them score alike.
        val candidates = if (artist == null && untagged == null) MAX_CANDIDATES_BY_TITLE else MAX_CANDIDATES
        val url = API_ROOT.toHttpUrl().newBuilder()
            .addPathSegment("recording")
            .addQueryParameter("query", query)
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", candidates.toString())
            .build()

        parseSearchResponse(
            json = JSONObject(fetch(Request.Builder().url(url).get().build())),
            expectedTitle = untagged?.second ?: title,
            expectedArtist = artist ?: untagged?.first,
            expectedAlbum = album,
            expectedDurationMs = durationMs
        ).take(MAX_RESULTS)
    }

    private suspend fun fetch(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) = continuation.resumeWith(
                runCatching {
                    response.use {
                        check(it.isSuccessful) { "MusicBrainz returned HTTP ${it.code}" }
                        it.body.string()
                    }
                }
            )
        })
    }

    companion object {
        private const val API_ROOT = "https://musicbrainz.org/ws/2/"
        private const val MAX_RESULTS = 8
        private const val MAX_CANDIDATES = 25
        private const val MAX_CANDIDATES_BY_TITLE = 100
        private const val MIN_REQUEST_INTERVAL_MS = 1_100L
        private const val UNTAGGED_DURATION_TOLERANCE_MS = 10_000L

        internal fun buildRecordingQuery(
            title: String,
            artist: String?,
            album: String?,
            durationMs: Long?
        ): String {
            fun field(name: String, value: String) = "$name:\"${escapeLucene(value)}\""

            if (artist != null) {
                // The album only ranks: a file without an album tag has its folder's name here.
                return listOfNotNull(
                    "+${field("recording", title)}",
                    "+${field("artist", artist)}",
                    album?.let { field("release", it) }
                ).joinToString(" ")
            }

            val readings = mutableListOf(field("recording", title))
            splitUntaggedTitle(title)?.let { (first, second) ->
                readings += "(+${field("recording", second)} +${field("artist", first)})"
                readings += "(+${field("recording", first)} +${field("artist", second)})"
            }
            val length = durationMs?.let {
                val from = (it - UNTAGGED_DURATION_TOLERANCE_MS).coerceAtLeast(0L)
                " +dur:[$from TO ${it + UNTAGGED_DURATION_TOLERANCE_MS}]"
            }.orEmpty()
            return "+(${readings.joinToString(" ")})$length"
        }

        private fun escapeLucene(value: String): String = buildString(value.length) {
            value.trim().forEach { char ->
                if (char in LUCENE_SPECIAL_CHARS) append('\\')
                append(char)
            }
        }

        private val LUCENE_SPECIAL_CHARS = setOf(
            '+', '-', '&', '|', '!', '(', ')', '{', '}', '[', ']', '^', '"', '~', '*', '?', ':', '\\', '/'
        )

        internal fun parseSearchResponse(
            json: JSONObject,
            expectedTitle: String,
            expectedArtist: String?,
            expectedAlbum: String?,
            expectedDurationMs: Long?
        ): List<MusicBrainzMatch> {
            val recordings = json.optJSONArray("recordings") ?: JSONArray()
            return (0 until recordings.length()).mapNotNull { index ->
                val recording = recordings.optJSONObject(index) ?: return@mapNotNull null
                val recordingId = recording.optString("id").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val title = recording.optString("title").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val credits = recording.optJSONArray("artist-credit")
                val artist = artistCreditName(credits).ifBlank { "Unknown Artist" }
                val firstArtist = credits?.optJSONObject(0)?.optJSONObject("artist")
                val artistId = firstArtist?.optString("id")?.takeIf { it.isNotBlank() }
                val releases = recording.optJSONArray("releases")
                val release = chooseRelease(releases, expectedAlbum)
                val releaseId = release?.optString("id")?.takeIf { it.isNotBlank() }
                val album = release?.optString("title")?.takeIf { it.isNotBlank() }
                    ?: expectedAlbum.orEmpty()
                val date = recording.optString("first-release-date")
                    .ifBlank { release?.optString("date").orEmpty() }
                val year = date.take(4).toIntOrNull() ?: 0
                val duration = recording.optLong("length", -1L).takeIf { it >= 0L }
                val baseScore = recording.optInt("score", 0)
                val fit = fit(
                    baseScore = baseScore,
                    resultTitle = title,
                    resultArtist = artist,
                    resultAlbum = album,
                    resultDurationMs = duration,
                    expectedTitle = expectedTitle,
                    expectedArtist = expectedArtist,
                    expectedAlbum = expectedAlbum,
                    expectedDurationMs = expectedDurationMs,
                    releaseCount = releases?.length() ?: 0
                )
                MusicBrainzMatch(
                    recordingId = recordingId,
                    releaseId = releaseId,
                    artistId = artistId,
                    title = title,
                    artist = artist,
                    album = album,
                    year = year,
                    durationMs = duration,
                    score = fit.score,
                    disambiguation = recording.optString("disambiguation")
                        .takeIf { it.isNotBlank() }
                ) to fit
            }.sortedWith(
                compareByDescending<Pair<MusicBrainzMatch, Fit>> { it.second.score }
                    .thenByDescending { it.second.uncapped }
                    .thenByDescending { it.second.releaseCount }
            ).map { it.first }
        }

        private fun artistCreditName(credits: JSONArray?): String {
            if (credits == null) return ""
            return buildString {
                for (index in 0 until credits.length()) {
                    val credit = credits.optJSONObject(index) ?: continue
                    val name = credit.optString("name").ifBlank {
                        credit.optJSONObject("artist")?.optString("name").orEmpty()
                    }
                    append(name)
                    append(credit.optString("joinphrase"))
                }
            }
        }

        private fun chooseRelease(releases: JSONArray?, expectedAlbum: String?): JSONObject? {
            if (releases == null || releases.length() == 0) return null
            val candidates = (0 until releases.length()).mapNotNull(releases::optJSONObject)
            val expected = normalize(expectedAlbum.orEmpty())
            return candidates.maxByOrNull { release ->
                var score = 0
                if (normalize(release.optString("title")) == expected && expected.isNotBlank()) score += 10
                if (release.optString("status").equals("Official", ignoreCase = true)) score += 2
                if (release.optString("date").isNotBlank()) score += 1
                score
            }
        }

        /**
         * [uncapped] tells apart the matches that all reach the highest [score], and [releaseCount]
         * the well-known recording from its covers.
         */
        private class Fit(val score: Int, val uncapped: Int, val releaseCount: Int)

        private fun fit(
            baseScore: Int,
            resultTitle: String,
            resultArtist: String,
            resultAlbum: String,
            resultDurationMs: Long?,
            expectedTitle: String,
            expectedArtist: String?,
            expectedAlbum: String?,
            expectedDurationMs: Long?,
            releaseCount: Int
        ): Fit {
            var points = baseScore
            if (normalize(resultTitle) == normalize(expectedTitle)) points += 8
            if (expectedArtist != null && normalize(resultArtist) == normalize(expectedArtist)) points += 8
            if (!expectedAlbum.isNullOrBlank() && normalize(resultAlbum) == normalize(expectedAlbum)) points += 6
            var penalty = 0
            if (resultDurationMs != null && expectedDurationMs != null) {
                val delta = kotlin.math.abs(resultDurationMs - expectedDurationMs)
                when {
                    delta <= 2_000L -> points += 8
                    delta <= 5_000L -> points += 4
                    delta >= 30_000L -> penalty = 12
                }
            }
            // The penalty comes off the capped score, or a live version minutes longer would
            // still show as a perfect match.
            return Fit(
                score = (points.coerceAtMost(100) - penalty).coerceAtLeast(0),
                uncapped = points - penalty,
                releaseCount = releaseCount
            )
        }

        private fun normalize(value: String): String =
            value.lowercase().filter(Char::isLetterOrDigit)
    }
}
