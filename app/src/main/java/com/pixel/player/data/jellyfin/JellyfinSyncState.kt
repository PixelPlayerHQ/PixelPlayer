package com.pixel.player.data.jellyfin

import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import com.pixel.player.data.stream.BulkSyncResult
import com.pixel.player.utils.UserText
import java.io.IOException

/** How far a running full sync is; [fraction] goes from 0 to 1. */
data class JellyfinSyncProgress(val fraction: Float, val message: UserText)

/** How one full sync ended. */
class JellyfinSyncOutcome(val result: Result<BulkSyncResult>)

/**
 * The account's full sync since the app started.
 *
 * @property progress Null while none is running.
 * @property lastOutcome Null while one is running, and until the first one ends.
 */
data class JellyfinSyncState(
    val progress: JellyfinSyncProgress? = null,
    val lastOutcome: JellyfinSyncOutcome? = null
)

/** The account a sync ran for was signed out or replaced; its results must not be stored. */
internal class JellyfinSessionEndedException : Exception("The Jellyfin account was signed out")

/** Whether a failed sync is worth retrying later: network trouble, rate limiting or a server error. */
internal fun isTransientJellyfinSyncError(error: Throwable): Boolean = when (error) {
    is JellyfinHttpException -> error.statusCode == 408 || error.statusCode == 429 || error.statusCode >= 500
    is IOException -> true
    else -> false
}
