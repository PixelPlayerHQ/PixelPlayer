package com.pixel.player.presentation.model

import com.pixel.player.data.model.Song
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.StatsTimeRange
import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.parcelize.Parcelize
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Parcelize
data class RecentlyPlayedSongUiModel(
    val song: Song,
    val lastPlayedTimestamp: Long
) : Parcelable

/** Songs last played in the same hour or on the same day. */
@Immutable
data class RecentlyPlayedGroup(
    val start: LocalDateTime,
    val songs: ImmutableList<RecentlyPlayedSongUiModel>
)

/** Splits [songs], newest first, by local hour for today's plays and by local day otherwise. */
internal fun groupRecentlyPlayed(
    songs: List<RecentlyPlayedSongUiModel>,
    range: StatsTimeRange,
    zoneId: ZoneId
): List<RecentlyPlayedGroup> {
    val unit = if (range == StatsTimeRange.DAY) ChronoUnit.HOURS else ChronoUnit.DAYS
    return songs
        .groupBy { item ->
            LocalDateTime.ofInstant(Instant.ofEpochMilli(item.lastPlayedTimestamp), zoneId).truncatedTo(unit)
        }
        .map { (start, group) -> RecentlyPlayedGroup(start, group.toImmutableList()) }
}

fun mapRecentlyPlayedSongs(
    playbackHistory: List<PlaybackStatsRepository.PlaybackHistoryEntry>,
    songs: List<Song>,
    maxItems: Int = Int.MAX_VALUE
): List<RecentlyPlayedSongUiModel> {
    val songById = songs.associateBy { it.id }
    return lastPlays(playbackHistory, maxItems).mapNotNull { play ->
        songById[play.songId]?.let { song ->
            RecentlyPlayedSongUiModel(song = song, lastPlayedTimestamp = play.timestamp)
        }
    }
}

/**
 * The playback history as each collector finds it. Plays recorded during the collection are left
 * out, so Home does not reorder songs under the finger. A change of [historyLoads] takes the
 * history anew: it was loaded or replaced, and the held plays may name songs that got a new id.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<List<PlaybackStatsRepository.PlaybackHistoryEntry>>.heldWhileCollected(
    historyLoads: Flow<Int>
): Flow<List<PlaybackStatsRepository.PlaybackHistoryEntry>> =
    historyLoads.flatMapLatest { distinctUntilChanged { held, _ -> held.isNotEmpty() } }

fun collectRecentlyPlayedSongIds(
    playbackHistory: List<PlaybackStatsRepository.PlaybackHistoryEntry>,
    maxItems: Int = Int.MAX_VALUE
): List<String> = lastPlays(playbackHistory, maxItems).map { it.songId }

/**
 * The last play of each of the [maxItems] most recently played songs, newest first. Plays recorded
 * while the device clock was ahead are left out, or they would stay on top until that date.
 */
private fun lastPlays(
    playbackHistory: List<PlaybackStatsRepository.PlaybackHistoryEntry>,
    maxItems: Int
): List<PlaybackStatsRepository.PlaybackHistoryEntry> {
    val now = System.currentTimeMillis()
    return playbackHistory
        .filter { it.timestamp <= now }
        .sortedWith(
            compareByDescending<PlaybackStatsRepository.PlaybackHistoryEntry> { it.timestamp }
                .thenBy { it.songId }
        )
        .distinctBy { it.songId }
        .take(maxItems)
}
