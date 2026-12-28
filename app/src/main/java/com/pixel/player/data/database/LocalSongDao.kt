package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** The file a stored local song was read from. */
data class LocalSongFile(
    val id: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "media_store_date_added") val mediaStoreDateAdded: Long,
    val duration: Long
)

/** A stored track of a CUE sheet: the part of the album image it plays. */
data class LocalCueTrack(
    val id: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "content_uri_string") val contentUriString: String,
    @ColumnInfo(name = "cue_start_ms") val startMs: Long,
    @ColumnInfo(name = "cue_end_ms") val endMs: Long
)

data class SongCover(
    val id: Long,
    @ColumnInfo(name = "album_art_uri_string") val albumArtUriString: String?
)

/** What tells one local recording from another when its MediaStore id changed. */
data class LocalSongTags(
    val id: Long,
    val title: String,
    @ColumnInfo(name = "artist_name") val artistName: String,
    @ColumnInfo(name = "album_name") val albumName: String,
    @ColumnInfo(name = "track_number") val trackNumber: Int,
    val duration: Long,
    @ColumnInfo(name = "file_path") val filePath: String
)

/**
 * Local songs that leave the library and come back, and the rows that belong to a song by its id.
 * [LocalSongStore] combines these into transactions.
 */
@Dao
interface LocalSongDao {

    /** Files on disk: CUE tracks are windows into an image another row already stands for. */
    @Transaction
    @Query("SELECT id, file_path, media_store_date_added, duration FROM songs WHERE source_type = 0 AND cue_start_ms IS NULL")
    suspend fun getLibraryFiles(): List<LocalSongFile>

    @Transaction
    @Query("SELECT id, title, artist_name, album_name, track_number, duration, file_path FROM songs WHERE source_type = 0 AND cue_start_ms IS NULL")
    suspend fun getLibraryTags(): List<LocalSongTags>

    @Query("""
        SELECT id, file_path, content_uri_string, cue_start_ms, cue_end_ms FROM songs
        WHERE source_type = 0 AND cue_start_ms IS NOT NULL AND cue_end_ms IS NOT NULL
    """)
    suspend fun getCueTracks(): List<LocalCueTrack>

    @Query("SELECT * FROM removed_songs WHERE cue_start_ms IS NOT NULL AND cue_end_ms IS NOT NULL")
    suspend fun getRemovedCueTracks(): List<RemovedSongEntity>

    @Transaction
    @Query("SELECT * FROM removed_songs")
    suspend fun getRemovedSongs(): List<RemovedSongEntity>

    /** Every folder with local songs in the library. */
    @Query("SELECT DISTINCT parent_directory_path FROM songs WHERE source_type = 0")
    fun getLibraryFolders(): Flow<List<String>>

    @Query("SELECT * FROM excluded_folders")
    suspend fun getExcludedFolders(): List<ExcludedFolderEntity>

    @Query("SELECT path FROM excluded_folders ORDER BY path")
    fun observeExcludedFolders(): Flow<List<String>>

    @Insert
    suspend fun insertExcludedFolders(folders: List<ExcludedFolderEntity>)

    @Delete
    suspend fun deleteExcludedFolders(folders: List<ExcludedFolderEntity>)

    /** Hides the songs in [paths], and only those. Writes nothing without a change: each write reloads every song list. */
    @Transaction
    suspend fun setExcludedFolders(paths: Set<String>) {
        val stored = getExcludedFolders().toSet()
        val folders = paths.mapTo(HashSet(), ::ExcludedFolderEntity)
        if (stored == folders) return
        deleteExcludedFolders((stored - folders).toList())
        insertExcludedFolders((folders - stored).toList())
    }

    @Transaction
    @Query("""
        SELECT id, file_path, media_store_date_added, duration FROM songs
        WHERE source_type = 0 AND album_art_uri_string IS NULL
    """)
    suspend fun getFilesWithoutCover(): List<LocalSongFile>

