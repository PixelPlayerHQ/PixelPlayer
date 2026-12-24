package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface SearchHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: SearchHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SearchHistoryEntity>)

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentSearches(limit: Int): List<SearchHistoryEntity>

    @Query("DELETE FROM search_history WHERE query = :query COLLATE NOCASE")
    suspend fun deleteByQuery(query: String)

    @Query("""
        DELETE FROM search_history
        WHERE id NOT IN (SELECT id FROM search_history ORDER BY timestamp DESC, id DESC LIMIT :count)
    """)
    suspend fun keepNewest(count: Int)

    /** Makes [item] the newest search, in place of an earlier one for the same text, and keeps [count] of them. */
    @Transaction
    suspend fun add(item: SearchHistoryEntity, count: Int) {
        deleteByQuery(item.query)
        insert(item)
        keepNewest(count)
    }

    @Query("DELETE FROM search_history")
    suspend fun clearAll()

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC")
    suspend fun getAll(): List<SearchHistoryEntity>

    @Transaction
    suspend fun replaceAll(items: List<SearchHistoryEntity>) {
        clearAll()
        if (items.isNotEmpty()) insertAll(items)
    }
}
