package com.pixel.player.video

import android.content.Context
import androidx.core.content.edit

/** Remembers where each video was left, so it continues from there. */
internal class VideoPositions(context: Context) {
    private val preferences =
        context.applicationContext.getSharedPreferences("video_positions", Context.MODE_PRIVATE)

    fun get(uri: String): Long = preferences.getLong(uri, 0L)

    fun save(uri: String, positionMs: Long, durationMs: Long) {
        if (shouldResumeVideo(positionMs, durationMs)) {
            preferences.edit { putLong(uri, positionMs) }
        } else {
            clear(uri)
        }
    }

    fun clear(uri: String) = preferences.edit { remove(uri) }
}

/** The first seconds and the credits are not worth returning to. */
internal fun shouldResumeVideo(positionMs: Long, durationMs: Long): Boolean =
    positionMs >= 5_000L && durationMs > 0L && positionMs < durationMs * 95 / 100
