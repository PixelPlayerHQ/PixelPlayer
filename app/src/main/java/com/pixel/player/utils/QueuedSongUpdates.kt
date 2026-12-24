package com.pixel.player.utils

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Shows the new title, artist, album and cover of [songs], by their id, on every queue entry of
 * them: the notification, the lock screen, a car and the widgets read them there. All entries
 * change in one edit, because each edit gives them a new timeline and saves the queue. What an
 * entry plays stays the same, so the player neither stops nor loads anything again.
 *
 * The entries are built on [buildDispatcher]. Returns false, with nothing changed, when
 * [currentPlayer] is another one or holds another queue by then.
 */
internal suspend fun updateQueuedSongs(
    songs: Map<String, Song>,
    buildDispatcher: CoroutineDispatcher,
    currentPlayer: () -> Player
): Boolean {
    val player = currentPlayer()
    val items = List(player.mediaItemCount, player::getMediaItemAt)
    val firstIndex = items.indexOfFirst { it.mediaId in songs }
    if (firstIndex < 0) return true
    val endIndex = items.indexOfLast { it.mediaId in songs } + 1
    val entries = withContext(buildDispatcher) {
        items.subList(firstIndex, endIndex).map { item -> songs[item.mediaId]?.let(item::withMetadataOf) ?: item }
    }
    val isUnchanged = currentPlayer() === player && player.mediaItemCount == items.size &&
        items.indices.all { player.getMediaItemAt(it) === items[it] }
    if (isUnchanged) player.replaceMediaItems(firstIndex, endIndex, entries)
    return isUnchanged
}

private fun MediaItem.withMetadataOf(song: Song): MediaItem {
    val tagged = MediaItemBuilder.withPlaylistId(MediaItemBuilder.build(song), MediaItemBuilder.playlistIdOf(this))
    val originalPosition = MediaItemBuilder.originalPositionOf(this)
    val updated = originalPosition?.let { MediaItemBuilder.withOriginalPosition(tagged, it) } ?: tagged
    return buildUpon().setMediaMetadata(updated.mediaMetadata).build()
}

/** The same for a saved queue that no player holds. */
internal fun PlaybackQueueSnapshot.withUpdatedSongs(songs: Map<String, Song>): PlaybackQueueSnapshot {
    if (items.none { it.mediaId in songs }) return this
    return copy(
        items = items.map { item ->
            val song = songs[item.mediaId] ?: return@map item
            item.copy(
                title = song.title,
                artist = song.displayArtist,
                albumTitle = song.album,
                artworkUri = song.albumArtUriString
            )
        }
    )
}
