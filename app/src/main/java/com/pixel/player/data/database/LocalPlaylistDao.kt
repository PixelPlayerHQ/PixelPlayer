package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalPlaylistDao {
    @Transaction
    @Query("SELECT * FROM playlists ORDER BY last_modified DESC")
    fun observePlaylistsWithSongs(): Flow<List<PlaylistWithSongsEntity>>

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylistWithSongs(playlistId: String): Flow<PlaylistWithSongsEntity?>

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistWithSongsById(playlistId: String): PlaylistWithSongsEntity?

    @Query("SELECT * FROM playlist_songs WHERE playlist_id = :playlistId ORDER BY sort_order ASC")
    fun observePlaylistSongs(playlistId: String): Flow<List<PlaylistSongEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): PlaylistEntity?

    @Query("SELECT COUNT(*) FROM playlists")
    suspend fun getPlaylistCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(entity: PlaylistEntity)

    @Update
    suspend fun updatePlaylist(entity: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Transaction
    suspend fun deletePlaylistWithSongs(playlistId: String) {
        clearPlaylistSongs(playlistId)
        deletePlaylist(playlistId)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylistSongs(entities: List<PlaylistSongEntity>)

    @Query("DELETE FROM playlist_songs WHERE playlist_id = :playlistId")
    suspend fun clearPlaylistSongs(playlistId: String)

    @Query("DELETE FROM playlist_songs")
    suspend fun clearAllPlaylistSongs()

    @Query("DELETE FROM playlists")
    suspend fun clearAllPlaylists()

    @Transaction
    suspend fun replacePlaylistSongs(playlistId: String, songIds: List<String>) {
        clearPlaylistSongs(playlistId)
        if (songIds.isEmpty()) return
        val rows = songIds.mapIndexed { index, songId ->
            PlaylistSongEntity(
                playlistId = playlistId,
                songId = songId,
                sortOrder = index
            )
        }
        upsertPlaylistSongs(rows)
    }

    /**
     * [replacePlaylistSongs], but only while the playlist still exists, so a playlist deleted
     * meanwhile doesn't get song rows back. The playlist row itself is left as it is.
     *
     * @return whether the playlist exists and its songs were replaced.
     */
    @Transaction
    suspend fun replaceSongsOfExistingPlaylist(playlistId: String, songIds: List<String>): Boolean {
        if (getPlaylistById(playlistId) == null) return false
        replacePlaylistSongs(playlistId, songIds)
        return true
    }

    @Query("UPDATE playlist_songs SET playlist_id = :newId WHERE playlist_id = :oldId")
    suspend fun movePlaylistSongs(oldId: String, newId: String)

    /**
     * Gives playlist [oldId] with its songs the id [newId] and [source], replacing a playlist that
     * already has that id.
     *
     * @return whether [oldId] exists; nothing changes otherwise.
     */
    @Transaction
    suspend fun rekeyPlaylist(oldId: String, newId: String, source: String): Boolean {
        val playlist = getPlaylistById(oldId) ?: return false
        clearPlaylistSongs(newId)
        movePlaylistSongs(oldId, newId)
        upsertPlaylist(playlist.copy(id = newId, source = source))
        deletePlaylist(oldId)
        return true
    }

    @Transaction
    suspend fun replaceAllPlaylistsTransactional(playlists: List<Pair<PlaylistEntity, List<String>>>) {
        clearAllPlaylistSongs()
        clearAllPlaylists()
        playlists.forEach { (entity, songIds) ->
            upsertPlaylist(entity)
            replacePlaylistSongs(entity.id, songIds)
        }
    }
}
