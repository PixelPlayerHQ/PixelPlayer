package com.lostf1sh.pixelplayeross.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Navidrome/Subsonic cached data. Every read and write is scoped to one
 * account ([NavidromeSongEntity.accountId]), so accounts never see or replace each other's rows.
 */
@Dao
interface NavidromeDao {

    /**
     * One row per server song of [accountId]: the library copy where there is one, otherwise one
     * playlist copy. The table holds a row per playlist a song is in, which the unified library
     * must not repeat.
     */
    @Query("""
        SELECT * FROM navidrome_songs
        WHERE account_id = :accountId AND (
            playlist_id = :libraryPlaylistId
            OR id IN (
                SELECT MIN(id) FROM navidrome_songs
                WHERE account_id = :accountId AND navidrome_id NOT IN (
                    SELECT navidrome_id FROM navidrome_songs
                    WHERE account_id = :accountId AND playlist_id = :libraryPlaylistId
                )
                GROUP BY navidrome_id
            )
        )
        ORDER BY date_added DESC
    """)
    suspend fun getDistinctNavidromeSongs(accountId: String, libraryPlaylistId: String): List<NavidromeSongEntity>

    @Query("SELECT * FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = :playlistId ORDER BY date_added DESC")
    fun getSongsByPlaylist(accountId: String, playlistId: String): Flow<List<NavidromeSongEntity>>

    @Query("SELECT COUNT(*) FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = '__library__'")
    fun getLibrarySongCount(accountId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = '__library__'")
    suspend fun getLibrarySongCountOnce(accountId: String): Int

    @Query("SELECT * FROM navidrome_songs WHERE account_id = :accountId AND navidrome_id = :navidromeId LIMIT 1")
    suspend fun getSongByNavidromeId(accountId: String, navidromeId: String): NavidromeSongEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongs(songs: List<NavidromeSongEntity>)

    @Query("DELETE FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = :playlistId")
    suspend fun deleteSongsByPlaylist(accountId: String, playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: NavidromePlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylists(playlists: List<NavidromePlaylistEntity>)

    @Query("SELECT * FROM navidrome_playlists WHERE account_id = :accountId ORDER BY name ASC")
    fun getAllPlaylists(accountId: String): Flow<List<NavidromePlaylistEntity>>

    @Query("SELECT * FROM navidrome_playlists WHERE account_id = :accountId")
    suspend fun getAllPlaylistsList(accountId: String): List<NavidromePlaylistEntity>

    @Query("SELECT * FROM navidrome_playlists WHERE account_id = :accountId AND id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(accountId: String, playlistId: String): NavidromePlaylistEntity?

    @Query("DELETE FROM navidrome_playlists WHERE account_id = :accountId AND id = :playlistId")
    suspend fun deletePlaylist(accountId: String, playlistId: String)

    @Query("DELETE FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = '__library__'")
    suspend fun clearLibrarySongs(accountId: String)

    /**
     * Atomically replaces [accountId]'s cached library songs — clear+insert as two separate calls
     * leaves the cache empty if the process dies in between.
     */
    @Transaction
    suspend fun replaceLibrarySongs(accountId: String, songs: List<NavidromeSongEntity>) {
        require(songs.all { it.accountId == accountId }) { "Songs of another account" }
        clearLibrarySongs(accountId)
        insertSongs(songs)
    }

    /**
     * Writes one playlist sync of [accountId] at once: removes [removedPlaylistIds] with their
     * songs, upserts [playlists], and replaces the songs of each playlist in [songsByPlaylist].
     */
    @Transaction
    suspend fun applyPlaylistSync(
        accountId: String,
        playlists: List<NavidromePlaylistEntity>,
        removedPlaylistIds: List<String>,
        songsByPlaylist: Map<String, List<NavidromeSongEntity>>
    ) {
        removedPlaylistIds.forEach { playlistId ->
            deleteSongsByPlaylist(accountId, playlistId)
            deletePlaylist(accountId, playlistId)
        }
        insertPlaylists(playlists)
        songsByPlaylist.forEach { (playlistId, songs) ->
            deleteSongsByPlaylist(accountId, playlistId)
            insertSongs(songs)
        }
    }

    @Query("DELETE FROM navidrome_songs WHERE account_id = :accountId")
    suspend fun clearAccountSongs(accountId: String)

    @Query("DELETE FROM navidrome_playlists WHERE account_id = :accountId")
    suspend fun clearAccountPlaylists(accountId: String)

    /** Removes every cached row of [accountId]. */
    @Transaction
    suspend fun clearAccount(accountId: String) {
        clearAccountSongs(accountId)
        clearAccountPlaylists(accountId)
    }
}
