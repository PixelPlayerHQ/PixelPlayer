package com.pixel.player.desktop.player

import com.pixel.player.desktop.engine.*
import com.pixel.player.desktop.model.Track
import kotlinx.coroutines.flow.*
import java.nio.file.Path

class PlayerImpl(engine: Any, folder: Path) : Player, AutoCloseable {
    private var nextKey = 0L
    private var base = 0L; private var since = System.nanoTime()
    private fun items(t: List<Track>) = t.map { QueueItem(nextKey++, it) }
    override val state = MutableStateFlow(PlayerState())
    override val settings = MutableStateFlow(PlayerSettings(volume = .6f))
    override fun positionMs() = if (state.value.isPlaying) base + (System.nanoTime() - since) / 1_000_000 else base
    private fun at(ms: Long) { base = ms; since = System.nanoTime() }
    override fun play(tracks: List<Track>, startIndex: Int, source: String) { at(0); state.value = PlayerState(items(tracks), startIndex, true) }
    override fun playQueueItem(index: Int) { at(0); state.update { it.copy(index = index, isPlaying = true) } }
    override fun playNext(tracks: List<Track>) = state.update { it.copy(queue = it.queue.take(it.index + 1) + items(tracks) + it.queue.drop(it.index + 1)) }
    override fun addToQueue(tracks: List<Track>) = state.update { it.copy(queue = it.queue + items(tracks)) }
    override fun removeFromQueue(indices: Set<Int>) {}
    override fun moveInQueue(from: Int, to: Int) {}
    override fun clearUpcoming() {}
    override fun togglePlay() { at(positionMs()); state.update { it.copy(isPlaying = !it.isPlaying) } }
    override fun next() = playQueueItem(state.value.index + 1)
    override fun previous() = playQueueItem(0)
    override fun seekTo(positionMs: Long) = at(positionMs)
    override fun setShuffle(enabled: Boolean) = state.update { it.copy(shuffle = enabled) }
    override fun cycleRepeat() {}
    override fun setVolume(volume: Float) = settings.update { it.copy(volume = volume) }
    override fun setCrossfade(ms: Int) {}
    override fun setReplayGain(mode: ReplayGainMode) {}
    override fun setEqualizer(settings: EqualizerSettings) {}
    override fun selectOutput(deviceId: String?) {}
    override fun close() {}
}
class SystemMedia(player: Player, cover: suspend (Track) -> String?) : AutoCloseable { override fun close() {} }
