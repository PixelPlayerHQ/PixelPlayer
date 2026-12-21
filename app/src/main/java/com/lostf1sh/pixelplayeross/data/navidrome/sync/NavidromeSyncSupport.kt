package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.lostf1sh.pixelplayeross.BuildConfig
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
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
