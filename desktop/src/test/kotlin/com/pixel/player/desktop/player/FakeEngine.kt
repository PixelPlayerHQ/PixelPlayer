package com.pixel.player.desktop.player

import com.pixel.player.desktop.engine.AudioEngine
import com.pixel.player.desktop.engine.EngineEvent
import com.pixel.player.desktop.engine.EngineSettings
import com.pixel.player.desktop.engine.EngineSource
import com.pixel.player.desktop.engine.OutputDevice
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import java.util.concurrent.LinkedBlockingQueue

/** Plays nothing; the test says what happens. */
internal class FakeEngine : AudioEngine {
    private val events = LinkedBlockingQueue<Any>()
    @Volatile var current: EngineSource? = null
    @Volatile var following: EngineSource? = null
    @Volatile var isPaused = false
    @Volatile var startMs = 0L
    @Volatile var position = 0L
    @Volatile var settings = EngineSettings()
    @Volatile var broken: Set<String> = emptySet()
    @Volatile private var isWaiting = false

    override fun play(source: EngineSource, startMs: Long, paused: Boolean) {
        this.startMs = startMs
        position = startMs
        following = null
        isPaused = paused
        if (source.path in broken) {
            current = null
            events += EngineEvent.Failed(source.token, "broken")
        } else {
            current = source
            events += EngineEvent.Started(source.token, 1_000)
        }
    }

    override fun setNext(source: EngineSource?) {
        following = source
        if (source != null && source.path in broken) {
            following = null
            events += EngineEvent.Failed(source.token, "broken")
        }
    }

    override fun resume() { isPaused = false }
    override fun pause() { isPaused = true }
    override fun stop() { current = null; following = null }
    override fun seekTo(positionMs: Long) { position = positionMs }
    override fun update(settings: EngineSettings) { this.settings = settings }
    override fun positionMs() = position
    override fun outputDevices() = listOf(OutputDevice("a", "Speakers", true))
    override fun selectOutput(deviceId: String?) = Unit
    override fun close() { events += CLOSED }

    override fun awaitEvent(): EngineEvent? {
        synchronized(events) { isWaiting = true }
        while (true) {
            synchronized(events) {
                val event = events.poll()
                if (event != null) {
                    isWaiting = false
                    return event as? EngineEvent
                }
            }
            Thread.sleep(1)
        }
    }

    /** The current song is over: the following one begins, or nothing. Returns once the player knows. */
    fun finishSong() {
        val started = following
        current = started
        following = null
        position = 0
        events += if (started != null) EngineEvent.Started(started.token, 1_000) else EngineEvent.Ended
        settle()
    }

    fun post(event: EngineEvent) {
        events += event
        settle()
    }

    /** Until every event so far was handled, and those that followed from it. */
    fun settle() {
        while (!isIdle()) Thread.sleep(1)
    }

    private fun isIdle() = synchronized(events) { isWaiting && events.isEmpty() }

    private companion object {
        val CLOSED = Any()
    }
}

internal fun fakeTrack(id: Long, gain: Float? = null) = Track(
    id = id, path = "/$id.flac", title = "Song $id", artist = "", album = "", albumArtist = "", albumId = 0,
    trackNumber = 0, discNumber = 0, year = 0, genre = "", durationMs = 1_000,
    format = AudioFormat("FLAC", 44_100, 16, 900, 2), replayGainTrackDb = gain, replayGainAlbumDb = gain?.minus(1),
    addedAtMs = 0, hasCover = false,
)
