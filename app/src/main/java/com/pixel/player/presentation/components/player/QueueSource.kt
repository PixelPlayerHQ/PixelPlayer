package com.pixel.player.presentation.components.player

import android.content.res.Resources
import androidx.compose.runtime.Immutable
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.genreLabel
import com.pixel.player.utils.isSameArtistName

/**
 * The "Playing from" header: [label] is null when the queue has no source worth naming;
 * [target] is the page a tap opens, null when there is none.
 */
@Immutable
data class QueueSource(val label: String?, val target: PlaybackQueueSource?) {
    /** This source with the placeholder of a missing tag in the app's language. */
    fun withNameLabel(resources: Resources): QueueSource = when (target) {
        is PlaybackQueueSource.Album -> copy(label = label?.let(resources::albumLabel))
        is PlaybackQueueSource.Artist -> copy(label = label?.let(resources::artistLabel))
        is PlaybackQueueSource.Genre -> copy(label = label?.let(resources::genreLabel))
        else -> this
    }
}

/**
 * Names that playback paths use when the caller gave the queue no name; they describe nothing
 * to the user, so the header falls back to what the queue itself has in common.
 */
private val PLACEHOLDER_QUEUE_NAMES = setOf("none", "current context")

/** [queueName] as shown to the user: empty when the queue was given no real name. */
fun displayQueueName(queueName: String): String {
    val name = queueName.trim()
    return if (name.lowercase() in PLACEHOLDER_QUEUE_NAMES) "" else name
}

/**
 * Resolves what the queue is playing from. Album, artist, genre, folder and playlist pages
 * record their source when they start playback ([recordedSource]); it is used as is.
 *
 * Queues without one (restored from an older session, or started from a surface that does not
 * record one) fall back to recognising the source from the queue's name and what every queued
 * song shares. An unnamed queue needs at least two songs for that, since a lone song shares
 * everything with itself.
 */
fun resolveQueueSource(
    queueName: String,
    recordedSource: PlaybackQueueSource?,
    queue: List<Song>,
    currentSong: Song?
): QueueSource {
    val name = queueName.trim()
    val label = displayQueueName(queueName).ifEmpty { null }
    val isPlaceholder = label == null

    if (recordedSource != null) {
        return QueueSource(label ?: fallbackLabel(recordedSource, currentSong), recordedSource)
    }
    return guessQueueSource(name, isPlaceholder, label, queue, currentSong)
}

/** Names an unnamed recorded source from the current song when it belongs to it. */
private fun fallbackLabel(source: PlaybackQueueSource, song: Song?): String? = when (source) {
    is PlaybackQueueSource.Album -> song?.album?.takeIf { song.albumId == source.albumId }
    is PlaybackQueueSource.Artist -> song?.let { current ->
        if (current.artistId == source.artistId) current.artist
        else current.artists.firstOrNull { it.id == source.artistId }?.name
    }
    is PlaybackQueueSource.Genre -> source.genreName
    is PlaybackQueueSource.Folder -> source.path.trimEnd('/').substringAfterLast('/').ifEmpty { null }
    is PlaybackQueueSource.Playlist,
    is PlaybackQueueSource.YouTubeCollection,
    is PlaybackQueueSource.YouTubeArtist -> null
}

private fun guessQueueSource(
    name: String,
    isPlaceholder: Boolean,
    label: String?,
    queue: List<Song>,
    currentSong: Song?
): QueueSource {
    val song = currentSong ?: return QueueSource(label, null)
    val inferFromSongs = isPlaceholder && queue.size >= 2

    if (isKnownId(song.albumId) && song.album.isNotBlank()) {
        val namesAlbum = !isPlaceholder && name.equals(song.album, ignoreCase = true)
        if ((namesAlbum || inferFromSongs) && queue.all { it.albumId == song.albumId }) {
            return QueueSource(song.album, PlaybackQueueSource.Album(song.albumId, songIdHint = song.id))
        }
    }

    val artistCandidates = buildList {
        if (isKnownId(song.artistId)) add(song.artistId to song.artist)
        song.artists.forEach { if (isKnownId(it.id)) add(it.id to it.name) }
    }
    val namedArtist = artistCandidates.firstOrNull { (_, artistName) ->
        !isPlaceholder && isSameArtistName(name, artistName)
    }
    val artist = namedArtist ?: artistCandidates.firstOrNull().takeIf { inferFromSongs }
    if (artist != null) {
        val (artistId, artistName) = artist
        val everySongHasArtist = queue.all { queued ->
            queued.artistId == artistId || queued.artists.any { it.id == artistId }
        }
        if (everySongHasArtist) {
            return QueueSource(label ?: artistName, PlaybackQueueSource.Artist(artistId))
        }
    }

    if (!isPlaceholder) {
        val genreMatch = song.genre
            ?.split(GENRE_SEPARATORS)
            ?.map { it.trim() }
            ?.firstOrNull { it.equals(name, ignoreCase = true) }
        if (genreMatch != null) {
            return QueueSource(label, PlaybackQueueSource.Genre(genreMatch))
        }
    }

    return QueueSource(label, null)
}

/** Albums and artists from a server have negative ids; only 0 and -1 stand for an unknown one. */
private fun isKnownId(id: Long): Boolean = id != 0L && id != -1L

private val GENRE_SEPARATORS = Regex("[;/,]")
