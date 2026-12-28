package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.pixel.player.data.playlist.mergeVisiblePlaylistOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

@Dao
interface FavoritesDao {
    suspend fun setFavorite(favorite: FavoritesEntity) = applyFavoriteChanges(listOf(favorite), emptyList())

    suspend fun removeFavorite(songId: Long) = applyFavoriteChanges(emptyList(), listOf(songId))

    /** Stores [favorites] as they are. Songs the user or a server likes go through [applyFavoriteChanges]. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(favorites: List<FavoritesEntity>)

    @Query("DELETE FROM favorites WHERE songId IN (:songIds) AND customPosition = 0")
    suspend fun deleteUnplaced(songIds: List<Long>)

    @Query("UPDATE favorites SET isFavorite = 0 WHERE songId IN (:songIds)")
    suspend fun unlikeKeepingPlace(songIds: List<Long>)

    @Query("SELECT * FROM favorites WHERE songId IN (:songIds) AND customPosition > 0")
    suspend fun getPlaced(songIds: List<Long>): List<FavoritesEntity>

    /**
     * Likes [adds] and unlikes [removes] in one transaction, so the Liked list updates once. A song
     * that had a place in the user's own order gets it back when it is liked again.
     */
    @Transaction
    suspend fun applyFavoriteChanges(adds: List<FavoritesEntity>, removes: List<Long>) {
        // Chunked under SQLite's 999 bound-variable limit.
        adds.chunked(900).forEach { chunk ->
            val places = getPlaced(chunk.map { it.songId }).associate { it.songId to it.customPosition }
            insertAll(if (places.isEmpty()) chunk else chunk.map { it.copy(customPosition = places[it.songId] ?: 0) })
        }
        removes.chunked(900).forEach { chunk ->
            deleteUnplaced(chunk)
            unlikeKeepingPlace(chunk)
        }
    }

    @Query("SELECT isFavorite FROM favorites WHERE songId = :songId")
    suspend fun isFavorite(songId: Long): Boolean?

    @Query("SELECT songId FROM favorites WHERE isFavorite = 1 ORDER BY songId")
    fun getFavoriteSongIdsRaw(): Flow<List<Long>>

    fun getFavoriteSongIds(): Flow<List<Long>> = getFavoriteSongIdsRaw().distinctUntilChanged()

    @Query("SELECT songId FROM favorites WHERE isFavorite = 1 ORDER BY songId")
    suspend fun getFavoriteSongIdsOnce(): List<Long>

    /** The liked songs in the user's own order, again whenever it or the songs change. */
    @Query(
        "SELECT songId FROM favorites WHERE isFavorite = 1 " +
            "ORDER BY customPosition ASC, timestamp DESC, songId DESC"
    )
    fun observeCustomOrder(): Flow<List<Long>>

    @Query("SELECT * FROM favorites ORDER BY customPosition ASC, timestamp DESC, songId DESC")
    suspend fun getAllInCustomOrder(): List<FavoritesEntity>

    @Update
    suspend fun updateAll(favorites: List<FavoritesEntity>)

    /**
     * Puts the liked songs in the order of [shownSongIds], the ones the user sees. The others, like
     * those in excluded folders, keep their place. See [mergeVisiblePlaylistOrder].
     */
    @Transaction
    suspend fun saveCustomOrder(shownSongIds: List<Long>) {
        val stored = getAllInCustomOrder()
        val byId = stored.associateBy { it.songId }
        val order = mergeVisiblePlaylistOrder(stored.map { it.songId }, shownSongIds)
        val moved = ArrayList<FavoritesEntity>()
        order.forEachIndexed { index, songId ->
            val favorite = byId.getValue(songId)
            if (favorite.customPosition != index + 1) moved += favorite.copy(customPosition = index + 1)
        }
        if (moved.isNotEmpty()) updateAll(moved)
    }

    /** Every stored row, also of unliked songs that still have a place in the user's own order. */
    @Query("SELECT * FROM favorites")
    suspend fun getAllFavoritesOnce(): List<FavoritesEntity>

    @Query("DELETE FROM favorites")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(favorites: List<FavoritesEntity>) {
        clearAll()
        if (favorites.isNotEmpty()) insertAll(favorites)
    }
}
