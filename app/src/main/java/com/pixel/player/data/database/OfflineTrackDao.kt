package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineTrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OfflineTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<OfflineTrackEntity>)

    @Query("SELECT * FROM offline_tracks WHERE source_uri = :sourceUri LIMIT 1")
    fun observeBySourceUri(sourceUri: String): Flow<OfflineTrackEntity?>

    @Query("SELECT * FROM offline_tracks WHERE source_uri = :sourceUri LIMIT 1")
    suspend fun getBySourceUri(sourceUri: String): OfflineTrackEntity?

    @Query("SELECT * FROM offline_tracks WHERE source_uri IN (:sourceUris)")
    suspend fun getBySourceUris(sourceUris: List<String>): List<OfflineTrackEntity>

    @Query("SELECT * FROM offline_tracks WHERE download_id = :downloadId LIMIT 1")
    suspend fun getByDownloadId(downloadId: String): OfflineTrackEntity?

    @Query("SELECT download_id FROM offline_tracks")
    suspend fun getAllDownloadIds(): List<String>

    @Query("SELECT source_uri FROM offline_tracks WHERE state = 'complete' AND source_uri IN (:sourceUris)")
    fun observeCompletedUris(sourceUris: List<String>): Flow<List<String>>

    @Query("SELECT source_uri FROM offline_tracks WHERE state = 'complete'")
    suspend fun getCompletedUris(): List<String>

    /**
     * Running downloads, then waiting ones in the order they start in, then finished and failed
     * ones, the latest first. Progress updates don't move a running download.
     */
    @Query(
        """
        SELECT * FROM offline_tracks
        ORDER BY
            CASE state WHEN 'downloading' THEN 0 WHEN 'queued' THEN 1 ELSE 2 END,
            CASE WHEN state IN ('downloading', 'queued') THEN created_at END,
            CASE WHEN state IN ('downloading', 'queued') THEN download_id END,
            updated_at DESC
        """
    )
    fun observeAll(): Flow<List<OfflineTrackEntity>>

    @Query(
        "SELECT * FROM offline_tracks WHERE state = 'queued' " +
            "ORDER BY created_at ASC, download_id ASC LIMIT :limit"
    )
    suspend fun getQueuedDownloads(limit: Int): List<OfflineTrackEntity>

    @Query(
        "SELECT * FROM offline_tracks WHERE state = 'queued' AND error_code = :errorCode " +
            "ORDER BY created_at ASC, download_id ASC"
    )
    suspend fun getQueuedWithError(errorCode: String): List<OfflineTrackEntity>

    @Query("SELECT COUNT(*) FROM offline_tracks WHERE state = 'failed'")
    suspend fun countFailed(): Int

    @Query("SELECT * FROM offline_tracks WHERE state = 'downloading'")
    suspend fun getDownloading(): List<OfflineTrackEntity>

    @Query(
        """
        UPDATE offline_tracks
        SET state = :state,
            bytes_downloaded = :bytesDownloaded,
            total_bytes = :totalBytes,
            local_path = :localPath,
            error_code = :errorCode,
            updated_at = :updatedAt
        WHERE download_id = :downloadId AND attempt_id = :attemptId
        """
    )
    suspend fun updateState(
        downloadId: String,
        attemptId: String,
        state: String,
        bytesDownloaded: Long,
        totalBytes: Long?,
        localPath: String?,
        errorCode: String?,
        updatedAt: Long
    ): Int

    @Query("UPDATE offline_tracks SET export_uri = :exportUri WHERE download_id = :downloadId")
    suspend fun setExportUri(downloadId: String, exportUri: String?)

    @Query(
        "SELECT EXISTS(SELECT 1 FROM offline_tracks " +
            "WHERE download_id = :downloadId AND attempt_id = :attemptId)"
    )
    suspend fun isCurrentAttempt(downloadId: String, attemptId: String): Boolean

    @Query("DELETE FROM offline_tracks WHERE source_uri = :sourceUri")
    suspend fun deleteBySourceUri(sourceUri: String)

    @Query("DELETE FROM offline_tracks WHERE source_uri IN (:sourceUris)")
    suspend fun deleteBySourceUris(sourceUris: List<String>)

    @Query("DELETE FROM offline_tracks WHERE source_uri = :sourceUri AND attempt_id = :attemptId")
    suspend fun deleteBySourceUriForAttempt(sourceUri: String, attemptId: String): Int

    @Query("DELETE FROM offline_tracks WHERE download_id = :downloadId")
    suspend fun deleteByDownloadId(downloadId: String)

    @Query("DELETE FROM offline_tracks")
    suspend fun deleteAll()
}
