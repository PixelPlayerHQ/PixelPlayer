package com.lostf1sh.pixelplayeross.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName
import com.lostf1sh.pixelplayeross.data.model.SearchHistoryItem

@Entity(
    tableName = "search_history",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["query"])
    ]
)
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    @SerializedName("id")
    val id: Long = 0,
    @ColumnInfo(name = "query")
    @SerializedName("query")
    val query: String,
    @ColumnInfo(name = "timestamp")
    @SerializedName("timestamp")
    val timestamp: Long
)

fun SearchHistoryEntity.toSearchHistoryItem(): SearchHistoryItem {
    return SearchHistoryItem(
        id = this.id,
        query = this.query,
        timestamp = this.timestamp
    )
}

fun SearchHistoryItem.toEntity(): SearchHistoryEntity {
    return SearchHistoryEntity(
        id = this.id ?: 0,
        query = this.query,
        timestamp = this.timestamp
    )
}
