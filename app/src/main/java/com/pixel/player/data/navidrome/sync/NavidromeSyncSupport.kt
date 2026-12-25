package com.pixel.player.data.navidrome.sync

import com.pixel.player.BuildConfig
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromeSongEntity
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.network.navidrome.HttpStatusException
import java.io.IOException

/** Some playlists couldn't be fetched; [cause] is the first failure. */
internal class NavidromePlaylistSyncException(
    val failedCount: Int,
    override val cause: Throwable
) : Exception("$failedCount playlists couldn't be synced", cause)

/** Whether a failed sync is worth retrying later: network trouble, rate limiting or a server error. */
internal fun isTransientNavidromeSyncError(error: Throwable): Boolean = when (error) {
    is NavidromePlaylistSyncException -> isTransientNavidromeSyncError(error.cause)
    is HttpStatusException -> error.status == 429 || error.status >= 500
    is IOException -> true
    else -> false
}

/**
 * [songs] as cache rows of [playlistId]. A song whose added time the server doesn't report keeps
 * the time it was first cached, instead of becoming the newest one again on every sync.
 */
internal suspend fun NavidromeDao.cacheRows(
    accountId: String,
    playlistId: String,
    songs: List<NavidromeSong>,
    nowMs: Long = System.currentTimeMillis()
): List<NavidromeSongEntity> {
    val cachedDates = songs.filter { it.created <= 0L }.map { it.id }.distinct().chunked(ID_BATCH_SIZE)
        .flatMap { getCachedDatesAdded(accountId, it) }
        .associate { it.navidromeId to it.dateAdded }
    return songs.map { it.toEntity(accountId, playlistId, cachedDates[it.id] ?: nowMs) }
}

/** Ids per `IN (…)`, below SQLite's limit of 999 bound values. */
internal const val ID_BATCH_SIZE = 900

/** A new build may map cached songs into the unified library differently, so it rebuilds once. */
private val APP_BUILD = "${BuildConfig.VERSION_CODE}-${BuildConfig.VERSION_NAME}"

/**
 * What a unified-library rebuild depends on: the cached songs (through their write count), the
 * album-artist grouping, the artist parsing settings, the app build, and how many Navidrome songs
 * the unified library holds, since other code can remove them. Equal states mean a rebuild would
 * change nothing.
 */
internal fun unifiedNavidromeLibraryState(
    songCacheRevision: Long,
    groupByAlbumArtist: Boolean,
    artistSettings: String,
    unifiedSongCount: Int,
    appBuild: String = APP_BUILD
): String = "$songCacheRevision|$groupByAlbumArtist|$artistSettings|$appBuild|$unifiedSongCount"
