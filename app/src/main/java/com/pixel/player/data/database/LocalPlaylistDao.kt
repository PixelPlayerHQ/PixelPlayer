package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.isAppPlaylistSource
import kotlinx.coroutines.flow.Flow

data class PlaylistSourceRow(
    val id: String,
    val source: String
)

/** The part of a playlist there are songs for. [coverSongIds] are its first four, separated by commas. */
data class PlaylistPreviewRow(
    @ColumnInfo(name = "playlist_id")
    val playlistId: String,
    @ColumnInfo(name = "song_count")
    val songCount: Int,
    @ColumnInfo(name = "cover_song_ids")
    val coverSongIds: String?
)

/** A change to a playlist, worked out from the playlist as it is stored at that moment. */
fun interface PlaylistChange {
    /** @return the playlist to save, or null to leave [stored] alone. */
    fun applyTo(stored: Playlist): Playlist?
}

/** A playlist before and after a [PlaylistChange]. */
data class PlaylistEdit(val before: Playlist, val after: Playlist)

/**
 * Condition on an entry of a playlist left-joined with `songs`: its page lists the song. That is one
 * in the library outside the excluded folders, or one of YouTube Music that was taken out of it.
 */
private const val IS_LISTED = """
    CASE WHEN songs.id IS NOT NULL THEN """ + IN_INCLUDED_FOLDER + """
    ELSE EXISTS (
        SELECT 1 FROM youtube_tracks
        WHERE youtube_tracks.song_id = CAST(playlist_songs.song_id AS INTEGER)
    ) END
"""

@Dao
interface LocalPlaylistDao {
    @Transaction
    @Query("SELECT * FROM playlists ORDER BY last_modified DESC")
    fun observePlaylistsWithSongs(): Flow<List<PlaylistWithSongsEntity>>

    @Transaction
    @Query("SELECT * FROM playlists ORDER BY last_modified DESC")
    suspend fun getPlaylistsWithSongs(): List<PlaylistWithSongsEntity>

    @Transaction
    @Query("SELECT * FROM playlists WHERE id IN (:playlistIds) ORDER BY last_modified DESC")
    suspend fun getPlaylistsWithSongsByIds(playlistIds: List<String>): List<PlaylistWithSongsEntity>

    /** The playlists without their songs. */
    @Query("SELECT * FROM playlists ORDER BY last_modified DESC")
    fun observePlaylistRows(): Flow<List<PlaylistEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM playlists WHERE cover_image_uri = :coverImageUri)")
    suspend fun isCoverUsed(coverImageUri: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM playlists WHERE cover_icon_name = :coverIconName)")
    suspend fun isCoverIconUsed(coverIconName: String): Boolean

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylistWithSongs(playlistId: String): Flow<PlaylistWithSongsEntity?>

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistWithSongsById(playlistId: String): PlaylistWithSongsEntity?

    /**
     * Counts the songs the playlist's page lists, so without the ones in excluded folders.
     * Playlist songs are stored as text and the cast is on their side, so each song is found by its row id.
     */
    @Query(
        """
        SELECT playlists.id AS playlist_id,
            (
                SELECT COUNT(*) FROM playlist_songs
                LEFT JOIN songs ON songs.id = CAST(playlist_songs.song_id AS INTEGER)
                WHERE playlist_songs.playlist_id = playlists.id
                AND """ + IS_LISTED + """
            ) AS song_count,
            (
                SELECT GROUP_CONCAT(song_id) FROM (
                    SELECT playlist_songs.song_id FROM playlist_songs
                    LEFT JOIN songs ON songs.id = CAST(playlist_songs.song_id AS INTEGER)
                    WHERE playlist_songs.playlist_id = playlists.id
                    AND """ + IS_LISTED + """
                    ORDER BY playlist_songs.sort_order LIMIT 4
                )
            ) AS cover_song_ids
        FROM playlists
        """
    )
    fun observePlaylistPreviews(): Flow<List<PlaylistPreviewRow>>

    @Query("SELECT DISTINCT playlist_id FROM playlist_songs WHERE song_id = :songId")
    suspend fun getIdsOfPlaylistsWithSong(songId: String): List<String>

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

    /** Stores [playlist] with [songIds] as its songs, replacing a playlist that already has its id. */
    @Transaction
    suspend fun insertPlaylist(playlist: PlaylistEntity, songIds: List<String>) {
        upsertPlaylist(playlist)
        replacePlaylistSongs(playlist.id, songIds)
    }

    /**
     * Saves [change] applied to [playlistId]. Reading and writing are one transaction, so neither
     * this nor another edit made at the same time gets lost.
     *
     * @return the playlist before and after, or null when there is none or [change] left it alone.
     */
    @Transaction
    suspend fun editPlaylist(playlistId: String, change: PlaylistChange): PlaylistEdit? {
        val before = getPlaylistWithSongsById(playlistId)?.toPlaylist() ?: return null
        val after = change.applyTo(before) ?: return null
        val entity = after.toEntity()
        if (entity != before.toEntity()) updatePlaylist(entity)
        if (after.songIds != before.songIds) replacePlaylistSongs(playlistId, after.songIds)
        return PlaylistEdit(before, after)
    }

    @Query("UPDATE playlist_songs SET playlist_id = :newId WHERE playlist_id = :oldId")
    suspend fun movePlaylistSongs(oldId: String, newId: String)

    @Query("DELETE FROM transition_rules WHERE playlistId = :playlistId")
    suspend fun clearTransitionRules(playlistId: String)

    @Query("UPDATE transition_rules SET playlistId = :newId WHERE playlistId = :oldId")
    suspend fun moveTransitionRules(oldId: String, newId: String)

    /**
     * Gives playlist [oldId] with its songs and transition rules the id [newId] and [source],
     * replacing a playlist that already has that id.
     *
     * @return whether [oldId] exists; nothing changes otherwise.
     */
    @Transaction
    suspend fun rekeyPlaylist(oldId: String, newId: String, source: String): Boolean {
        val playlist = getPlaylistById(oldId) ?: return false
        clearPlaylistSongs(newId)
        movePlaylistSongs(oldId, newId)
        clearTransitionRules(newId)
        moveTransitionRules(oldId, newId)
        upsertPlaylist(playlist.copy(id = newId, source = source))
        deletePlaylist(oldId)
        return true
    }

    @Query("SELECT id, source FROM playlists")
    suspend fun getPlaylistSources(): List<PlaylistSourceRow>

    /** Replaces the playlists made in the app and leaves the copies of server playlists as they are. */
    @Transaction
    suspend fun replaceAppPlaylists(playlists: List<Pair<PlaylistEntity, List<String>>>) {
        val (appPlaylists, serverPlaylists) = getPlaylistSources().partition { isAppPlaylistSource(it.source) }
        appPlaylists.forEach { deletePlaylistWithSongs(it.id) }
        val serverIds = serverPlaylists.mapTo(HashSet()) { it.id }
        playlists.forEach { (entity, songIds) ->
            if (entity.id in serverIds) return@forEach
            insertPlaylist(entity, songIds)
        }
    }

    @Transaction
    suspend fun replaceAllPlaylistsTransactional(playlists: List<Pair<PlaylistEntity, List<String>>>) {
        clearAllPlaylistSongs()
        clearAllPlaylists()
        playlists.forEach { (entity, songIds) -> insertPlaylist(entity, songIds) }
    }
}
