package com.pixel.player.desktop.player

import com.pixel.player.desktop.model.Track
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/**
 * Finds out when a song was heard: half of it, or four minutes. It counts the time that played and
 * not the position, so that a jump to the end is no play.
 *
 * It waits only while music plays. Paused, stopped or without an answer of the server there is no timer, and nothing wakes the app.
 */
internal class PlayCounter(
    private val state: StateFlow<PlayerState>,
    /** Changes whenever the position does other than by playing on. */
    private val jumps: StateFlow<Int>,
    private val positionMs: () -> Long,
    private val time: TimeSource = TimeSource.Monotonic,
    private val onPlayed: suspend (Track) -> Unit,
) {
    private data class Now(val item: QueueItem?, val isHeard: Boolean, val jump: Int)

    suspend fun run() {
        var key: Long? = null
        var heard = Duration.ZERO
        var isCounted = false
        combine(state, jumps) { state, jump -> Now(state.queue.getOrNull(state.index), state.isPlaying && !state.isLoading, jump) }
            .distinctUntilChanged()
            .collectLatest { (item, isHeard) ->
                // Back at its start, a song is heard once more: by repeat, or because somebody wants it again.
                if (item?.key != key || isCounted && positionMs() < START_MS) {
                    key = item?.key
                    heard = Duration.ZERO
                    isCounted = false
                }
                if (item == null || !isHeard || isCounted) return@collectLatest
                val start = time.markNow()
                try {
                    delay(neededFor(item.track) - heard)
                } finally {
                    heard += start.elapsedNow()
                }
                isCounted = true
                withContext(NonCancellable) { onPlayed(item.track) }
            }
    }

    private fun neededFor(track: Track): Duration =
        if (track.durationMs <= 0) LONGEST else (track.durationMs / 2).milliseconds.coerceAtMost(LONGEST)

    private companion object {
        val LONGEST = 4.minutes
        const val START_MS = 1_000L
    }
}