    @Update(entity = SongEntity::class)
    suspend fun updateSongCovers(covers: List<SongCover>)

    @Query("""
        UPDATE albums
        SET album_art_uri_string = (
            SELECT songs.album_art_uri_string FROM songs
            WHERE songs.album_id = albums.id AND songs.source_type = 0
              AND songs.album_art_uri_string IS NOT NULL
            ORDER BY songs.id
            LIMIT 1
        )
        WHERE album_art_uri_string IS NULL
          AND EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id AND songs.source_type = 0)
    """)
    suspend fun fillLocalAlbumCovers()

    @Query("SELECT * FROM removed_songs WHERE song_id IN (:songIds)")
    suspend fun getRemovedSongsByIds(songIds: List<Long>): List<RemovedSongEntity>

    @Transaction
    @Query("SELECT * FROM removed_songs WHERE deleted_at IS NOT NULL")
    suspend fun getDeletedSongs(): List<RemovedSongEntity>

    /** Drops the likes of songs that were deleted before [cutoff] and have not come back. */
    @Query("DELETE FROM favorites WHERE songId IN (SELECT song_id FROM removed_songs WHERE deleted_at < :cutoff)")
    suspend fun deleteLikesOfSongsDeletedBefore(cutoff: Long)

    @Query("DELETE FROM lyrics WHERE songId IN (SELECT song_id FROM removed_songs WHERE deleted_at < :cutoff)")
    suspend fun deleteLyricsOfSongsDeletedBefore(cutoff: Long)

    @Query("DELETE FROM lyrics_lookups WHERE songId IN (SELECT song_id FROM removed_songs WHERE deleted_at < :cutoff)")
    suspend fun deleteLyricsLookupsOfSongsDeletedBefore(cutoff: Long)

    /** Songs deleted before [cutoff] that no playlist, play, bookmark or transition names. */
    @Query("""
        SELECT song_id FROM removed_songs
        WHERE deleted_at < :cutoff
        AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM playlist_songs)
        AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM song_engagements)
        AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM playback_events)
        AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM audio_bookmarks)
        AND CAST(song_id AS TEXT) NOT IN (SELECT fromTrackId FROM transition_rules WHERE fromTrackId IS NOT NULL)
        AND CAST(song_id AS TEXT) NOT IN (SELECT toTrackId FROM transition_rules WHERE toTrackId IS NOT NULL)
    """)
    suspend fun getUnusedSongIdsDeletedBefore(cutoff: Long): List<Long>

    @Insert
    suspend fun insertSongIdMoves(moves: List<SongIdMoveEntity>)

    @Transaction
    @Query("SELECT * FROM song_id_moves ORDER BY id")
    suspend fun getSongIdMoves(): List<SongIdMoveEntity>

    @Query("DELETE FROM song_id_moves WHERE id <= :lastId")
    suspend fun deleteSongIdMovesUpTo(lastId: Long)

    /** Notes [songIds]. The id of a CUE track's image is the number its content URI ends with. */
    @Query("""
        INSERT OR REPLACE INTO removed_songs (
            song_id, title, artist_name, album_name, track_number, duration, file_path,
            media_store_date_added, mb_recording_id, mb_release_id, mb_artist_id, deleted_at, hidden_at,
            cue_start_ms, cue_end_ms, cue_image_id
        )
        SELECT id, title, artist_name, album_name, track_number, duration, file_path,
            media_store_date_added, mb_recording_id, mb_release_id, mb_artist_id, :deletedAt, :hiddenAt,
            cue_start_ms, cue_end_ms,
            CASE WHEN cue_start_ms IS NOT NULL THEN
                CAST(substr(content_uri_string, length(rtrim(content_uri_string, '0123456789')) + 1) AS INTEGER)
            END
        FROM songs WHERE id IN (:songIds)
    """)
    suspend fun recordRemovedSongs(songIds: List<Long>, deletedAt: Long?, hiddenAt: Long? = null)

