package com.pixel.player.desktop.player

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.engine.AudioEngine
import com.pixel.player.desktop.engine.EngineEvent
import com.pixel.player.desktop.engine.EngineSettings
import com.pixel.player.desktop.engine.EngineSource
import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.engine.OutputDevice
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import kotlin.io.path.writeText
import kotlin.random.Random

class PlayerImplTest {
    @TempDir
    lateinit var folder: Path

    private val players = mutableListOf<PlayerImpl>()

    @AfterEach
    fun close() = players.forEach(PlayerImpl::close)

    /** Plays nothing; the test says what happens. */
    private class FakeEngine : AudioEngine {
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

    private fun track(id: Long, gain: Float? = null) = Track(
        id = id, path = "/$id.flac", title = "Song $id", artist = "", album = "", albumArtist = "", albumId = 0,
        trackNumber = 0, discNumber = 0, year = 0, genre = "", durationMs = 1_000,
        format = AudioFormat("FLAC", 44_100, 16, 900, 2), replayGainTrackDb = gain, replayGainAlbumDb = gain?.minus(1),
        addedAtMs = 0, hasCover = false,
    )

    private fun tracks(vararg ids: Long) = ids.map { track(it) }

    private fun player(engine: FakeEngine) = PlayerImpl(engine, folder, Random(1)).also {
        players += it
        engine.settle()
    }

    private val PlayerImpl.ids get() = state.value.queue.map { it.track.id }
    private val PlayerImpl.currentId get() = state.value.current?.id
    private val EngineSource.id get() = path.removeSurrounding("/", ".flac").toLong()

