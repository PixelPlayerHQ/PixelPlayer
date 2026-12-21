package com.lostf1sh.pixelplayeross.data.abloop

/**
 * A-B repeat points for one song. [startMs] alone marks A; with [endMs] the loop is on.
 * Seek bars draw these as markers; they belong to [mediaId] only.
 */
data class AbLoopMarkers(
    val mediaId: String,
    val startMs: Long,
    val endMs: Long? = null,
) {
    val isLooping: Boolean get() = endMs != null
}

/** What the looper should do at [AbLoop.decide] time. */
sealed interface AbLoopAction {
    /** Not looping, or playback is past B because the user sought there. */
    data object Idle : AbLoopAction

    /** B was reached: jump back to A. */
    data class SeekTo(val positionMs: Long) : AbLoopAction

    /** Check again after this much wall-clock time. */
    data class CheckAfter(val delayMs: Long) : AbLoopAction
}

/** Pure A-B loop rules; the controller owns the player and the clock. */
object AbLoop {
    /** Shortest loop; anything tighter is almost certainly a mis-tap. */
    const val MIN_LOOP_MS = 500L

    /** B is kept this far from the end so the song cannot finish before the loop fires. */
    const val END_GUARD_MS = 250L

    /** Firing this early still counts as having reached B (handler and position jitter). */
    const val EARLY_FIRE_TOLERANCE_MS = 20L

    private const val MIN_CHECK_DELAY_MS = 10L

    fun markA(current: AbLoopMarkers?, mediaId: String, positionMs: Long): AbLoopMarkers {
        val start = positionMs.coerceAtLeast(0L)
        val end = current?.takeIf { it.mediaId == mediaId }?.endMs
        // Keeping B only makes sense while it still lies after the new A.
        return AbLoopMarkers(mediaId, start, end?.takeIf { it - start >= MIN_LOOP_MS })
    }

    /**
     * Sets B, or returns null when it cannot be: no A on this song yet, or B too close to A.
     * [durationMs] <= 0 means unknown.
     */
    fun markB(current: AbLoopMarkers?, mediaId: String, positionMs: Long, durationMs: Long): AbLoopMarkers? {
        val start = current?.takeIf { it.mediaId == mediaId }?.startMs ?: return null
        val end = if (durationMs > 0L) positionMs.coerceAtMost(durationMs - END_GUARD_MS) else positionMs
        if (end - start < MIN_LOOP_MS) return null
        return AbLoopMarkers(mediaId, start, end)
    }

    /** One gesture for the seek bar: A, then B, then off. */
    fun cycle(current: AbLoopMarkers?, mediaId: String, positionMs: Long, durationMs: Long): AbLoopMarkers? {
        val forSong = current?.takeIf { it.mediaId == mediaId }
        return when {
            forSong == null -> markA(null, mediaId, positionMs)
            forSong.endMs == null -> markB(forSong, mediaId, positionMs, durationMs)
                ?: markA(null, mediaId, positionMs)
            else -> null
        }
    }

    /**
     * Next step for a playing loop. [passedB] is true after the user sought beyond B; the loop
     * then lets the song continue instead of yanking playback back.
     */
    fun decide(markers: AbLoopMarkers?, positionMs: Long, speed: Float, passedB: Boolean): AbLoopAction {
        val end = markers?.endMs ?: return AbLoopAction.Idle
        if (passedB) return AbLoopAction.Idle
        val remaining = end - positionMs
        if (remaining <= EARLY_FIRE_TOLERANCE_MS) return AbLoopAction.SeekTo(markers.startMs)
        val rate = if (speed > 0f) speed else 1f
        return AbLoopAction.CheckAfter((remaining / rate).toLong().coerceAtLeast(MIN_CHECK_DELAY_MS))
    }
}
