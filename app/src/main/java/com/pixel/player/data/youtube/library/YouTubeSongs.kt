package com.pixel.player.data.youtube.library

import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.serializeArtistRefs
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.stream.CloudLibrary
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack

/** The folder of all songs from YouTube Music, next to those of the servers. */
private const val PARENT_DIRECTORY = "/Cloud/YouTube Music"
private const val UNKNOWN_ARTIST = "Unknown Artist"

/**
 * The song a queue and a list show for this track. Only its library row has a [Song.dateAdded].
 * A track without an album, mostly a video, counts as a single named after itself.
 */
internal fun YouTubeTrack.toSong(): Song {
    val artistRefs = artistRefs()
    val credit = artistCredit.ifBlank { UNKNOWN_ARTIST }
    return Song.emptySong().copy(
        id = YouTubeIds.songId(videoId).toString(),
        title = title,
        artist = credit,
        artistId = artistRefs.first().id,
        artists = artistRefs,
        album = album?.title ?: title,
        albumId = YouTubeIds.albumId(album?.browseId ?: "$credit\u0000$title"),
        contentUriString = YouTubeIds.songUri(videoId),
        albumArtUriString = thumbnailUrl,
        duration = durationMs,
        trackNumber = trackNumber,
        isExplicit = isExplicit,
        mimeType = null,
        bitrate = null,
        sampleRate = null
    )
}

/** The artists under the ids the library has for their names, the first one as the primary. */
private fun YouTubeTrack.artistRefs(): List<ArtistRef> =
    artists.map { it.name.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(UNKNOWN_ARTIST) }
        .distinctBy(ArtistIds::forName)
        .mapIndexed { index, name -> ArtistRef(ArtistIds.forName(name), name, isPrimary = index == 0) }

/** As much of the track as this song still tells, or null when it isn't one of YouTube Music. */
internal fun Song.toYouTubeTrack(): YouTubeTrack? {
    val videoId = YouTubeIds.videoIdOf(contentUriString) ?: return null
    val names = artists.sortedByDescending { it.isPrimary }.map { it.name }.ifEmpty { listOf(artist) }
    return YouTubeTrack(
        videoId = videoId,
        title = title,
        artists = names.filter { it.isNotBlank() }.map { YouTubeArtistRef(it) },
        durationMs = duration,
        thumbnailUrl = albumArtUriString,
        isExplicit = isExplicit,
        trackNumber = trackNumber
    )
}

/** As much of the track as a saved queue tells, or null when its song isn't one of YouTube Music. */
internal fun PlaybackQueueItemSnapshot.toYouTubeTrack(): YouTubeTrack? {
    val videoId = YouTubeIds.videoIdOf(uri) ?: return null
    return YouTubeTrack(
        videoId = videoId,
        title = title ?: return null,
        artists = listOfNotNull(artist?.takeIf { it.isNotBlank() }).map { YouTubeArtistRef(it) },
        durationMs = durationMs?.coerceAtLeast(0L) ?: 0L,
        thumbnailUrl = artworkUri
    )
}

/** This track with what only [known] says: most pages leave out the album, the length or both. */
internal fun YouTubeTrack.completedBy(known: YouTubeTrack?): YouTubeTrack {
    if (known == null || known == this) return this
    val knowsArtistPages = artists.any { it.browseId != null } || known.artists.none { it.browseId != null }
    return copy(
        artists = if (artists.isNotEmpty() && knowsArtistPages) artists else known.artists,
        album = album?.completedBy(known.album) ?: known.album,
        durationMs = if (durationMs > 0L) durationMs else known.durationMs,
        thumbnailUrl = thumbnailUrl ?: known.thumbnailUrl,
        isExplicit = isExplicit || known.isExplicit,
        trackNumber = if (trackNumber > 0) trackNumber else known.trackNumber
    )
}

/** Only the page of the album tells its artist. */
private fun YouTubeAlbumRef.completedBy(known: YouTubeAlbumRef?): YouTubeAlbumRef =
    if (artist == null && known?.browseId == browseId) copy(artist = known.artist) else this

/**
 * The library rows of [tracks]. Albums that are in [storedAlbums] keep their rows. The first track
 * counts as added last, which puts a saved album in its order.
 */
internal fun libraryRowsOf(
    tracks: List<YouTubeTrack>,
    storedAlbums: Map<Long, AlbumEntity>,
    nowMs: Long
): CloudLibrary {
    val songs = ArrayList<SongEntity>(tracks.size)
    val albums = LinkedHashMap<Long, AlbumEntity>()
    val artists = LinkedHashMap<Long, ArtistEntity>()
    val crossRefs = ArrayList<SongArtistCrossRef>()
    tracks.forEachIndexed { index, track ->
        val song = track.toSong().copy(dateAdded = nowMs - index)
        val row = song.toEntity(filePathFromMediaStore = "", parentDirFromMediaStore = PARENT_DIRECTORY)
            .copy(albumArtistId = song.artistId, artistsJson = serializeArtistRefs(song.artists))
        songs += row
        song.artists.forEach { artist ->
            if (artist.id !in artists) artists[artist.id] = ArtistEntity(artist.id, artist.name, trackCount = 0)
            crossRefs += SongArtistCrossRef(row.id, artist.id, artist.isPrimary)
        }
        val album = albums[song.albumId] ?: storedAlbums[song.albumId] ?: albumRowOf(song)
        albums[album.id] = if (album.albumArtUriString == null) {
            album.copy(albumArtUriString = song.albumArtUriString)
        } else {
            album
        }
    }
    return CloudLibrary(songs, albums.values, artists, crossRefs)
}

/** The album that [song], made by [toSong], has on YouTube Music. */
internal fun albumRowOf(song: Song) = AlbumEntity(
    id = song.albumId,
    title = song.album,
    artistName = song.artists.first().name,
    artistId = song.artistId,
    albumArtUriString = song.albumArtUriString,
    songCount = 0,
    dateAdded = song.dateAdded,
    year = 0
)
