package com.pixel.player.desktop.player

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.engine.EngineEvent
import com.pixel.player.desktop.engine.EngineSource
import com.pixel.player.desktop.engine.EqualizerSettings
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class PlayerImplTest {
    @TempDir
    lateinit var folder: Path

    private val players = mutableListOf<PlayerImpl>()

    @AfterEach
    fun close() = players.forEach(PlayerImpl::close)

    private fun track(id: Long, gain: Float? = null) = fakeTrack(id, gain)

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
    fun `the place in a song stays while its drive is away`() {
        val first = FakeEngine()
        player(first).run {
            play(tracks(1, 2))
            first.position = 777
            close()
        }
        player(FakeEngine().apply { broken = setOf("/1.flac") }).run {
            assertThat(positionMs()).isEqualTo(777)
            close()
        }
        val engine = FakeEngine()
        val player = player(engine)
        player.togglePlay()
        assertThat(engine.startMs).isEqualTo(777)

        // The same for one that was paused when it went away.
        engine.position = 900
        player.togglePlay()
        engine.position = 0
        engine.post(EngineEvent.Failed(engine.current!!.token, "gone"))
        assertThat(player.positionMs()).isEqualTo(900)
    }

    @Test
    fun `songs land in the queue at once and where they were dropped`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 3), startIndex = 1)
        val seen = mutableListOf<List<Long>>()
        runBlocking {
            val watching = launch(Dispatchers.Unconfined) { player.state.collect { seen += player.ids } }
            player.insertIntoQueue(tracks(7, 8, 9), at = 1)
            watching.cancel()
        }
        assertThat(seen.distinct()).containsExactly(listOf(1L, 2L, 3L), listOf(1L, 7L, 8L, 9L, 2L, 3L)).inOrder()
        assertThat(player.currentId).isEqualTo(2)
        assertThat(engine.following!!.id).isEqualTo(3)
        player.insertIntoQueue(tracks(5), at = 5)
        assertThat(engine.following!!.id).isEqualTo(5)
        player.insertIntoQueue(tracks(6), at = 99)
        assertThat(player.ids).containsExactly(1L, 7L, 8L, 9L, 2L, 5L, 3L, 6L).inOrder()
        assertThat(player.currentId).isEqualTo(2)
    }

    /** A file that is as slow as the test wants: it blocks who opens it until somebody opens the other end. */
    private fun slowFile(name: String) = folder.resolve(name).also {
        it.deleteIfExists()
        check(ProcessBuilder("/usr/bin/mkfifo", it.toString()).start().waitFor() == 0)
    }

    /** Windows has no named pipes among its files. */
    @DisabledOnOs(OS.WINDOWS)
    @Test
    fun `closing waits for what is still being written`() {
        val player = player(FakeEngine())
        player.play(tracks(1, 2))
        player.openSession("server")
        val slow = slowFile("queue-paused.json.part")
        player.play(tracks(7, 8))
        val closing = thread { player.close() }
        closing.join(1_500)
        assertThat(closing.isAlive).isTrue()
        slow.readText()
        closing.join()
        assertThat(folder.resolve("queue.json").readText()).contains("/7.flac")
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `closing before the last queue is back keeps its place`() {
        val first = FakeEngine()
        player(first).run {
            play(tracks(1, 2), startIndex = 1)
            first.position = 777
            close()
        }
        val saved = folder.resolve("queue.json").readText()
        val slow = slowFile("queue.json")
        val player = PlayerImpl(FakeEngine(), folder).also { players += it }
        val closing = thread { player.close() }
        closing.join(300)
        slow.writeText(saved)
        closing.join()
        slow.deleteExisting()
        slow.writeText(saved)

        val again = player(FakeEngine())
        assertThat(again.currentId).isEqualTo(2)
        assertThat(again.positionMs()).isEqualTo(777)
    }

    /** What [PlayerImpl.openSession] does runs behind the calls. */
    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "It never happened" }
            Thread.sleep(2)
        }
    }

    @Test
    fun `every source has its own paused queue, and switching never starts or stops music`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play(tracks(1, 2, 3), startIndex = 1, source = "Mac")
        player.openSession("server")
        player.openSession("")
        player.openSession("server")
        player.togglePlay()
        engine.settle()
        assertThat(player.ids).containsExactly(1L, 2L, 3L).inOrder()

        // The music of the Mac goes on until the server plays something.
        player.togglePlay()
        engine.position = 500
        player.play(tracks(7, 8), source = "Server")
        player.togglePlay()
        player.openSession("")
        waitFor { player.ids.size == 3 }
        assertThat(player.currentId).isEqualTo(2)
        assertThat(player.state.value.isPlaying).isFalse()
        assertThat(engine.isPaused).isTrue()
        assertThat(engine.startMs).isEqualTo(500)

        player.openSession("other")
        waitFor { player.ids.isEmpty() }
        assertThat(engine.current).isNull()
        player.close()

        val again = player(FakeEngine())
        assertThat(again.ids).isEmpty()
        again.openSession("server")
        waitFor { again.ids == listOf(7L, 8L) }
        again.forgetSession("server")
        waitFor { again.ids.isEmpty() }
        again.openSession("server")
        again.openSession("")
        waitFor { again.ids.size == 3 }
        assertThat(again.state.value.source).isEqualTo("Mac")
    }

    @Test
    fun `every source keeps its own shuffled order`() {
        val engine = FakeEngine()
        val player = player(engine)
        player.play((1L..9L).map { track(it) }, shuffle = true)
        val shuffled = player.ids
        assertThat(shuffled).isNotEqualTo(shuffled.sorted())

        // The music of the Mac still plays when the server takes over.
        player.openSession("server")
        player.play(tracks(11, 12), shuffle = false)
        assertThat(player.ids).containsExactly(11L, 12L).inOrder()
        player.togglePlay()
        player.openSession("")
        waitFor { player.ids.size == 9 }
        assertThat(player.ids).isEqualTo(shuffled)
        assertThat(player.state.value.shuffle).isTrue()

        player.openSession("server")
        waitFor { player.ids.size == 2 }
        assertThat(player.state.value.shuffle).isFalse()
        player.openSession("")
        waitFor { player.ids.size == 9 }
        player.setShuffle(false)
        assertThat(player.ids).isEqualTo((1L..9L).toList())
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
