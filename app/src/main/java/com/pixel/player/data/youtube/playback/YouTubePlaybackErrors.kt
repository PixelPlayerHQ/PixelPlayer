package com.pixel.player.data.youtube.playback

import android.content.res.Resources
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import io.ktor.http.HttpStatusCode

/*
 * ExoPlayer only learns the status, the headers and the body of a failed request to the stream
 * proxy. The proxy names the problem in a header, and the player side reads it back from there.
 */

/** A [YouTubeProblem] by name, or [YOUTUBE_RELOAD]. */
internal const val YOUTUBE_PROBLEM_HEADER = "X-YouTube-Problem"

/** The file the song started with is gone: it has to be opened again, and goes on in another format. */
internal const val YOUTUBE_RELOAD = "RELOAD"

/** Instead of YouTube's reason in a [YouTubeProblem.UNAVAILABLE]: the user turned the beta off. */
internal const val YOUTUBE_TURNED_OFF = "youtube_turned_off"

/** The status by which ExoPlayer keeps trying (502), or gives up at once (the others). */
internal val YouTubeProblem.proxyStatus: HttpStatusCode
    get() = when (this) {
        YouTubeProblem.OFFLINE -> HttpStatusCode.BadGateway
        YouTubeProblem.BLOCKED -> HttpStatusCode.Forbidden
        YouTubeProblem.UNAVAILABLE -> HttpStatusCode.NotFound
        // Streams use no account, so SIGNED_OUT never gets here.
        YouTubeProblem.CHANGED, YouTubeProblem.SIGNED_OUT -> HttpStatusCode.InternalServerError
    }

/** What YouTube Music had against the song that failed with [error]; null for any other error. */
internal fun youTubeFailureOf(error: Throwable?): YouTubeException? {
    generateSequence(error) { it.cause }.forEach { cause ->
        if (cause is YouTubeException) return cause
        val name = problemHeaderOf(cause) ?: return@forEach
        val problem = YouTubeProblem.entries.firstOrNull { it.name == name } ?: return@forEach
        return YouTubeException(problem, reasonIn(cause), cause)
    }
    return null
}

/** Whether the next song from YouTube Music would fail the same way. */
internal val YouTubeException.concernsEverySong: Boolean
    get() = problem == YouTubeProblem.BLOCKED || problem == YouTubeProblem.CHANGED || message == YOUTUBE_TURNED_OFF

/** Whether the song goes on once it is opened again at its position. */
internal fun asksForReload(error: Throwable?): Boolean =
    generateSequence(error) { it.cause }.any { problemHeaderOf(it) == YOUTUBE_RELOAD }

@OptIn(UnstableApi::class)
private fun problemHeaderOf(error: Throwable): String? =
    (error as? HttpDataSource.InvalidResponseCodeException)?.headerFields?.entries
        ?.firstOrNull { it.key.equals(YOUTUBE_PROBLEM_HEADER, ignoreCase = true) }
        ?.value?.firstOrNull()

@OptIn(UnstableApi::class)
private fun reasonIn(error: Throwable): String =
    (error as? HttpDataSource.InvalidResponseCodeException)?.responseBody?.toString(Charsets.UTF_8).orEmpty()

/** Tells the user why [title] is not played, and that it is skipped when [isSkipped]. */
internal fun Resources.youTubeFailureText(failure: YouTubeException, title: String, isSkipped: Boolean): String =
    when (failure.problem) {
        YouTubeProblem.OFFLINE -> getString(R.string.youtube_playback_unreachable)
        YouTubeProblem.BLOCKED -> getString(R.string.youtube_playback_blocked)
        YouTubeProblem.CHANGED, YouTubeProblem.SIGNED_OUT -> getString(R.string.youtube_playback_changed)
        YouTubeProblem.UNAVAILABLE -> getString(
            if (isSkipped) R.string.youtube_playback_skipped else R.string.youtube_playback_unavailable,
            title,
            when (val reason = failure.message) {
                null, "" -> getString(R.string.youtube_playback_reason_unknown)
                YOUTUBE_TURNED_OFF -> getString(R.string.youtube_playback_reason_turned_off)
                else -> reason
            }
        )
    }
