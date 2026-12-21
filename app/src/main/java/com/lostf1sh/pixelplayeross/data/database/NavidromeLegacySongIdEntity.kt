package com.lostf1sh.pixelplayeross.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * The unified id a song of the account migrated from the single-server version already had.
 *
 * Likes, lyrics, playlists, play history and downloads point at those ids, so that account keeps
 * them; songs it gains later get derived 64-bit ids
 * ([com.lostf1sh.pixelplayeross.data.navidrome.NavidromeUnifiedIds]). Filled once by the v7 -> v8
 * migration and removed with the account.
 */
@Entity(
    tableName = "navidrome_legacy_song_ids",
    primaryKeys = ["account_id", "navidrome_id"]
)
data class NavidromeLegacySongIdEntity(
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "navidrome_id") val navidromeId: String,
    @ColumnInfo(name = "unified_id") val unifiedId: Long
)
