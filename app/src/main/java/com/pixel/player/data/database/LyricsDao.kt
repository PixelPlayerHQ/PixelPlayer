package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface LyricsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lyrics: LyricsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(lyrics: List<LyricsEntity>)

    @Query("SELECT * FROM lyrics WHERE songId = :songId")
    suspend fun getLyrics(songId: Long): LyricsEntity?

    @Query("DELETE FROM lyrics WHERE songId = :songId")
    suspend fun deleteLyrics(songId: Long)

    @Query("DELETE FROM lyrics")
    suspend fun deleteAll()

    /** Up to [limit] rows by song id, from after [songId]: all lyrics at once can fill the memory. */
    @Query("SELECT * FROM lyrics WHERE songId > :songId ORDER BY songId LIMIT :limit")
    suspend fun getPageAfter(songId: Long, limit: Int): List<LyricsEntity>

    @Query("SELECT songId FROM lyrics")
    suspend fun getAllSongIds(): List<Long>

    @Query("SELECT songId FROM lyrics WHERE songId IN (:songIds) AND content != ''")
    suspend fun getSongIdsWithLyrics(songIds: List<Long>): List<Long>

    @Transaction
    }
}
