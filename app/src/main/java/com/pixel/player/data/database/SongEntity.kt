package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.library.RecordingTitle
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.foldText
import com.pixel.player.utils.normalizeMetadataText
import com.pixel.player.utils.normalizeMetadataTextOrEmpty
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Integer constants for the `source_type` column — faster than LIKE checks on URI scheme. */
object SourceType {
    const val LOCAL = 0
    const val NAVIDROME = 5
    const val JELLYFIN = 6

    /** Songs saved from YouTube Music. No sync owns them: only the user adds and removes them. */
    const val YOUTUBE = 7

    /** Derive source type from a content URI string (fallback for migration / conversion). */
    fun fromContentUri(uri: String): Int = when {
        uri.startsWith("navidrome://") -> NAVIDROME
        uri.startsWith("jellyfin://") -> JELLYFIN
        YouTubeIds.isSongUri(uri) -> YOUTUBE
        else -> LOCAL
    }
}

@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["title_folded", "id"], unique = false),
        Index(value = ["title_key", "source_type"], unique = false),
        Index(value = ["album_id", "source_type", "parent_directory_path"], unique = false),
        Index(value = ["artist_id", "parent_directory_path"], unique = false),
        Index(value = ["artist_name_folded", "title_folded", "id"], unique = false),
        Index(value = ["album_name_folded", "id"], unique = false),
        Index(value = ["genre", "parent_directory_path"], unique = false),
        Index(value = ["file_path"], unique = false),
        Index(value = ["content_uri_string"], unique = false),
        Index(value = ["album_art_uri_string"], unique = false),
        Index(value = ["date_added", "id"], unique = false),
        Index(value = ["duration", "id"], unique = false),
        Index(value = ["source_type", "album_id"], unique = false),
        Index(value = ["source_type", "content_uri_string"], unique = false),
        Index(value = ["album_artist_id", "source_type", "parent_directory_path"], unique = false),
        Index(value = ["parent_directory_path", "source_type", "album_id"], unique = false),
        Index(
            value = ["parent_directory_path", "title_folded", "title", "source_type", "album_art_uri_string"],
            unique = false
        )
    ],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["album_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ArtistEntity::class,
            parentColumns = ["id"],
            childColumns = ["artist_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class SongEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "title", collate = ColumnInfo.NOCASE) val title: String,
    @ColumnInfo(name = "artist_name", collate = ColumnInfo.NOCASE) val artistName: String,
    @ColumnInfo(name = "artist_id") val artistId: Long,
    @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
    @ColumnInfo(name = "album_artist_id", defaultValue = "0") val albumArtistId: Long = 0L,
    @ColumnInfo(name = "album_name", collate = ColumnInfo.NOCASE) val albumName: String,
    @ColumnInfo(name = "album_id") val albumId: Long,
    @ColumnInfo(name = "content_uri_string") val contentUriString: String,
    @ColumnInfo(name = "album_art_uri_string") val albumArtUriString: String?,
    @ColumnInfo(name = "duration") val duration: Long,
    @ColumnInfo(name = "genre") val genre: String?,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "parent_directory_path") val parentDirectoryPath: String,
    @ColumnInfo(name = "is_favorite", defaultValue = "0") val isFavorite: Boolean = false,
    @ColumnInfo(name = "lyrics", defaultValue = "null") val lyrics: String? = null,
    @ColumnInfo(name = "track_number", defaultValue = "0") val trackNumber: Int = 0,
    @ColumnInfo(name = "disc_number", defaultValue = "null") val discNumber: Int? = null,
    @ColumnInfo(name = "is_explicit", defaultValue = "0") val isExplicit: Boolean = false,
    @ColumnInfo(name = "year", defaultValue = "0") val year: Int = 0,
    @ColumnInfo(name = "date_added", defaultValue = "0") val dateAdded: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "bitrate") val bitrate: Int? = null,
    @ColumnInfo(name = "sample_rate") val sampleRate: Int? = null,
    @ColumnInfo(name = "artists_json") val artistsJson: String? = null,
    @ColumnInfo(name = "source_type", defaultValue = "0") val sourceType: Int = SourceType.LOCAL,
    @ColumnInfo(name = "media_store_date_added", defaultValue = "0") val mediaStoreDateAdded: Long = 0L,
    @ColumnInfo(name = "media_store_date_modified", defaultValue = "0") val mediaStoreDateModified: Long = 0L,
    @ColumnInfo(name = "title_user_edited", defaultValue = "0") val titleUserEdited: Boolean = false,
    @ColumnInfo(name = "artist_user_edited", defaultValue = "0") val artistUserEdited: Boolean = false,
    @ColumnInfo(name = "album_user_edited", defaultValue = "0") val albumUserEdited: Boolean = false,
    @ColumnInfo(name = "genre_user_edited", defaultValue = "0") val genreUserEdited: Boolean = false,
    @ColumnInfo(name = "mb_recording_id") val mbRecordingId: String? = null,
    @ColumnInfo(name = "mb_release_id") val mbReleaseId: String? = null,
    @ColumnInfo(name = "mb_artist_id") val mbArtistId: String? = null,
    /** Start of this CUE track inside the image at [filePath]; null for ordinary songs. */
    @ColumnInfo(name = "cue_start_ms", defaultValue = "null") val cueStartMs: Long? = null,
    /** End of this CUE track inside the image at [filePath]; null for ordinary songs. */
    @ColumnInfo(name = "cue_end_ms", defaultValue = "null") val cueEndMs: Long? = null
) {
    /**
     * [foldText] of the name in the column without the suffix. Lists are sorted and searched by
     * these. They are not constructor parameters, so a copy with another name folds that name
     * again, and queries may leave the columns out. An UPDATE statement that sets a name has to
     * set its folded column too.
     */
    @ColumnInfo(name = "title_folded")
    var titleFolded: String? = null
        get() = field ?: foldText(title)

    /**
     * [RecordingTitle.keyOf] of the title, by which a song of YouTube Music finds the user's own
     * file. An UPDATE statement that sets the title has to set it too, see [titleFolded].
     */
    @ColumnInfo(name = "title_key")
    var titleKey: String? = null
        get() = field ?: RecordingTitle.keyOf(title)

    /** See [titleFolded]. */
    @ColumnInfo(name = "artist_name_folded")
    var artistNameFolded: String? = null
        get() = field ?: foldText(artistName)

    /** See [titleFolded]. */
    @ColumnInfo(name = "album_name_folded")
    var albumNameFolded: String? = null
        get() = field ?: foldText(albumName)
}

