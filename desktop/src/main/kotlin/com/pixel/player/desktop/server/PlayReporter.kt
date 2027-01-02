package com.pixel.player.desktop.server

import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.player.QueueItem
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Tells servers what plays, so that they can show it. While none of their songs plays, nothing wakes the app. */
internal class PlayReporter(
    private val state: StateFlow<PlayerState>,
    private val jumps: StateFlow<Int>,
    private val positionMs: () -> Long,
    /** False when the server did not hear it. */
    private val send: suspend (track: Track, state: PlaybackState, positionMs: Long) -> Boolean,
) {
    private data class Now(val item: QueueItem?, val isPlaying: Boolean, val jump: Int)

    /** The entry of the queue that its server knows of. */
    @Volatile
    private var reported: QueueItem? = null

    /** Whether the server of this song, which plays now, was told of its start. */
    fun isReported(track: Track): Boolean = reported?.track?.path == track.path

    suspend fun run(): Unit = coroutineScope {
        // A server that takes its time only hears the latest.
        val changes = Channel<Now>(Channel.CONFLATED)
        launch {
            combine(state, jumps) { state, jump -> Now(state.queue.getOrNull(state.index), state.isPlaying, jump) }
                .distinctUntilChanged().collect(changes::send)
        }
        var last = changes.receive().also { report(it) }
        while (true) {
            val isOn = last.isPlaying && last.item?.track?.isOnServer == true
            // Without a word for five minutes, Jellyfin takes the player for gone.
            last = if (isOn) withTimeoutOrNull(INTERVAL) { changes.receive() } ?: last else changes.receive()
            report(last)
        }
    }

    private suspend fun report(now: Now) {
        val before = reported
        if (before != null && before.key != now.item?.key) {
            reported = null
            send(before.track, PlaybackState.Stopped, 0)
        }
        val item = now.item ?: return
        if (!item.track.isOnServer) return
        when {
            reported != null -> send(item.track, if (now.isPlaying) PlaybackState.Playing else PlaybackState.Paused, positionMs())
            now.isPlaying && send(item.track, PlaybackState.Started, positionMs()) -> reported = item
        }
    }

    private companion object {
        val INTERVAL = 2.minutes
    }
}