    /** Songs the user hid, the last hidden first, without those whose file is gone. */
    @Transaction
    @Query("""
        SELECT * FROM removed_songs WHERE hidden_at IS NOT NULL AND deleted_at IS NULL
        ORDER BY hidden_at DESC, title, song_id
    """)
    fun observeHiddenSongs(): Flow<List<RemovedSongEntity>>

    /** Every song the user hid, also those whose file is gone and may return. */
    @Transaction
    @Query("SELECT * FROM removed_songs WHERE hidden_at IS NOT NULL ORDER BY song_id")
    suspend fun getAllHiddenSongs(): List<RemovedSongEntity>

    /** Null shows the songs again: the next scan brings them back. */
    @Query("UPDATE removed_songs SET hidden_at = :hiddenAt WHERE song_id IN (:songIds)")
    suspend fun setHiddenAt(songIds: List<Long>, hiddenAt: Long?)

    @Query("UPDATE removed_songs SET deleted_at = :deletedAt WHERE song_id IN (:songIds)")
    suspend fun setDeletedAt(songIds: List<Long>, deletedAt: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRemovedSongs(songs: List<RemovedSongEntity>)

    @Query("""
        UPDATE songs SET mb_recording_id = :recordingId, mb_release_id = :releaseId, mb_artist_id = :artistId
        WHERE id = :songId AND mb_recording_id IS NULL
    """)
    suspend fun fillMusicBrainzIds(songId: Long, recordingId: String, releaseId: String?, artistId: String?)

    @Query("SELECT * FROM favorites WHERE songId IN (:songIds)")
    suspend fun getFavorites(songIds: List<Long>): List<FavoritesEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorites(favorites: List<FavoritesEntity>)

    @Query("SELECT * FROM lyrics WHERE songId IN (:songIds)")
    suspend fun getLyrics(songIds: List<Long>): List<LyricsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLyrics(lyrics: List<LyricsEntity>)

    @Query("SELECT * FROM lyrics_lookups WHERE songId IN (:songIds)")
    suspend fun getLyricsLookups(songIds: List<Long>): List<LyricsLookupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLyricsLookups(lookups: List<LyricsLookupEntity>)

    @Query("SELECT * FROM song_engagements WHERE song_id IN (:songIds)")
    suspend fun getEngagements(songIds: List<String>): List<SongEngagementEntity>

    @Query("DELETE FROM song_engagements WHERE song_id IN (:songIds)")
    suspend fun deleteEngagements(songIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEngagements(engagements: List<SongEngagementEntity>)

    @Query("SELECT * FROM playlist_songs WHERE song_id IN (:songIds)")
    suspend fun getPlaylistEntries(songIds: List<String>): List<PlaylistSongEntity>

    @Delete
    suspend fun deletePlaylistEntries(entries: List<PlaylistSongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replacePlaylistEntries(entries: List<PlaylistSongEntity>)

    @Transaction
    @Query("SELECT * FROM playback_events WHERE song_id IN (:songIds)")
    suspend fun getPlaybackEvents(songIds: List<String>): List<PlaybackEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replacePlaybackEvents(events: List<PlaybackEventEntity>)

    @Query("SELECT * FROM audio_bookmarks WHERE song_id IN (:songIds)")
    suspend fun getBookmarks(songIds: List<String>): List<AudioBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceBookmarks(bookmarks: List<AudioBookmarkEntity>)

    @Query("SELECT * FROM transition_rules WHERE fromTrackId IN (:songIds)")
    suspend fun getTransitionsFrom(songIds: List<String>): List<TransitionRuleEntity>

    @Query("SELECT * FROM transition_rules WHERE toTrackId IN (:songIds)")
    suspend fun getTransitionsTo(songIds: List<String>): List<TransitionRuleEntity>

    @Delete
    suspend fun deleteTransitions(rules: List<TransitionRuleEntity>)

    /** Keeps an existing rule between the same two songs. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransitions(rules: List<TransitionRuleEntity>)
}
