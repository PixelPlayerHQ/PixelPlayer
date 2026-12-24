package com.pixel.player.presentation.model

import com.pixel.player.data.model.Song
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.StatsTimeRange
import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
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
 * Drops [songId] from a recently played list, keeping the order of the other songs. Home uses
 * this after a song is deleted, because its pill row is a snapshot that stays frozen while Home
 * is visible.
 */
fun List<RecentlyPlayedSongUiModel>.withoutSong(songId: String): List<RecentlyPlayedSongUiModel> {
    if (none { it.song.id == songId }) return this
    return filterNot { it.song.id == songId }
}

/**
 * Swaps in the newest data for each song that is also in [latest], keeping this list's order,
 * entries and timestamps. Home's snapshot then reflects edits such as a new title without
 * reordering pills while they are on screen. Songs missing from [latest] are kept as they are.
 */
fun List<RecentlyPlayedSongUiModel>.withUpdatedSongs(
    latest: List<RecentlyPlayedSongUiModel>
): List<RecentlyPlayedSongUiModel> {
    if (isEmpty() || latest.isEmpty()) return this
    val latestSongById = latest.associate { it.song.id to it.song }
    var changed = false
    val updated = map { item ->
        val latestSong = latestSongById[item.song.id]
        if (latestSong == null || latestSong == item.song) {
            item
        } else {
            changed = true
            item.copy(song = latestSong)
        }
    }
    return if (changed) updated else this
}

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
