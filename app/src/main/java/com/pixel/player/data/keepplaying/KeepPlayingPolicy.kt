package com.pixel.player.data.keepplaying

import androidx.media3.common.Player
import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.playlist.nlp.RecordingSet
import com.pixel.player.data.youtube.YouTubeIds

/** Where a song plays from. Keep playing continues a queue from the source of its last song. */
enum class KeepPlayingSource {
    LOCAL,
    NAVIDROME,
    JELLYFIN,
    YOUTUBE;

    /** Whether the library's storage filter shows songs from this source. */
    fun isShownBy(filter: StorageFilter): Boolean = when (filter) {
        StorageFilter.ALL -> true
        StorageFilter.OFFLINE -> this == LOCAL
        StorageFilter.ONLINE, StorageFilter.DOWNLOADED -> this != LOCAL
    }

    companion object {
        fun of(song: Song): KeepPlayingSource = when {
            YouTubeIds.isSongUri(song.contentUriString) -> YOUTUBE
            song.navidromeId != null -> NAVIDROME
            song.jellyfinId != null -> JELLYFIN
            else -> LOCAL
        }
    }
}

/** What the player's queue looks like when Keep playing decides whether to add songs. */
data class KeepPlayingQueueState(
    val itemCount: Int,
    /** Songs still to play after the current one, in play order. */
    val remainingAfterCurrent: Int,
    val repeatMode: Int,
    val circularQueuePlayback: Boolean,
    /** A crossfade is running. */
    val queueInTransition: Boolean,
    /** The user wants music: false while paused, and for a queue restored without playing. */
    val playWhenReady: Boolean,
)

object KeepPlayingPolicy {
    /** Songs added each time the queue runs low. */
    const val BATCH_SIZE = 20

    /** Keep playing adds songs once the current song is one of the last [TRIGGER_TAIL] songs. */
    const val TRIGGER_TAIL = 2

    /** How many songs from the end of the queue describe what to continue with. */
    const val SEED_COUNT = 5

    /** Plays newer than this count as recently played and are added only when nothing else fits. */
    const val RECENTLY_PLAYED_WINDOW_MS = 4L * 60 * 60 * 1000

    /**
     * Whether to add songs now: Keep playing (or a radio) is on, the queue is about to end, and
     * nothing loops it. A paused queue is not about to end, and choosing songs reads the whole
     * library. Repeat one and repeat all never reach the end; circular playback starts the queue
     * over. During a crossfade the player is about to be replaced by the incoming one, so the
     * check waits for the transition to finish.
     */
    fun shouldExtend(active: Boolean, state: KeepPlayingQueueState): Boolean =
        active &&
            state.playWhenReady &&
            state.itemCount > 0 &&
            state.remainingAfterCurrent < TRIGGER_TAIL &&
            state.repeatMode == Player.REPEAT_MODE_OFF &&
            !state.circularQueuePlayback &&
            !state.queueInTransition

    /** Ids last played within [RECENTLY_PLAYED_WINDOW_MS] before [nowMs]. */
    fun recentlyPlayedIds(engagements: Map<String, SongEngagementStats>, nowMs: Long): Set<String> {
        val ids = HashSet<String>()
        for ((id, stats) in engagements) {
            val lastPlayed = stats.lastPlayedTimestamp
            if (lastPlayed > 0 && nowMs - lastPlayed in 0..RECENTLY_PLAYED_WINDOW_MS) ids += id
        }
        return ids
    }
}

/**
 * Up to [count] songs to add, collected from sources in order of preference: each recording once,
 * never one of [excludedIds], and never another copy of one of [playedSongs] (already queued, or
 * added by Keep playing earlier), such as the same track on the deluxe edition.
 */
class AppendableSongs(
    private val count: Int,
    private val excludedIds: Set<String>,
    playedSongs: Iterable<Song> = emptyList(),
) {
    private val songs = ArrayList<Song>(count.coerceAtLeast(0))
    private val ids = HashSet<String>()
    private val recordings = RecordingSet().apply { playedSongs.forEach { add(it) } }

    val isFull: Boolean get() = songs.size >= count
    val missing: Int get() = (count - songs.size).coerceAtLeast(0)

    /** Whether [song] may still be offered: neither it nor a copy of it is excluded or taken yet. */
    fun accepts(song: Song): Boolean =
        song.id !in excludedIds && song.id !in ids && song !in recordings

    fun offer(candidates: Iterable<Song>) {
        for (song in candidates) {
            if (isFull) return
            if (song.id in excludedIds || song.id in ids || !recordings.add(song)) continue
            ids += song.id
            songs += song
        }
    }

    fun toList(): List<Song> = songs.toList()
}
