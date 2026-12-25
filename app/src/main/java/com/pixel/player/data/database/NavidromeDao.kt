package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** When a server song was added, as cached. */
data class NavidromeSongDateAdded(val navidromeId: String, val dateAdded: Long)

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

    /** [accountId]'s cached library, newest first. */
    @Query("SELECT * FROM navidrome_songs WHERE account_id = :accountId AND playlist_id = '__library__' ORDER BY date_added DESC")
    fun getLibrarySongs(accountId: String): Flow<List<NavidromeSongEntity>>

    /** Whether one of [playlistIds] has a cached song that isn't in the cached library. */
    @Query("""
        SELECT EXISTS (
            SELECT 1 FROM navidrome_songs
            WHERE account_id = :accountId AND playlist_id IN (:playlistIds) AND navidrome_id NOT IN (
                SELECT navidrome_id FROM navidrome_songs
                WHERE account_id = :accountId AND playlist_id = '__library__'
            )
        )
    """)
    suspend fun hasSongsOutsideLibrary(accountId: String, playlistIds: List<String>): Boolean

    /** How many of the distinct [navidromeIds] are in the cached library. */
    @Query("""
        SELECT COUNT(*) FROM navidrome_songs
        WHERE account_id = :accountId AND playlist_id = '__library__' AND navidrome_id IN (:navidromeIds)
    """)
    suspend fun countLibrarySongs(accountId: String, navidromeIds: List<String>): Int

    /** When the cached ones of [navidromeIds] were first added. */
    @Query("""
        SELECT navidrome_id AS navidromeId, MIN(date_added) AS dateAdded FROM navidrome_songs
        WHERE account_id = :accountId AND navidrome_id IN (:navidromeIds) GROUP BY navidrome_id
    """)
    suspend fun getCachedDatesAdded(accountId: String, navidromeIds: List<String>): List<NavidromeSongDateAdded>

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

    @Query("SELECT * FROM navidrome_playlists WHERE account_id = :accountId")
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

    /** The server ids of every cached song of [accountId], in the library or in a playlist. */
    @Query("SELECT DISTINCT navidrome_id FROM navidrome_songs WHERE account_id = :accountId")
    suspend fun getCachedSongIds(accountId: String): List<String>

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
