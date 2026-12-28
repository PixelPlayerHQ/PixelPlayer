package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent state for the app's own copy of a cloud track.
 *
 * [sourceUri] remains the canonical identity (for example `navidrome://abc`). The player can
 * therefore resolve an existing queue item to [localPath] without rewriting the library row.
 */
@Entity(
    tableName = "offline_tracks",
    indices = [
        Index(value = ["source_uri"], unique = true),
        Index(value = ["song_id"]),
        Index(value = ["state", "updated_at"]),
        Index(value = ["state", "created_at"]),
        Index(value = ["updated_at"])
    ]
)
data class OfflineTrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "download_id") val downloadId: String,
    /** Ownership token that prevents a superseded worker from updating a newer attempt. */
    @ColumnInfo(name = "attempt_id") val attemptId: String,
    @ColumnInfo(name = "song_id") val songId: String,
    @ColumnInfo(name = "source_uri") val sourceUri: String,
    val provider: String,
    val title: String,
    val artist: String? = null,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    @ColumnInfo(name = "local_path") val localPath: String?,
    val state: String,
    @ColumnInfo(name = "bytes_downloaded") val bytesDownloaded: Long = 0L,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** `OfflineDownloadError.code` of what stopped the download, also while it waits to go on. */
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    /** The copy the app wrote to the export folder; exporting again replaces that file. */
    @ColumnInfo(name = "export_uri") val exportUri: String? = null
)

/** What tells whether a file belongs to a download. */
data class OfflineFileOwner(
    @ColumnInfo(name = "download_id") val downloadId: String,
    @ColumnInfo(name = "attempt_id") val attemptId: String,
    val state: String,
    @ColumnInfo(name = "local_path") val localPath: String?
)
