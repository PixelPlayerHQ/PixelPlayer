package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.pixel.player.data.model.Song
import com.pixel.player.utils.LocalArtworkUri

/**
 * A local song that left the library while its likes, lyrics, playlist entries, plays, bookmarks
 * and transitions are kept under [songId], so the song gets them back when its file returns.
 *
 * [deletedAt] is null while the file is only hidden (folder rules, minimum duration, a `.nomedia`
 * file, a removed SD card). Once the file is really gone it holds the time that was noticed; the
 * likes and lyrics are then dropped after a while, unless the same song turns up under another
 * MediaStore id first. The row itself stays while anything still names the song, so that a file
 * that gets [songId] later is not taken for it.
 *
 * [hiddenAt] is when the user hid the song from the library, and null for any other. The scan leaves
 * such a song out for as long as it is set, also when its file is deleted and returns.
 *
 * [cueStartMs] and [cueEndMs] are the part of the file that a track of a CUE sheet is, by which it
 * is found again when its sheet was renamed or numbered anew. [cueImageId] is the MediaStore id of
 * that file, which stays the same when its folder is moved.
 */
@Entity(tableName = "removed_songs")
data class RemovedSongEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "artist_name") val artistName: String,
    @ColumnInfo(name = "album_name") val albumName: String,
    @ColumnInfo(name = "track_number") val trackNumber: Int,
    @ColumnInfo(name = "duration") val duration: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "media_store_date_added") val mediaStoreDateAdded: Long,
    @ColumnInfo(name = "mb_recording_id") val mbRecordingId: String? = null,
    @ColumnInfo(name = "mb_release_id") val mbReleaseId: String? = null,
    @ColumnInfo(name = "mb_artist_id") val mbArtistId: String? = null,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "hidden_at") val hiddenAt: Long? = null,
    @ColumnInfo(name = "cue_start_ms") val cueStartMs: Long? = null,
    @ColumnInfo(name = "cue_end_ms") val cueEndMs: Long? = null,
    @ColumnInfo(name = "cue_image_id") val cueImageId: Long? = null
)

/** The song as far as it can be listed: it has no library row to play or open. Reads the disk. */
fun RemovedSongEntity.toSong(): Song = Song.emptySong().copy(
    id = songId.toString(),
    title = title,
    artist = artistName,
    album = albumName,
    path = filePath,
    albumArtUriString = LocalArtworkUri.buildSongUriForFile(songId, filePath),
    duration = duration,
    trackNumber = trackNumber
)
