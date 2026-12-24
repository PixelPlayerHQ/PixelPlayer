package com.pixel.player.data.stream

import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.withMusicBrainzIdsFallback

/** One server account's part of the unified library, built from its cached server songs. */
internal class CloudLibrary(
    val songs: List<SongEntity>,
    val albums: Collection<AlbumEntity>,
    /** Every artist the songs, albums and [crossRefs] name, by id. */
    val artists: Map<Long, ArtistEntity>,
    val crossRefs: List<SongArtistCrossRef>
)

/**
 * Makes the unified rows of one account ([storedSongs] today) match [library], writing only what
 * differs: rewriting a large account for a one-song change would hold the database for seconds and
 * reload every song list in the app.
 *
 * What the app itself stored on a row, such as a like, doesn't count as a difference (see
 * [withAppValues]) and stays: [MusicDao.insertSongs] takes it from the row as it is by then, because
 * the user can change it after [storedSongs] were read. Stored songs missing from [library] are
 * deleted, with their likes and lyrics, only when [deletionsAllowed].
 */
internal suspend fun MusicDao.writeCloudLibrary(
    library: CloudLibrary,
    storedSongs: List<SongEntity>,
    favoriteSongIds: Set<Long>,
    deletionsAllowed: Boolean
) {
    val storedById = storedSongs.associateBy { it.id }
    val storedRefs = storedById.keys.chunked(ID_BATCH_SIZE)
        .flatMap { getCrossRefsForSongs(it) }
        .groupBy { it.songId }
    // The first of two entries for one artist is the one the database keeps.
    val refs = library.crossRefs.distinctBy { it.songId to it.artistId }.groupBy { it.songId }

    val changedSongs = library.songs.filter { song ->
        val stored = storedById[song.id]
        song.withAppValues(stored, isFavorite = song.id in favoriteSongIds) != stored ||
            refs[song.id].orEmpty().toSet() != storedRefs[song.id].orEmpty().toSet()
    }
    val deletedSongIds = if (deletionsAllowed) {
        val keptIds = library.songs.mapTo(HashSet(library.songs.size)) { it.id }
        storedById.keys.filter { it !in keptIds }
    } else {
        emptyList()
    }

    // An album or artist a changed song left needs its count refreshed as much as the new one.
    val previousSongs = changedSongs.mapNotNull { storedById[it.id] }
    val albumsById = library.albums.associateBy { it.id }
    val previousAlbumIds = previousSongs.mapTo(HashSet()) { it.albumId }
    val storedAlbums = if (storedSongs.isEmpty()) {
        emptyMap()
    } else {
        (albumsById.keys + previousAlbumIds).chunked(ID_BATCH_SIZE)
            .flatMap { getAlbumsByIds(it) }
            .associateBy { it.id }
    }
    val touchedAlbumIds = changedSongs.mapTo(HashSet()) { it.albumId } + previousAlbumIds
    val changedAlbums = library.albums.filter { album ->
        // The stored count also covers songs this account no longer lists but may not delete yet.
        album.id in touchedAlbumIds || storedAlbums[album.id]?.copy(songCount = album.songCount) != album
    } + previousAlbumIds.filter { it !in albumsById }.mapNotNull(storedAlbums::get)

    if (changedSongs.isEmpty() && changedAlbums.isEmpty() && deletedSongIds.isEmpty()) return

    val changedRefs = changedSongs.flatMap { refs[it.id].orEmpty() }
    val artistIds = LinkedHashSet<Long>()
    (changedSongs + previousSongs).forEach { song ->
        artistIds += song.artistId
        artistIds += song.albumArtistId
    }
    changedRefs.mapTo(artistIds) { it.artistId }
    previousSongs.forEach { song -> storedRefs[song.id].orEmpty().mapTo(artistIds) { it.artistId } }
    changedAlbums.mapTo(artistIds) { it.artistId }
    val (knownArtistIds, otherArtistIds) = artistIds.partition { it in library.artists }

    incrementalSyncMusicData(
        songs = changedSongs,
        albums = changedAlbums,
        artists = knownArtistIds.map(library.artists::getValue) +
            otherArtistIds.chunked(ID_BATCH_SIZE).flatMap { getArtistsByIds(it) },
        crossRefs = changedRefs,
        deletedSongIds = deletedSongIds
    )
}

/**
 * This server song with what the app, not the server, decides about it: the like, a MusicBrainz
 * match and the year that match filled in where the server has none.
 */
private fun SongEntity.withAppValues(stored: SongEntity?, isFavorite: Boolean): SongEntity {
    if (stored?.mbRecordingId == null) return if (this.isFavorite == isFavorite) this else copy(isFavorite = isFavorite)
    return copy(isFavorite = isFavorite, year = if (year > 0) year else stored.year)
        .withMusicBrainzIdsFallback(stored)
}

/** Ids per `IN (…)`, below SQLite's limit of 999 bound values. */
private const val ID_BATCH_SIZE = 900
