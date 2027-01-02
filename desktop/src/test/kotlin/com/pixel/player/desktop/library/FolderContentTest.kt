package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.invariantSeparatorsPathString
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FolderContentTest {

    @Test
    fun `counts everything below a folder and orders names like the Finder`(@TempDir temp: Path) = runBlocking<Unit> {
        val music = temp.toRealPath().resolve("music").createDirectories()
        val names = listOf("10.flac", "2.flac", "b/2/x.flac", "B side/y.flac", "b/10/z.flac", "b/a.flac", "Ä.flac")
        names.forEach { music.song(it, "title" to it) }
        // Shares the beginning of its name, but is another folder.
        temp.toRealPath().song("music 2/other.flac", "title" to "other")
        LibraryIndex(temp.resolve("data/library.db")).use { index ->
            listOf(music, music.resolve("b"), music.resolveSibling("music 2")).forEach { index.addFolder(it.invariantSeparatorsPathString) }
            LibraryScanner(index, FakeProbe(), onProgress = {}, onChange = {}).scan()
            suspend fun below(path: Path) = path.invariantSeparatorsPathString.let { it to index.tracks("", TrackSort(), TrackFilter.InFolder(it)) }

            val content = below(music).let { (path, tracks) -> FolderContent.of(path, tracks) }
            assertThat(content.folders.map { Triple(it.name, it.trackCount, it.folderCount) })
                .containsExactly(Triple("b", 1, 2), Triple("B side", 1, 0)).inOrder()
            assertThat(content.tracks.map { it.title }).containsExactly("2.flac", "10.flac", "Ä.flac").inOrder()
            assertThat(content.all.map { it.title })
                .containsExactly("b/2/x.flac", "b/10/z.flac", "b/a.flac", "B side/y.flac", "2.flac", "10.flac", "Ä.flac").inOrder()

            val roots = FolderContent.ofRoots(listOf(music, music.resolve("b"), music.resolveSibling("music 2")).map { below(it) })
            assertThat(roots.folders.map { it.name to it.trackCount }).containsExactly("music" to 3, "music 2" to 1).inOrder()
        }
    }
}
