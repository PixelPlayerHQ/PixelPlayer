package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.Host
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FolderWatcherTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `hears of new music and leaves what is hidden and the library of Apple Music alone`() = runBlocking<Unit> {
        val music = temp.toRealPath().resolve("music").createDirectories()
        val library = music.resolve(if (Host.isMac) "Music Library.musiclibrary" else ".music").createDirectories()
        library.resolve("Library.musicdb").writeText("songs")
        fun openedAt() = Files.readAttributes(library, BasicFileAttributes::class.java).lastAccessTime()
        val before = openedAt()

        val changes = AtomicInteger()
        val watching = launch(Dispatchers.Default) { SystemFolderWatcher.changes(listOf(music.invariantSeparatorsPathString)).collect { changes.incrementAndGet() } }
        withTimeout(10.seconds) {
            var copies = 0
            while (changes.get() == 0) {
                music.song("${copies++}.flac", "title" to "A")
                delay(50.milliseconds)
            }
        }
        delay(300.milliseconds)
        changes.set(0)
        library.resolve("Artwork").createDirectories()
        delay(500.milliseconds)
        assertThat(changes.get()).isEqualTo(0)
        // Opening it is enough for macOS to ask the person for access.
        if (Host.isMac) assertThat(openedAt()).isEqualTo(before)
        watching.cancel()
    }
}
