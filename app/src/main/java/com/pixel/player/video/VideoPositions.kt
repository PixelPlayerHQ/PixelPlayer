package com.pixel.player.video

import android.content.Context
import androidx.core.content.edit

/** Remembers where each video was left, when it was opened and whether it was watched to the end. */
internal class VideoPositions(context: Context) {
    private val positions =
        context.applicationContext.getSharedPreferences("video_positions", Context.MODE_PRIVATE)
    private val opened =
        context.applicationContext.getSharedPreferences("video_opened", Context.MODE_PRIVATE)
    private val finished =
        context.applicationContext.getSharedPreferences("video_finished", Context.MODE_PRIVATE)

    fun get(uri: String): Long = positions.getLong(uri, 0L)

    fun openedAt(uri: String): Long = opened.getLong(uri, 0L)

    fun isFinished(uri: String): Boolean = finished.getBoolean(uri, false)

    fun markOpened(uri: String) {
        opened.edit { putLong(uri, System.currentTimeMillis()) }
        if (isFinished(uri)) finished.edit { remove(uri) }
    }

    fun save(uri: String, positionMs: Long, durationMs: Long) {
        if (shouldResumeVideo(positionMs, durationMs)) {
            positions.edit { putLong(uri, positionMs) }
        } else {
            positions.edit { remove(uri) }
            if (durationMs > 0L && positionMs >= durationMs * 95 / 100) finish(uri)
        }
    }

    fun finish(uri: String) {
        positions.edit { remove(uri) }
        finished.edit { putBoolean(uri, true) }
    }

    fun clearHistory() {
        opened.edit { clear() }
        positions.edit { clear() }
    }

    fun forget(uri: String) {
        positions.edit { remove(uri) }
        opened.edit { remove(uri) }
        finished.edit { remove(uri) }
    }
}

/** The first seconds and the credits are not worth returning to. */
internal fun shouldResumeVideo(positionMs: Long, durationMs: Long): Boolean =
    positionMs >= 5_000L && durationMs > 0L && positionMs < durationMs * 95 / 100
