package com.pixel.player.video

import android.net.Uri
import androidx.compose.runtime.Immutable

/** A video stored on the device. */
@Immutable
data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val folderId: Long,
    val folderName: String,
    /** Where playback stopped the last time, or 0. */
    val resumePositionMs: Long,
)

/** "4:05", or "1:02:09" from one hour on. */
internal fun formatVideoDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60 % 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}
