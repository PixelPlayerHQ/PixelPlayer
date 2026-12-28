package com.pixel.player.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName

/**
 * A liked song. One with a [customPosition] stays in the table with [isFavorite] false when it is
 * unliked, so that it is back in its place if it is liked again.
 *
 * @property customPosition the place in the user's own order of the Liked list, counted from 1.
 *   Songs liked since that order was set have 0 and come before the others, last liked first.
 */
@Entity(
    tableName = "favorites",
    indices = [
        Index(value = ["isFavorite", "timestamp", "songId"], unique = false),
        Index(
            value = ["isFavorite", "customPosition", "timestamp", "songId"],
            orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.DESC]
        ),
        Index(value = ["isFavorite", "songId"], unique = false)
    ]
)
data class FavoritesEntity(
    @PrimaryKey
    @SerializedName(value = "songId", alternate = ["song_id"])
    val songId: Long,
    @SerializedName(value = "isFavorite", alternate = ["is_favorite"])
    val isFavorite: Boolean = true,
    @SerializedName(value = "timestamp", alternate = ["addedAt", "added_at"])
    val timestamp: Long = System.currentTimeMillis(),
    @SerializedName("customPosition")
    val customPosition: Int = 0
)

/**
 * The row of a song that [moved], the rows of other ids, now belong to, next to its [own] one. A
 * like and a place are taken separately, from [own] first: an unliked row can still hold a place.
 */
internal fun mergeFavorites(own: FavoritesEntity?, moved: List<FavoritesEntity>): FavoritesEntity {
    val rows = listOfNotNull(own) + moved.sortedByDescending { it.isFavorite }
    val like = rows.firstOrNull { it.isFavorite } ?: rows.first()
    return like.copy(customPosition = rows.firstOrNull { it.customPosition > 0 }?.customPosition ?: 0)
}
