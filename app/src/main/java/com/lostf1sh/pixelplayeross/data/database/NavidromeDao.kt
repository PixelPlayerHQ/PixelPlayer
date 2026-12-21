package com.lostf1sh.pixelplayeross.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Navidrome/Subsonic cached data.
 */
@Dao
interface NavidromeDao {

    @Query("SELECT * FROM navidrome_songs ORDER BY date_added DESC")
    fun getAllNavidromeSongs(): Flow<List<NavidromeSongEntity>>

    /**
     * One row per server song: the library copy where there is one, otherwise one playlist copy.
     * The table holds a row per playlist a song is in, which the unified library must not repeat.
     */
    @Query("""
        SELECT * FROM navidrome_songs
        WHERE playlist_id = :libraryPlaylistId
            OR id IN (
                SELECT MIN(id) FROM navidrome_songs
                WHERE navidrome_id NOT IN (
                    SELECT navidrome_id FROM navidrome_songs WHERE playlist_id = :libraryPlaylistId
                )
                GROUP BY navidrome_id
            )
        ORDER BY date_added DESC
    """)
    suspend fun getDistinctNavidromeSongs(libraryPlaylistId: String): List<NavidromeSongEntity>

    @Query("SELECT * FROM navidrome_songs WHERE playlist_id = :playlistId ORDER BY date_added DESC")
    fun getSongsByPlaylist(playlistId: String): Flow<List<NavidromeSongEntity>>

    @Query("SELECT COUNT(*) FROM navidrome_songs WHERE playlist_id = '__library__'")
    fun getLibrarySongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM navidrome_songs WHERE playlist_id = '__library__'")
    suspend fun getLibrarySongCountOnce(): Int

    @Query("SELECT * FROM navidrome_songs WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%'")
    fun searchSongs(query: String): Flow<List<NavidromeSongEntity>>

    @Query("SELECT * FROM navidrome_songs WHERE id IN (:ids)")
    fun getSongsByIds(ids: List<String>): Flow<List<NavidromeSongEntity>>

    @Query("SELECT * FROM navidrome_songs WHERE navidrome_id = :navidromeId LIMIT 1")
    suspend fun getSongByNavidromeId(navidromeId: String): NavidromeSongEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongs(songs: List<NavidromeSongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(song: NavidromeSongEntity)

    @Query("DELETE FROM navidrome_songs WHERE id = :songId")
    suspend fun deleteSong(songId: String)

    @Query("DELETE FROM navidrome_songs WHERE playlist_id = :playlistId")
    suspend fun deleteSongsByPlaylist(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: NavidromePlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylists(playlists: List<NavidromePlaylistEntity>)

    @Query("SELECT * FROM navidrome_playlists ORDER BY name ASC")
    fun getAllPlaylists(): Flow<List<NavidromePlaylistEntity>>

    @Query("SELECT * FROM navidrome_playlists")
    suspend fun getAllPlaylistsList(): List<NavidromePlaylistEntity>

    @Query("SELECT * FROM navidrome_playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): NavidromePlaylistEntity?

    @Query("DELETE FROM navidrome_playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("SELECT COUNT(*) FROM navidrome_playlists")
    suspend fun getPlaylistCount(): Int

    @Query("SELECT DISTINCT navidrome_id FROM navidrome_songs")
    suspend fun getAllDistinctNavidromeIds(): List<String>

    @Query("DELETE FROM navidrome_songs WHERE playlist_id = '__library__'")
    suspend fun clearLibrarySongs()

    /**
     * Atomically replaces the cached library songs — clear+insert as two separate calls
     * leaves the cache empty if the process dies in between.
     */
    @Transaction
    suspend fun replaceLibrarySongs(songs: List<NavidromeSongEntity>) {
        clearLibrarySongs()
        insertSongs(songs)
    }

    /**
     * Writes one playlist sync at once: removes [removedPlaylistIds] with their songs, upserts
     * [playlists], and replaces the songs of each playlist in [songsByPlaylist].
     */
    @Transaction
    suspend fun applyPlaylistSync(
        playlists: List<NavidromePlaylistEntity>,
        removedPlaylistIds: List<String>,
        songsByPlaylist: Map<String, List<NavidromeSongEntity>>
    ) {
        removedPlaylistIds.forEach { playlistId ->
            deleteSongsByPlaylist(playlistId)
            deletePlaylist(playlistId)
        }
        insertPlaylists(playlists)
        songsByPlaylist.forEach { (playlistId, songs) ->
            deleteSongsByPlaylist(playlistId)
            insertSongs(songs)
        }
    }

    @Query("DELETE FROM navidrome_songs")
    suspend fun clearAllSongs()

    @Query("DELETE FROM navidrome_playlists")
    suspend fun clearAllPlaylists()
}