    @Test
    fun `plays through the queue and stops at its end`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 2), startIndex = 1, source = "Album")
        assertThat(engine.current!!.id).isEqualTo(2)
        assertThat(engine.following!!.id).isEqualTo(2)
        assertThat(player.state.value.queue.map { it.key }.toSet()).hasSize(3)

        engine.finishSong()
        assertThat(player.state.value.index).isEqualTo(2)
        assertThat(engine.following).isNull()
        engine.finishSong()
        assertThat(player.state.value.isPlaying).isFalse()
        assertThat(player.state.value.index).isEqualTo(2)

        player.togglePlay()
        assertThat(engine.current!!.id).isEqualTo(2)
        assertThat(player.state.value.isPlaying).isTrue()
    }

    @Test
    fun `the next song follows every change of the queue`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 3))
        player.playNext(tracks(9))
        assertThat(engine.following!!.id).isEqualTo(9)
        player.removeFromQueue(setOf(1))
        assertThat(engine.following!!.id).isEqualTo(2)
        player.moveInQueue(2, 1)
        assertThat(engine.following!!.id).isEqualTo(3)
        player.moveInQueue(0, 2)
        assertThat(player.ids).containsExactly(3L, 2L, 1L).inOrder()
        assertThat(player.currentId).isEqualTo(1)
        assertThat(engine.following).isNull()
        player.addToQueue(tracks(4))
        assertThat(engine.following!!.id).isEqualTo(4)
        player.clearUpcoming()
        assertThat(engine.following).isNull()
        player.cycleRepeat()
        assertThat(engine.following!!.id).isEqualTo(3)
        player.cycleRepeat()
        assertThat(engine.following!!.id).isEqualTo(1)
        engine.finishSong()
        assertThat(player.currentId).isEqualTo(1)
        assertThat(engine.following!!.id).isEqualTo(1)
    }

    @Test
    fun `removing the current song goes on with the one behind it`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 3, 4), startIndex = 1)
        player.removeFromQueue(setOf(0, 1))
        assertThat(engine.current!!.id).isEqualTo(3)
        assertThat(player.state.value.index).isEqualTo(0)
        assertThat(engine.isPaused).isFalse()
        player.playQueueItem(1)
        player.removeFromQueue(setOf(1))
        assertThat(player.currentId).isEqualTo(3)
        assertThat(player.state.value.isPlaying).isFalse()
        player.removeFromQueue(setOf(0))
        assertThat(player.state.value.index).isEqualTo(-1)
        assertThat(engine.current).isNull()
    }

    @Test
    fun `shuffle keeps the song that plays, and off brings the order back with what was added`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play((1L..20L).map { track(it) }, startIndex = 7)
        val playing = engine.current
        player.setShuffle(true)
        assertThat(engine.current).isSameInstanceAs(playing)
        assertThat(player.currentId).isEqualTo(8)
        assertThat(player.state.value.index).isEqualTo(0)
        assertThat(player.ids).isNotEqualTo(player.ids.sorted())
        assertThat(player.ids).containsExactlyElementsIn(1L..20L)
        assertThat(engine.following!!.id).isEqualTo(player.ids[1])

        player.playNext(tracks(50))
        player.addToQueue(tracks(60))
        player.removeFromQueue(setOf(player.ids.indexOf(3L)))
        player.setShuffle(false)
        assertThat(player.ids).containsExactlyElementsIn((1L..8L) + 50L + (9L..20L) + 60L - 3L).inOrder()
        assertThat(player.currentId).isEqualTo(8)
        assertThat(engine.following!!.id).isEqualTo(50)
    }

    @Test
    fun `broken songs are passed over, each with one error, and never in a loop`() {
        val engine = FakeEngine().apply { broken = setOf("/2.flac", "/3.flac") }
        val player = player(engine)
        player.cycleRepeat()
        player.play(tracks(1, 2, 3, 4))
        engine.settle()
        assertThat(engine.following!!.id).isEqualTo(4)
        assertThat(player.state.value.error).contains("Song 3")
        repeat(4) { engine.finishSong() }
        assertThat(player.currentId).isEqualTo(1)
        assertThat(player.state.value.error).isNull()

        engine.broken = (1L..4L).map { "/$it.flac" }.toSet()
        player.playQueueItem(1)
        engine.settle()
        assertThat(player.state.value.isPlaying).isFalse()
        assertThat(engine.current).isNull()
    }

    @Test
    fun `events about a song from before the last choice change nothing`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 3))
        engine.settle()
        val old = engine.following!!
        player.playQueueItem(2)
        engine.post(EngineEvent.Started(old.token, 1_000))
        assertThat(player.currentId).isEqualTo(3)
        engine.post(EngineEvent.Failed(old.token, "late"))
        assertThat(player.state.value.error).isNull()
    }

    @Test
    fun `ReplayGain comes from the chosen tag and a change of it keeps the position`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(listOf(track(1, gain = -6f), track(2)))
        assertThat(engine.current!!.gainDb).isEqualTo(-6f)
        assertThat(engine.following!!.gainDb).isEqualTo(0f)
        engine.position = 500
        player.setReplayGain(ReplayGainMode.Album)
        assertThat(engine.current!!.gainDb).isEqualTo(-7f)
        assertThat(engine.startMs).isEqualTo(500)
        assertThat(engine.isPaused).isFalse()
    }

    @Test
    fun `previous goes back to the start, or to the song before within three seconds`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2), startIndex = 1)
        engine.position = 4_000
        player.previous()
        assertThat(player.currentId).isEqualTo(2)
        assertThat(engine.position).isEqualTo(0)
        player.previous()
        assertThat(player.currentId).isEqualTo(1)
    }

    @Test
    fun `everything comes back paused after a restart`() {
        val first = FakeEngine()
        player(first).run {
            play(tracks(1, 2, 3, 4, 5), startIndex = 2, source = "Mix")
            setShuffle(true)
            cycleRepeat()
            setVolume(0.4f)
            setCrossfade(3_000)
            setEqualizer(EqualizerSettings(isEnabled = true, preampDb = -2f, bandsDb = List(10) { it.toFloat() }))
            first.position = 777
            close()
        }
        val before = players.single().state.value

        val second = FakeEngine()
        val player = player(second)
        assertThat(player.ids).containsExactlyElementsIn(before.queue.map { it.track.id }).inOrder()
        assertThat(player.state.value.copy(queue = emptyList(), devices = emptyList()))
            .isEqualTo(before.copy(queue = emptyList(), devices = emptyList(), isPlaying = false))
        assertThat(player.settings.value).isEqualTo(players.first().settings.value)
        assertThat(second.settings.crossfadeMs).isEqualTo(3_000)
        assertThat(second.isPaused).isTrue()
        assertThat(second.startMs).isEqualTo(777)
        player.setShuffle(false)
        assertThat(player.ids).containsExactly(1L, 2L, 3L, 4L, 5L).inOrder()
    }

    @Test
    fun `a missing song in a restored queue stays quiet until it is played`() {
        player(FakeEngine()).run {
            play(tracks(1, 2))
            close()
        }
        val engine = FakeEngine().apply { broken = setOf("/1.flac") }
        val player = player(engine)
        assertThat(player.currentId).isEqualTo(1)
        assertThat(player.state.value.error).isNull()
        player.togglePlay()
        engine.settle()
        assertThat(player.state.value.error).contains("Song 1")
        assertThat(engine.current!!.id).isEqualTo(2)
    }

    @Test
    fun `damaged files do not keep the player from starting`() {
        folder.resolve("player.json").writeText("{\"settings\":")
        folder.resolve("queue.json").writeText("[]")
        val player = player(FakeEngine())
        assertThat(player.state.value.queue).isEmpty()
        assertThat(player.settings.value).isEqualTo(PlayerSettings())
    }
}
