package com.pixel.player.data.service

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.model.QueueItem

internal fun widgetQueuePreviewIndices(
    firstIndex: Int,
    limit: Int,
    nextIndex: (Int) -> Int,
): List<Int> {
    if (firstIndex == C.INDEX_UNSET || limit <= 0) return emptyList()

    val visited = LinkedHashSet<Int>(limit)
    var currentIndex = firstIndex
    while (
        currentIndex != C.INDEX_UNSET &&
        visited.size < limit &&
        visited.add(currentIndex)
    ) {
        currentIndex = nextIndex(currentIndex)
    }
    return visited.toList()
}

internal fun MediaItem.toWidgetQueueItem(
    fallbackTitle: String = "",
    fallbackArtist: String = "",
    fallbackArtworkUri: String? = null,
): QueueItem? {
    if (mediaId.isBlank()) return null
    val title = sequenceOf(
        mediaMetadata.title,
        mediaMetadata.displayTitle,
    )
        .mapNotNull { value -> value?.toString()?.trim()?.takeIf(String::isNotBlank) }
        .firstOrNull()
        .orEmpty()
        .ifBlank { fallbackTitle.trim() }
    val artist = mediaMetadata.artist
        ?.toString()
        ?.trim()
        .orEmpty()
        .ifBlank { fallbackArtist.trim() }
    val artworkUri = fallbackArtworkUri
        ?: mediaMetadata.artworkUri?.toString()

    return QueueItem(
        mediaId = mediaId,
        albumArtUri = artworkUri,
        title = title,
        artist = artist,
    )
}

/**
 * Index of the song a widget lists as the [copy]th (from 0) with this [mediaId]. The widget lists
 * what comes next, so copies are counted from there.
 */
internal fun Player.indexOfNextCopy(mediaId: String, copy: Int): Int? {
    val next = (currentMediaItemIndex + 1).coerceAtMost(mediaItemCount)
    val copies = ((next until mediaItemCount) + (0 until next)).filter { getMediaItemAt(it).mediaId == mediaId }
    return copies.getOrNull(copy) ?: copies.firstOrNull()
}
