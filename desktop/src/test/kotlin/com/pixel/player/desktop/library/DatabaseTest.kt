package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DatabaseTest {
    @TempDir
    lateinit var temp: Path

    private val file get() = temp.resolve("library.db")

    /** As the first trial left it on the Mac of its user. */
    private suspend fun makeFirstVersion() = Database(file, LibraryIndex.VERSIONS.take(1)).use { database ->
        database.write {
            execute("INSERT INTO folders(path, scanned) VALUES ('/music', 1)")
            for (id in listOf(3L, 7L)) {
                execute(
                    """INSERT INTO tracks VALUES (?, ?, 10, 20, 30, 'Song', 'Artist', 'Album', 'Artist', 5, 1, 1, 2000, '', 1000,
                        'flac', 44100, 16, 900, 2, NULL, NULL, 0, NULL, 0, NULL, 'song', 'artist', 'album', 'artist', 'song')""",
                    id, "/music/$id.flac",
                )
            }
            execute("INSERT INTO favorites(path) VALUES ('/music/7.flac')")
        }
    }

    @Test
    fun `an older database gets what is new and keeps what it has`() = runBlocking<Unit> {
        makeFirstVersion()
        // The second time nothing is left to do.
        repeat(2) { time ->
            LibraryIndex(file).use { index ->
                assertThat(index.folders().map { it.path to it.isScanned }).containsExactly("/music" to true)
                assertThat(index.tracks("", TrackSort(), TrackFilter.All).map { it.id }).containsExactly(3L, 7L)
                assertThat(index.favorites()).containsExactly(7L)
                assertThat(index.playlists.playlists()).hasSize(time)
                index.playlists.create("Mix", listOf(index.track(7)!!))
            }
        }
    }

    @Test
    fun `a step that fails leaves the older database as it was`() = runBlocking<Unit> {
        makeFirstVersion()
        val broken = listOf("CREATE TABLE playlists(id INTEGER PRIMARY KEY)", "CREATE TABLE tracks(id INTEGER PRIMARY KEY)")
        val failure = runCatching { Database(file, LibraryIndex.VERSIONS.take(1) + listOf(broken)).use { it.read { } } }
        assertThat(failure.isFailure).isTrue()
        LibraryIndex(file).use { assertThat(it.playlists.playlists()).isEmpty() }
    }
}
