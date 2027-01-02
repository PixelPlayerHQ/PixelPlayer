package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.engine.ProbeResult
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir

class LibraryImplTest {
    @TempDir
    lateinit var temp: Path

    private fun open() = LibraryImpl(temp.resolve("data"), FakeProbe(), SystemFolderWatcher, settleTime = 50.milliseconds)

    private suspend fun LibraryImpl.await(condition: (LibraryState) -> Boolean) =
        checkNotNull(withTimeoutOrNull(20.seconds) { state.first { it.isReady && it.scan == null && condition(it) } }) { "Stays at ${state.value}" }

    @Test
    fun `follows its folders while open and remembers them`() = runBlocking<Unit> {
        val music = temp.resolve("music").createDirectories()
        music.song("a.flac", "title" to "A")
        open().use { library ->
            library.addFolder(music.toString())
            library.await { it.trackCount == 1 }
            library.setFavorite(library.tracks().single().id, true)

            music.song("new/b.flac", "title" to "B")
            library.await { it.trackCount == 2 }
        }
        music.song("c.flac", "title" to "C")
        open().use { library ->
            val state = library.await { it.trackCount == 3 }
            assertThat(state.folders).containsExactly(music.toRealPath().invariantSeparatorsPathString)
            assertThat(state.favorites).containsExactly(library.tracks().first { it.title == "A" }.id)
        }
    }

    @Test
    fun `a folder that is added while the library still opens stays`() = runBlocking<Unit> {
        val music = temp.toRealPath().resolve("music").createDirectories()
        music.song("a.flac", "title" to "A")
        repeat(80) { round ->
            val watched = CopyOnWriteArrayList<List<String>>()
            val watcher = FolderWatcher { folders -> emptyFlow<Unit>().also { watched += folders } }
            LibraryImpl(temp.resolve("data$round"), FakeProbe(), watcher, settleTime = 50.milliseconds).use { library ->
                // At another moment of the start each time.
                LockSupport.parkNanos(round * 25_000L)
                library.addFolder(music.toString())
                assertThat(library.await { it.trackCount == 1 }.folders).containsExactly(music.invariantSeparatorsPathString)
                assertThat(watched.last()).containsExactly(music.invariantSeparatorsPathString)
            }
        }
    }

    @Test
    fun `closes the index while a drive does not answer`() {
        val music = temp.resolve("music").createDirectories()
        music.song("a.flac", "title" to "A")
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val probe = object : MediaProbe by FakeProbe() {
            override fun probe(path: String): ProbeResult? {
                asked.countDown()
                answer.await()
                return null
            }
        }
        val library = LibraryImpl(temp.resolve("data"), probe, SystemFolderWatcher, settleTime = 50.milliseconds, closePatience = 100.milliseconds)
        library.addFolder(music.toString())
        assertThat(asked.await(20, TimeUnit.SECONDS)).isTrue()
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5)) { library.close() }
            // SQLite moves its log into the file when the last connection is closed.
            assertThat(temp.resolve("data/library.db-wal").exists()).isFalse()
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun `takes lyrics from a file before the tags`() = runBlocking<Unit> {
        val music = temp.resolve("music").createDirectories()
        music.song("a.flac", "title" to "A", "lyrics-eng" to "From the tags")
        open().use { library ->
            library.addFolder(music.toString())
            library.await { it.trackCount == 1 }
            val track = library.tracks().single()
            assertThat(library.lyrics(track)!!.plain).containsExactly("From the tags")

            music.resolve("a.lrc").writeText("[00:01.00]First\n[00:02.00]Second")
            assertThat(library.lyrics(track)!!.synced!!.map { it.line }).containsExactly("First", "Second").inOrder()
        }
    }
}
