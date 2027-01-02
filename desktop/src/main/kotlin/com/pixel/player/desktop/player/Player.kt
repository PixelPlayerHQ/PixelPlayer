package com.pixel.player.desktop.player

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.engine.OutputDevice
import com.pixel.player.desktop.model.Track
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** Queue and playback, on top of the engine. The interface for the UI and the system's media keys. */
interface Player {
    /** Changes on track, queue, mode and play/pause changes, never with the position. */
    val state: StateFlow<PlayerState>
    val settings: StateFlow<PlayerSettings>

    fun positionMs(): Long

    /** Changes whenever the position does other than by playing on: with a seek, and with another song. */
    val jumps: StateFlow<Int>

    /** Replaces the queue and plays [tracks] from [startIndex]. Without [shuffle] that stays as it is. */
    fun play(tracks: List<Track>, startIndex: Int = 0, source: String = "", shuffle: Boolean? = null)
    fun playQueueItem(index: Int)
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)

    /** Puts [tracks] in front of the queue entry at [at], or at the end when it is beyond the last one. */
    fun insertIntoQueue(tracks: List<Track>, at: Int)
    fun removeFromQueue(indices: Set<Int>)
    fun moveInQueue(from: Int, to: Int)
    fun clearUpcoming()

    fun togglePlay()
    fun next()
    /** Back to the start of the song, or to the previous one within the first three seconds. */
    fun previous()
    fun seekTo(positionMs: Long)
    fun setShuffle(enabled: Boolean)
    fun cycleRepeat()

    fun setVolume(volume: Float)
    fun setCrossfade(ms: Int)
    fun setReplayGain(mode: ReplayGainMode)
    fun setEqualizer(settings: EqualizerSettings)
    fun selectOutput(deviceId: String?)

    /** Stops the music by itself once. Null takes that back. */
    fun setSleepTimer(timer: SleepTimer?)
}

/** When the music stops by itself. The queue and the position stay. */
@Immutable
sealed interface SleepTimer {
    /** At [timeMs] since 1970, after a short fade. Pauses don't move it. */
    data class At(val timeMs: Long) : SleepTimer

    /** When the song that plays then ends by itself, before any other one begins. */
    data object EndOfSong : SleepTimer
}

@Immutable
data class PlayerState(
    val queue: List<QueueItem> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    /** It should play, but waits for a server. */
    val isLoading: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    /** Where the queue came from, e.g. an album title. */
    val source: String = "",
    val devices: List<OutputDevice> = emptyList(),
    /** Null: follows the system. */
    val selectedDeviceId: String? = null,
    /** The title of a song that could not be played, shown once. */
    val error: String? = null,
    val sleepTimer: SleepTimer? = null,
) {
    val current: Track? get() = queue.getOrNull(index)?.track

    /** The [QueueItem.key] of [current]. */
    val currentKey: Long? get() = queue.getOrNull(index)?.key
}

/** [key] is unique in the queue, also when a song is in it twice. */
@Immutable
data class QueueItem(val key: Long, val track: Track)

enum class RepeatMode { Off, All, One }
enum class ReplayGainMode { Off, Track, Album }

@Immutable
@Serializable
data class PlayerSettings(
    val volume: Float = 1f,
    val crossfadeMs: Int = 0,
    val replayGain: ReplayGainMode = ReplayGainMode.Track,
    val equalizer: EqualizerSettings = EqualizerSettings(),
)
