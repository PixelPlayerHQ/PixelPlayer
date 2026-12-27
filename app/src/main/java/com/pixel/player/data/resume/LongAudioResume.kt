package com.pixel.player.data.resume

import com.pixel.player.data.preferences.LongAudioResumeSettings
import kotlinx.serialization.Serializable
import kotlin.math.abs

/** Where a long song was left. [durationMs] is the length listed for it then. */
@Serializable
data class LongAudioPosition(
    val songId: String,
    val positionMs: Long,
    val durationMs: Long,
)

/** What to do with the stored position of a song that is at some place now. */
enum class PositionUpdate { KEEP, STORE, FORGET }

object LongAudioResume {
    /** A song left earlier than this has barely started. */
    const val MIN_POSITION_MS = 30_000L
    private const val MIN_REMAINING_MS = 30_000L

    /** Another length under the same id is another file: MediaStore gives ids away again. */
    private const val DURATION_TOLERANCE_MS = 5_000L

    fun isLong(durationMs: Long, settings: LongAudioResumeSettings): Boolean =
        durationMs >= settings.minMinutes * 60_000L

    /** A song counts as finished once less than 30 s or 2% of it is left, whichever is longer. */
    fun updateFor(positionMs: Long, durationMs: Long): PositionUpdate = when {
        durationMs - positionMs < maxOf(MIN_REMAINING_MS, durationMs / 50) -> PositionUpdate.FORGET
        positionMs < MIN_POSITION_MS -> PositionUpdate.KEEP
        else -> PositionUpdate.STORE
    }

    /** Where a song of [durationMs] goes on, or null when it starts from its beginning. */
    fun resumePositionMs(stored: LongAudioPosition?, durationMs: Long, settings: LongAudioResumeSettings): Long? {
        if (stored == null || !settings.isOn || !isLong(durationMs, settings)) return null
        if (abs(stored.durationMs - durationMs) > DURATION_TOLERANCE_MS) return null
        if (updateFor(stored.positionMs, durationMs) != PositionUpdate.STORE) return null
        return (stored.positionMs - settings.rewindSeconds * 1_000L).coerceAtLeast(0L)
    }
}
