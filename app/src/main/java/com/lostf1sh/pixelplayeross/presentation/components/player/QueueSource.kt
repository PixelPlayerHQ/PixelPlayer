package com.lostf1sh.pixelplayeross.presentation.components.player

import androidx.compose.runtime.Immutable
import com.lostf1sh.pixelplayeross.data.model.Song

/** Where the "Playing from" header leads when tapped. */
@Immutable
sealed interface QueueSourceTarget {
    data class Playlist(val playlistId: String) : QueueSourceTarget
    data class Album(val albumId: Long, val songId: String) : QueueSourceTarget
    data class Artist(val artistId: Long) : QueueSourceTarget
    data class Genre(val genreName: String) : QueueSourceTarget
    data object None : QueueSourceTarget
}

/** [label] is null when the queue has no source worth naming. */
@Immutable
data class QueueSource(val label: String?, val target: QueueSourceTarget)

/**
 * Names that playback paths use when the caller gave the queue no name; they describe nothing
 * to the user, so the header falls back to what the queue itself has in common.
 */
private val PLACEHOLDER_QUEUE_NAMES = setOf("none", "current context")

/**
 * Resolves what the queue is playing from. The view model only tracks the queue's display name
 * (and the playlist id when started from one), so album, artist and genre sources are recognised
 * from the name together with what every queued song shares. Album and artist pages start
 * playback without a name; their queues are recognised from the songs alone when there are
 * at least two of them (a lone song shares everything with itself).
 */
fun resolveQueueSource(
    queueName: String,
    playlistId: String?,
    queue: List<Song>,
    currentSong: Song?
): QueueSource {
    val name = queueName.trim()
    val isPlaceholder = name.isEmpty() || name.lowercase() in PLACEHOLDER_QUEUE_NAMES
    val label = name.takeUnless { isPlaceholder }

    if (!playlistId.isNullOrBlank()) {
        return QueueSource(label, QueueSourceTarget.Playlist(playlistId))
    }
    val song = currentSong ?: return QueueSource(label, QueueSourceTarget.None)
    val inferFromSongs = isPlaceholder && queue.size >= 2

    if (song.albumId > 0 && song.album.isNotBlank()) {
        val namesAlbum = !isPlaceholder && name.equals(song.album, ignoreCase = true)
        if ((namesAlbum || inferFromSongs) && queue.all { it.albumId == song.albumId }) {
            return QueueSource(song.album, QueueSourceTarget.Album(song.albumId, song.id))
        }
    }

    val artistCandidates = buildList {
        if (song.artistId > 0) add(song.artistId to song.artist)
        song.artists.forEach { if (it.id > 0) add(it.id to it.name) }
    }
    val namedArtist = artistCandidates.firstOrNull { (_, artistName) ->
        !isPlaceholder && name.equals(artistName, ignoreCase = true)
    }
    val artist = namedArtist ?: artistCandidates.firstOrNull().takeIf { inferFromSongs }
    if (artist != null) {
        val (artistId, artistName) = artist
        val everySongHasArtist = queue.all { queued ->
            queued.artistId == artistId || queued.artists.any { it.id == artistId }
        }
        if (everySongHasArtist) {
            return QueueSource(label ?: artistName, QueueSourceTarget.Artist(artistId))
        }
    }

    if (!isPlaceholder) {
        val genreMatch = song.genre
            ?.split(GENRE_SEPARATORS)
            ?.map { it.trim() }
            ?.firstOrNull { it.equals(name, ignoreCase = true) }
        if (genreMatch != null) {
            return QueueSource(label, QueueSourceTarget.Genre(genreMatch))
        }
    }

    return QueueSource(label, QueueSourceTarget.None)
}

private val GENRE_SEPARATORS = Regex("[;/,]")
