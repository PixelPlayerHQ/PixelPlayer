package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/** The songs of the queue as they are saved, in the order they play in. */
internal class SavedQueue(
    val items: List<PlaybackQueueItemSnapshot>,
    private val indexByPlayerIndex: IntArray,
) {
    /** Where the player's entry at [playerIndex] is in [items], or null when it is not saved. */
    fun indexOf(playerIndex: Int): Int? = indexByPlayerIndex.getOrNull(playerIndex)?.takeIf { it >= 0 }
}

/**
 * Builds the queue to save from the player's [entries]. When ExoPlayer shuffles them itself,
 * [playOrder] holds their indices in that order: they are saved in it, so that the queue comes
 * back in the order the user was hearing. [originalPositions] tells by entry where it was before
 * the app shuffled the queue. [toSnapshot] returns null for an entry that cannot be restored.
 */
internal fun savedQueueOf(
    entries: List<MediaItem>,
    playOrder: List<Int>?,
    originalPositions: List<Int?>?,
    toSnapshot: (item: MediaItem, originalPosition: Int?) -> PlaybackQueueItemSnapshot?,
): SavedQueue {
    val items = ArrayList<PlaybackQueueItemSnapshot>(entries.size)
    val indexByPlayerIndex = IntArray(entries.size) { -1 }
    for (index in playOrder ?: entries.indices) {
        val originalPosition = if (playOrder != null) index else originalPositions?.get(index)
        val item = toSnapshot(entries[index], originalPosition) ?: continue
        indexByPlayerIndex[index] = items.size
        items += item
    }
    return SavedQueue(items, indexByPlayerIndex)
}

/**
 * The saved items in the order from before the queue was shuffled, songs added since at the end.
 * Empty when that order is not known, as in queues saved by older versions.
 */
internal fun List<PlaybackQueueItemSnapshot>.inOriginalOrder(): List<PlaybackQueueItemSnapshot> =
    if (all { it.originalPosition == null }) emptyList() else sortedBy { it.originalPosition ?: Int.MAX_VALUE }

/** This queue with every original position being the item's index in [inOriginalOrder]. */
internal fun PlaybackQueueSnapshot.withOriginalPositionsAsIndices(): PlaybackQueueSnapshot {
    if (items.all { it.originalPosition == null }) return this
    val positions = IntArray(items.size)
    items.indices
        .sortedBy { items[it].originalPosition ?: Int.MAX_VALUE }
        .forEachIndexed { position, index -> positions[index] = position }
    return copy(items = items.mapIndexed { index, item -> item.copy(originalPosition = positions[index]) })
}

/** The order shuffle off goes back to, ready to be published without copying it. */
internal class OriginalQueueOrder(val songs: PersistentList<Song>, val playlistIds: PersistentList<String?>)

internal fun List<PlaybackQueueItemSnapshot>.toOriginalQueueOrder() = OriginalQueueOrder(
    songs = map { it.toSong() }.toPersistentList(),
    playlistIds = map { it.playlistId }.toPersistentList()
)

/** Index of the saved current song, found by its id when the saved index is another song's. */
internal fun PlaybackQueueSnapshot.startIndex(): Int {
    val savedIndex = currentIndex.takeIf { it in items.indices } ?: 0
    if (currentMediaId.isNullOrBlank() || items[savedIndex].mediaId == currentMediaId) return savedIndex
    return items.indexOfFirst { it.mediaId == currentMediaId }.takeIf { it >= 0 } ?: savedIndex
}

/** A song that stands for this item in an order of songs; it lacks what is not saved. */
internal fun PlaybackQueueItemSnapshot.toSong() = Song(
    id = mediaId,
    title = title.orEmpty(),
    artist = artist.orEmpty(),
    artistId = -1L,
    album = albumTitle.orEmpty(),
    albumId = -1L,
    path = "",
    contentUriString = uri,
    albumArtUriString = artworkUri,
    duration = durationMs ?: 0L,
    mimeType = null,
    bitrate = null,
    sampleRate = null,
    cueStartMs = cueStartMs,
    cueEndMs = cueEndMs,
)

/** Music that stopped longer ago than this does not start again by itself. */
private const val MAX_INTERRUPTION_MS = 10 * 60_000L

/**
 * Whether Android, which has just started the service again after ending its process, should also
 * bring back the music. [PlaybackQueueSnapshot.savedAtEpochMs] is at most about half a minute old
 * while a song plays. In every other start, such as opening the app, a restored queue stays paused.
 */
internal fun PlaybackQueueSnapshot.wasInterruptedRecently(nowEpochMs: Long): Boolean =
    playWhenReady && nowEpochMs - savedAtEpochMs in 0L..MAX_INTERRUPTION_MS
