package com.lostf1sh.pixelplayeross.data.navidrome.sync

/**
 * Sync progress for the dashboard and the sync notification.
 *
 * @property fraction 0..1
 * @property catalogPass Whether a catalog pass is running, which can take minutes on large or slow
 *   servers, so the worker moves to the foreground.
 */
data class NavidromeSyncProgress(
    val fraction: Float,
    val message: String,
    val catalogPass: Boolean = false
)
