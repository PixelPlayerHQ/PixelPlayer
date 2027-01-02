package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.engine.ProbeResult
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir

class LibraryImplTest {
    @TempDir
    lateinit var temp: Path

    private fun open() = LibraryImpl(temp.resolve("data"), FakeProbe(), SystemFolderWatcher, settleTime = 50.milliseconds)

    private suspend fun LibraryImpl.await(condition: (LibraryState) -> Boolean) =
        withTimeout(20.seconds) { state.first { it.isReady && it.scan == null && condition(it) } }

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
            assertThat(state.folders).containsExactly(music.toRealPath().toString())
            assertThat(state.favorites).containsExactly(library.tracks().first { it.title == "A" }.id)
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
