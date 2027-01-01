package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pixel.player.data.model.Album
import com.pixel.player.data.youtube.library.AlbumTitle
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.foldText
import com.pixel.player.utils.normalizeMetadataTextOrEmpty

@Entity(
    tableName = "albums",
    indices = [
        Index(value = ["title_key"], unique = false),
        Index(value = ["title_folded", "artist_name_folded", "id"], unique = false),
        Index(value = ["album_artist_folded", "title_folded", "id"], unique = false),
        Index(value = ["year"], unique = false),
        Index(value = ["date_added"], unique = false),
        Index(value = ["artist_id"], unique = false)
    ]
)
data class AlbumEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "title", collate = ColumnInfo.NOCASE) val title: String,
    @ColumnInfo(name = "artist_name", collate = ColumnInfo.NOCASE) val artistName: String,
    @ColumnInfo(name = "artist_id") val artistId: Long,
    @ColumnInfo(name = "album_art_uri_string") val albumArtUriString: String?,
    @ColumnInfo(name = "song_count") val songCount: Int,
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    @ColumnInfo(name = "year") val year: Int,
    @ColumnInfo(name = "album_artist", collate = ColumnInfo.NOCASE) val albumArtist: String? = null
) {
    /** See [SongEntity.titleFolded]. */
    @ColumnInfo(name = "title_folded")
    var titleFolded: String? = null
        get() = field ?: foldText(title)

    /** [AlbumTitle.keyOf] of the title, by which the songs of a YouTube Music album find this one. */
    @ColumnInfo(name = "title_key")
    var titleKey: String? = null
        get() = field ?: AlbumTitle.keyOf(title)

    /** See [SongEntity.titleFolded]. */
    @ColumnInfo(name = "artist_name_folded")
    var artistNameFolded: String? = null
        get() = field ?: foldText(artistName)

    /** The artist the album is sorted under: [albumArtist], or [artistName] without one. */
    @ColumnInfo(name = "album_artist_folded")
    var albumArtistFolded: String? = null
        get() = field ?: foldText(albumArtist?.trim()?.ifEmpty { null } ?: artistName)
}

fun AlbumEntity.toAlbum(): Album {
    val effectiveAlbumArtUri = when {
        this.albumArtUriString.isNullOrBlank() -> null
        LocalArtworkUri.looksLikeVolatileArtworkUri(this.albumArtUriString) ->
            LocalArtworkUri.parseSongIdFromVolatileArtworkUri(this.albumArtUriString)
                ?.let { LocalArtworkUri.buildSongUri(it) }
        else -> this.albumArtUriString
    }

    return Album(
        id = this.id,
        title = this.title.normalizeMetadataTextOrEmpty(),
        artist = this.artistName.normalizeMetadataTextOrEmpty(),
        albumArtist = this.albumArtist?.normalizeMetadataTextOrEmpty()?.takeIf { it.isNotBlank() },
        albumArtUriString = effectiveAlbumArtUri,
        songCount = this.songCount,
        dateAdded = this.dateAdded,
        year = this.year
    )
}

fun List<AlbumEntity>.toAlbums(): List<Album> {
    return this.map { it.toAlbum() }
}

fun Album.toEntity(artistIdForAlbum: Long): AlbumEntity {
    return AlbumEntity(
        id = this.id,
        title = this.title,
        artistName = this.artist,
        artistId = artistIdForAlbum,
        albumArtUriString = this.albumArtUriString,
        songCount = this.songCount,
        dateAdded = this.dateAdded,
        year = this.year,
        albumArtist = this.albumArtist
    )
}
