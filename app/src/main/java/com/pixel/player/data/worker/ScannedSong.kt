package com.pixel.player.data.worker

import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity

/**
 * One file as a scan read it, before it is filed under its artists and album.
 *
 * Artist tag values only need to live between reading the file and linking its artists. Keeping
 * them beside the entity avoids a delimiter-dependent encoding in [SongEntity.artistName].
 */
internal data class ScannedSong(
    val entity: SongEntity,
    val artistValues: List<String>,
    val readEmbeddedTags: Boolean,
    /** The album MediaStore reports, before embedded tags or user edits. */
    val mediaStoreAlbum: String,
    /** The album the stored song was filed under, or null for a new song. */
    val previousAlbumId: Long? = null,
    /** Whether the file was looked through for its explicit mark, which also works without the other tags. */
    val readExplicitTag: Boolean = readEmbeddedTags,
)

/** Scanned songs with their artists and albums, ready to be stored. */
internal data class IndexedSongs(
    val songs: List<SongEntity>,
    val albums: List<AlbumEntity>,
    val artists: List<ArtistEntity>,
    val crossRefs: List<SongArtistCrossRef>
)

/**
 * This scan of a file that is already in the library as [stored]: fields the user edited stay, and
 * so do values the scan could not read. MediaStore alone reports missing lyrics, track and disc
 * numbers for files that do have them, so those only replace stored values when the embedded tags
 * were read or MediaStore knows the number.
 *
 * [keepStoredAlbumTags] keeps the stored album name and album artist, for a pass over unchanged
 * files that did not read their embedded tags.
 */
internal fun ScannedSong.mergedWithStored(stored: SongEntity, keepStoredAlbumTags: Boolean): ScannedSong {
    val scanned = entity
    return copy(
        entity = scanned.copy(
            dateAdded = if (
                stored.mediaStoreDateAdded > 0 && stored.mediaStoreDateAdded == scanned.mediaStoreDateAdded
            ) {
                stored.dateAdded
            } else {
                scanned.dateAdded
            },
            lyrics = if (readEmbeddedTags) scanned.lyrics else stored.lyrics,
            title = if (stored.titleUserEdited) stored.title else scanned.title,
            artistName = if (stored.artistUserEdited) stored.artistName else scanned.artistName,
            albumName = if (stored.albumUserEdited || keepStoredAlbumTags) stored.albumName else scanned.albumName,
            albumArtist = if (keepStoredAlbumTags) stored.albumArtist else scanned.albumArtist,
            genre = if (stored.genreUserEdited) stored.genre else scanned.genre,
            trackNumber = if (readEmbeddedTags || scanned.trackNumber != 0) scanned.trackNumber else stored.trackNumber,
            discNumber = if (readEmbeddedTags) scanned.discNumber else scanned.discNumber ?: stored.discNumber,
            isExplicit = if (readExplicitTag) scanned.isExplicit else stored.isExplicit,
            titleUserEdited = stored.titleUserEdited,
            artistUserEdited = stored.artistUserEdited,
            albumUserEdited = stored.albumUserEdited,
            genreUserEdited = stored.genreUserEdited
        ),
        artistValues = if (stored.artistUserEdited) listOf(stored.artistName) else artistValues,
        previousAlbumId = stored.albumId,
    )
}