/**
 * Embedded MusicBrainz tags win; otherwise IDs stored earlier (a previous scan or a manual
 * lookup) survive a rescan that did not read tags. The three IDs move together so a recording
 * is never paired with another match's release or artist.
 */
internal fun SongEntity.withMusicBrainzIdsFallback(stored: SongEntity): SongEntity =
    if (mbRecordingId != null) {
        this
    } else {
        copy(
            mbRecordingId = stored.mbRecordingId,
            mbReleaseId = stored.mbReleaseId,
            mbArtistId = stored.mbArtistId
        )
    }

private fun SongEntity.toSongInternal(artists: List<ArtistRef>): Song {
    return Song(
        id = this.id.toString(),
        title = this.title.normalizeMetadataTextOrEmpty(),
        artist = this.artistName.normalizeMetadataTextOrEmpty(),
        artistId = this.artistId,
        artists = artists,
        album = this.albumName.normalizeMetadataTextOrEmpty(),
        albumId = this.albumId,
        albumArtist = this.albumArtist?.normalizeMetadataText(),
        path = this.filePath,
        contentUriString = this.contentUriString,
        albumArtUriString = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = this.albumArtUriString,
            songId = this.id,
            contentUriString = this.contentUriString
        ),
        duration = this.duration,
        // normalizeMetadataText drops NULs, which would glue an ID3v2.4 "Rock\u0000Pop" into one genre.
        genre = this.genre
            ?.let { raw -> if ('\u0000' in raw) GenreParser.joinValues(raw.split('\u0000')) else raw }
            .normalizeMetadataText(),
        lyrics = this.lyrics?.normalizeMetadataText(),
        isFavorite = this.isFavorite,
        trackNumber = this.trackNumber,
        discNumber = this.discNumber,
        isExplicit = this.isExplicit,
        dateAdded = this.dateAdded,
        dateModified = if (this.mediaStoreDateModified > 0) {
            TimeUnit.SECONDS.toMillis(this.mediaStoreDateModified)
        } else {
            this.dateAdded
        },
        year = this.year,
        navidromeId = NavidromeSongUri.parseId(this.contentUriString),
        jellyfinId = if (this.contentUriString.startsWith("jellyfin://")) {
            this.contentUriString.removePrefix("jellyfin://")
        } else null,
        mimeType = this.mimeType,
        bitrate = this.bitrate,
        sampleRate = this.sampleRate,
        cueStartMs = this.cueStartMs,
        cueEndMs = this.cueEndMs
    )
}

