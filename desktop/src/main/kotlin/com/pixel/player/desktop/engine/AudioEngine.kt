package com.pixel.player.desktop.engine

import com.pixel.player.desktop.model.AudioFormat
import kotlinx.serialization.Serializable

/**
 * The native audio engine. It decodes, mixes, runs the equalizer and talks to the sound device on
 * its own threads, so a slow frame or a garbage collection never reaches the speakers.
 *
 * All calls return at once and may come from any thread. While paused or stopped the sound device
 * is closed or stopped and no thread of the engine wakes up.
 */
interface AudioEngine : AutoCloseable {

    /** Plays [source] now, from [startMs]. Drops whatever was queued with [setNext]. */
    fun play(source: EngineSource, startMs: Long = 0, paused: Boolean = false)

    /**
     * What follows the current source, or null. With [EngineSettings.crossfadeMs] at 0 the first
     * sample of it comes directly after the last sample of the current one. May be changed until
     * the transition starts.
     */
    fun setNext(source: EngineSource?)

    fun resume()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)

    fun update(settings: EngineSettings)

    /** Position of the audible source. Cheap and lock-free: the progress bar reads it per frame. */
    fun positionMs(): Long

    /** Blocks until something happened, or returns null once the engine is closed. */
    fun awaitEvent(): EngineEvent?

    fun outputDevices(): List<OutputDevice>

    /** Null follows the system's default device. */
    fun selectOutput(deviceId: String?)
}

/**
 * [token] comes back in the events. [gainDb] is the ReplayGain adjustment chosen for it. With a
 * [stream] the song comes from there instead of from [path], and may have to wait for its server.
 * [durationMs] is what the library knows, 0 for nothing. Some files don't tell their length, and the
 * engine doesn't read all of one to measure it.
 */
data class EngineSource(
    val token: Long,
    val path: String,
    val gainDb: Float = 0f,
    val stream: SongStream? = null,
    val durationMs: Long = 0,
)

data class EngineSettings(
    /** 0..1, applied with a curve that matches how loudness is heard. */
    val volume: Float = 1f,
    /** 0 plays gapless. */
    val crossfadeMs: Int = 0,
    val equalizer: EqualizerSettings = EqualizerSettings(),
)

@Serializable
data class EqualizerSettings(
    val isEnabled: Boolean = false,
    val preampDb: Float = 0f,
    /** Ten one-octave bands from 31 Hz to 16 kHz, as in EqualizerPreset. */
    val bandsDb: List<Float> = List(10) { 0f },
)

data class OutputDevice(val id: String, val name: String, val isDefault: Boolean)

sealed interface EngineEvent {
    /** [token] became audible: after [AudioEngine.play] or on its own at the end of the last one. */
    data class Started(val token: Long, val durationMs: Long) : EngineEvent
    data class PlayingChanged(val isPlaying: Boolean) : EngineEvent
    /** Nothing was queued after the last source. */
    data object Ended : EngineEvent
    data class Failed(val token: Long, val message: String) : EngineEvent
    /** Whether the music waits for a server. */
    data class LoadingChanged(val isLoading: Boolean) : EngineEvent
    data class DeviceChanged(val device: OutputDevice?) : EngineEvent
}

/** Reads files without playing them. Thread-safe; callers bring their own threads. */
interface MediaProbe {
    /** Null when the file holds no audio that the engine can play. */
    fun probe(path: String): ProbeResult?

    /** The encoded bytes of the front cover (JPEG, PNG, WebP), or null. */
    fun cover(path: String): ByteArray?
}

/** [tags] keys are lower case; values are as written in the file. */
class ProbeResult(val durationMs: Long, val format: AudioFormat, val hasCover: Boolean, val tags: Map<String, String>)
