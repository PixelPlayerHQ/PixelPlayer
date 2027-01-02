package com.pixel.player.desktop.preview

import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.engine.OutputDevice
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.player.PlayerSettings
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.player.QueueItem
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.player.SleepTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A queue without sound. The position stands still unless a test moves it. */
class SamplePlayer(tracks: List<Track>, var position: Long) : Player {
    private var nextKey = 0L
    private fun items(tracks: List<Track>) = tracks.map { QueueItem(nextKey++, it) }

    override val state = MutableStateFlow(
        PlayerState(
            queue = items(tracks),
            index = if (tracks.isEmpty()) -1 else 0,
            isPlaying = tracks.isNotEmpty(),
            source = "Songs",
            devices = listOf(OutputDevice("speakers", "MacBook speakers", isDefault = true)),
        ),
    )
    override val settings = MutableStateFlow(
        PlayerSettings(
            volume = 0.68f,
            equalizer = EqualizerSettings(isEnabled = true, preampDb = -4f, bandsDb = listOf(4f, 3f, 1f, -1f, -2f, 0f, 2f, 3f, 4f, 4f)),
        ),
    )

    override fun positionMs() = position
    override val jumps = MutableStateFlow(0)

    override fun play(tracks: List<Track>, startIndex: Int, source: String, shuffle: Boolean?) {
        position = 0
        jumps.value++
        state.update {
            it.copy(queue = items(tracks), index = startIndex, isPlaying = true, source = source, shuffle = shuffle ?: it.shuffle)
        }
    }

    override fun playQueueItem(index: Int) {
        position = 0
        jumps.value++
        state.update { it.copy(index = index, isPlaying = true) }
    }

    override fun playNext(tracks: List<Track>) = state.update {
        it.copy(queue = it.queue.take(it.index + 1) + items(tracks) + it.queue.drop(it.index + 1))
    }

    override fun addToQueue(tracks: List<Track>) = state.update { it.copy(queue = it.queue + items(tracks)) }

    override fun insertIntoQueue(tracks: List<Track>, at: Int) = state.update {
        val index = if (at <= it.index) it.index + tracks.size else it.index
        it.copy(queue = it.queue.take(at) + items(tracks) + it.queue.drop(at), index = index)
    }

    override fun removeFromQueue(indices: Set<Int>) = state.update { now ->
        now.copy(queue = now.queue.filterIndexed { index, _ -> index !in indices }, index = now.index - indices.count { it < now.index })
    }

    override fun moveInQueue(from: Int, to: Int) = state.update { now ->
        val playing = now.queue.getOrNull(now.index)
        val queue = now.queue.toMutableList().apply { add(to, removeAt(from)) }
        now.copy(queue = queue, index = queue.indexOf(playing))
    }

    override fun clearUpcoming() = state.update { it.copy(queue = it.queue.take(it.index + 1)) }
    override fun togglePlay() = state.update { it.copy(isPlaying = !it.isPlaying) }
    override fun next() = playQueueItem((state.value.index + 1).coerceAtMost(state.value.queue.lastIndex))
    override fun previous() = playQueueItem((state.value.index - 1).coerceAtLeast(0))
    override fun seekTo(positionMs: Long) {
        position = positionMs
        jumps.value++
    }
    override fun setShuffle(enabled: Boolean) = state.update { it.copy(shuffle = enabled) }
    override fun cycleRepeat() = state.update { it.copy(repeat = RepeatMode.entries[(it.repeat.ordinal + 1) % RepeatMode.entries.size]) }
    override fun setVolume(volume: Float) = settings.update { it.copy(volume = volume) }
    override fun setCrossfade(ms: Int) = settings.update { it.copy(crossfadeMs = ms) }
    override fun setReplayGain(mode: ReplayGainMode) = settings.update { it.copy(replayGain = mode) }
    override fun setEqualizer(settings: EqualizerSettings) = this.settings.update { it.copy(equalizer = settings) }
    override fun selectOutput(deviceId: String?) = state.update { it.copy(selectedDeviceId = deviceId) }
    override fun setSleepTimer(timer: SleepTimer?) = state.update { it.copy(sleepTimer = timer) }
}
