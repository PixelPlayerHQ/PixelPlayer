package com.pixel.player.presentation.youtube

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubeShelf
import com.pixel.player.data.youtube.model.YouTubeTrack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/** What a page that comes from YouTube Music shows. */
@Immutable
sealed interface YouTubeLoad<out T> {
    data object Loading : YouTubeLoad<Nothing>
    data class Ready<T>(val value: T) : YouTubeLoad<T>
    data class Failed(val problem: YouTubeProblem) : YouTubeLoad<Nothing>
}

/** A track and the [song] a tap plays: the user's own file when the library has it. */
@Immutable
data class YouTubeTrackRow(val track: YouTubeTrack, val song: Song) {
    val isOwnFile: Boolean get() = !YouTubeIds.isSongUri(song.contentUriString)
}

/** A shelf whose tracks know their songs. [tracks] is empty for a shelf of other items. */
@Immutable
data class YouTubeShelfUi(
    val shelf: YouTubeShelf,
    val items: ImmutableList<YouTubeItem>,
    val tracks: ImmutableList<YouTubeTrackRow>,
) {
    /** Rows of songs, instead of cards. */
    val isTrackShelf: Boolean get() = tracks.isNotEmpty()
}

internal suspend fun YouTubeLibrary.rowsOf(tracks: List<YouTubeTrack>): ImmutableList<YouTubeTrackRow> {
    val songs = playable(tracks)
    return tracks.mapIndexed { index, track -> YouTubeTrackRow(track, songs[index]) }.toImmutableList()
}

internal suspend fun YouTubeLibrary.shelvesOf(shelves: List<YouTubeShelf>): ImmutableList<YouTubeShelfUi> =
    shelves.filter { it.items.isNotEmpty() }.map { shelf ->
        val tracks = shelf.items.filterIsInstance<YouTubeTrack>()
        // A shelf mixes kinds now and then. It stays one of cards unless it is all songs.
        val isTrackShelf = tracks.size == shelf.items.size
        YouTubeShelfUi(
            shelf = shelf,
            items = shelf.items.distinctBy { it.javaClass to it.id }.toImmutableList(),
            tracks = if (isTrackShelf) rowsOf(tracks.distinctBy { it.videoId }) else rowsOf(emptyList()),
        )
    }.toImmutableList()

/**
 * Runs [load] only while the beta is on: turning it off ends a load that is under way, before it can
 * ask for anything more.
 *
 * @throws YouTubeException when the beta is off.
 */
internal suspend fun <T> YouTubeMusicPreferences.whileEnabled(load: suspend () -> T): T {
    fun turnedOff() = YouTubeException(YouTubeProblem.UNAVAILABLE, "YouTube Music is turned off")
    if (!enabled.first()) throw turnedOff()
    return coroutineScope {
        val watch = launch {
            enabled.first { isOn -> !isOn }
            throw turnedOff()
        }
        load().also { watch.cancel() }
    }
}

/** Runs [load] and turns what goes wrong into [YouTubeLoad.Failed]. */
internal suspend fun <T> loadFromYouTube(load: suspend () -> T): YouTubeLoad<T> = try {
    YouTubeLoad.Ready(load())
} catch (e: CancellationException) {
    throw e
} catch (e: YouTubeException) {
    Timber.w(e, "YouTube Music did not answer: %s", e.problem)
    YouTubeLoad.Failed(e.problem)
}

@get:StringRes
internal val YouTubeProblem.titleRes: Int
    get() = when (this) {
        YouTubeProblem.OFFLINE -> R.string.youtube_problem_offline_title
        YouTubeProblem.BLOCKED -> R.string.youtube_problem_blocked_title
        YouTubeProblem.UNAVAILABLE -> R.string.youtube_problem_unavailable_title
        YouTubeProblem.CHANGED -> R.string.youtube_problem_changed_title
        YouTubeProblem.SIGNED_OUT -> R.string.youtube_problem_signed_out_title
    }

@get:StringRes
internal val YouTubeProblem.messageRes: Int
    get() = when (this) {
        YouTubeProblem.OFFLINE -> R.string.youtube_problem_offline_message
        YouTubeProblem.BLOCKED -> R.string.youtube_problem_blocked_message
        YouTubeProblem.UNAVAILABLE -> R.string.youtube_problem_unavailable_message
        YouTubeProblem.CHANGED -> R.string.youtube_problem_changed_message
        YouTubeProblem.SIGNED_OUT -> R.string.youtube_problem_signed_out_message
    }
