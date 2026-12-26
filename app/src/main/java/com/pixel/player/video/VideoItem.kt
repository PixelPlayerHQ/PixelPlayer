package com.pixel.player.video

import android.net.Uri
import androidx.compose.runtime.Immutable

/** A video stored on the device. */
@Immutable
data class VideoItem(
    val id: Long,
    val uri: Uri,
    /** The file's name, as it is on the device. */
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val folderId: Long,
    val folderName: String,
    val isPortrait: Boolean,
    val addedAtMs: Long,
    /** Where playback stopped the last time, or 0. */
    val resumePositionMs: Long,
    /** When it was last opened, or 0. */
    val openedAtMs: Long,
    val isFinished: Boolean,
) {
    val isShort: Boolean get() = isShortVideo(isPortrait, durationMs)

    /** Not opened yet and added in the last week. */
    fun isNew(nowMs: Long): Boolean = openedAtMs == 0L && nowMs - addedAtMs < 7 * 24 * 60 * 60 * 1000L
}

internal const val MAX_SHORT_MS = 60_999L

internal fun isShortVideo(isPortrait: Boolean, durationMs: Long): Boolean =
    isPortrait && durationMs in 1..MAX_SHORT_MS

/** "4:05", or "1:02:09" from one hour on. */
internal fun formatVideoDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60 % 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/** Orders names as people do: "Episode 2" before "Episode 10". */
internal object NaturalOrder : Comparator<String> {
    private val parts = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val left = parts.findAll(a.lowercase()).map { it.value }.toList()
        val right = parts.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(left.size, right.size)) {
            val x = left[i]
            val y = right[i]
            val result = if (x[0].isDigit() && y[0].isDigit()) {
                val p = x.trimStart('0')
                val q = y.trimStart('0')
                if (p.length != q.length) p.length - q.length else p.compareTo(q)
            } else {
                x.compareTo(y)
            }
            if (result != 0) return result
        }
        return left.size - right.size
    }
}