fun SongEntity.toSong(): Song {
    val artists = parseArtistsJson(this.artistsJson)
    return toSongInternal(artists = artists)
}

/**
 * Parses the artists_json column back into a list of ArtistRef.
 */
private fun parseArtistsJson(json: String?): List<ArtistRef> {
    if (json.isNullOrBlank() || json == "[]") return emptyList()
    return try {
        val arr = JSONArray(json)
        val len = arr.length()
        if (len == 0) return emptyList()
        val result = ArrayList<ArtistRef>(len)
        for (i in 0 until len) {
            val obj = arr.getJSONObject(i)
            result.add(
                ArtistRef(
                    id = obj.getLong("id"),
                    name = obj.getString("name"),
                    isPrimary = obj.optBoolean("primary", false)
                )
            )
        }
        result
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * Serializes a list of ArtistRef to JSON for storage in artists_json column.
 */
fun serializeArtistRefs(artists: List<ArtistRef>): String {
    val arr = JSONArray()
    artists.forEach { ref ->
        arr.put(JSONObject().apply {
            put("id", ref.id)
            put("name", ref.name)
            put("primary", ref.isPrimary)
        })
    }
    return arr.toString()
}

/**
 * Converts a SongEntity to Song with artists from the junction table.
 */
fun SongEntity.toSongWithArtistRefs(artists: List<ArtistEntity>, crossRefs: List<SongArtistCrossRef>): Song {
    val crossRefByArtistId = crossRefs.associateBy { it.artistId }
    val artistRefs = artists.map { artist ->
        val crossRef = crossRefByArtistId[artist.id]
        ArtistRef(
            id = artist.id,
            name = artist.name.normalizeMetadataTextOrEmpty(),
            isPrimary = crossRef?.isPrimary ?: false
        )
    }.sortedByDescending { it.isPrimary }

    return toSongInternal(artists = artistRefs)
}

fun List<SongEntity>.toSongs(): List<Song> {
    return this.map { it.toSong() }
}

fun Song.toEntity(filePathFromMediaStore: String, parentDirFromMediaStore: String): SongEntity {
    return SongEntity(
        id = this.id.toLong(),
        title = this.title,
        artistName = this.artist,
        artistId = this.artistId,
        albumArtist = this.albumArtist,
        albumName = this.album,
        albumId = this.albumId,
        contentUriString = this.contentUriString,
        albumArtUriString = this.albumArtUriString,
        duration = this.duration,
        genre = this.genre,
        isFavorite = this.isFavorite,
        lyrics = this.lyrics,
        trackNumber = this.trackNumber,
        discNumber = this.discNumber,
        isExplicit = this.isExplicit,
        filePath = filePathFromMediaStore,
        parentDirectoryPath = parentDirFromMediaStore,
        dateAdded = this.dateAdded,
        year = this.year,
        mimeType = this.mimeType,
        bitrate = this.bitrate,
        sampleRate = this.sampleRate,
        sourceType = SourceType.fromContentUri(this.contentUriString),
        cueStartMs = this.cueStartMs,
        cueEndMs = this.cueEndMs
    )
}

/** Lightweight projection for backup song matching. */
data class SongSummary(
    val id: Long,
    val title: String,
    @ColumnInfo(name = "artist_name") val artistName: String,
    @ColumnInfo(name = "album_name") val albumName: String,
    val duration: Long,
    @ColumnInfo(name = "file_path") val filePath: String = ""
)

fun Song.toEntityWithoutPaths(): SongEntity {
    return SongEntity(
        id = this.id.toLong(),
        title = this.title,
        artistName = this.artist,
        artistId = this.artistId,
        albumArtist = this.albumArtist,
        albumName = this.album,
        albumId = this.albumId,
        contentUriString = this.contentUriString,
        albumArtUriString = this.albumArtUriString,
        duration = this.duration,
        genre = this.genre,
        isFavorite = this.isFavorite,
        lyrics = this.lyrics,
        trackNumber = this.trackNumber,
        discNumber = this.discNumber,
        isExplicit = this.isExplicit,
        filePath = "",
        parentDirectoryPath = "",
        dateAdded = this.dateAdded,
        year = this.year,
        mimeType = this.mimeType,
        bitrate = this.bitrate,
        sampleRate = this.sampleRate,
        sourceType = SourceType.fromContentUri(this.contentUriString),
        cueStartMs = this.cueStartMs,
        cueEndMs = this.cueEndMs
    )
}
