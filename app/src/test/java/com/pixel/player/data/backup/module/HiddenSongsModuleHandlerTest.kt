package com.pixel.player.data.backup.module

import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.RemovedSongEntity
import com.pixel.player.data.database.SongSummary
import com.pixel.player.data.worker.LocalSongStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class HiddenSongsModuleHandlerTest {

    @TempDir
    lateinit var tempDir: File

    /** Hidden songs of the phone, by id, with the time they were hidden. */
    private val hidden = sortedMapOf<Long, Long>()
    private var library = emptyList<SongSummary>()

    /** Those of [hidden] whose file is gone. */
    private val missing = HashSet<Long>()

    private val store = mockk<LocalSongStore> {
        coEvery { getAllHiddenSongs() } answers { hidden.map { (id, hiddenAt) -> removed(id, hiddenAt) } }
        coEvery { hideSongs(any(), any()) } answers {
            firstArg<Collection<Long>>().forEach { hidden[it] = secondArg() }
        }
        coEvery { showSongs(any()) } answers { firstArg<Collection<Long>>().forEach { hidden.remove(it) } }
    }
    private val musicDao = mockk<MusicDao> { coEvery { getAllLocalSongSummaries() } answers { library } }
    private val pendingStore by lazy { PendingRestoreStore(mockk { every { filesDir } returns tempDir }) }
    private val handler by lazy {
        HiddenSongsModuleHandler(store, BackupSongResolver(musicDao), pendingStore, GsonBuilder().serializeNulls().create())
    }

    private fun removed(id: Long, hiddenAt: Long) = RemovedSongEntity(
        songId = id, title = "Song $id", artistName = "Artist", albumName = "Album", trackNumber = 1,
        duration = 200_000L, filePath = "/music/$id.mp3", mediaStoreDateAdded = 1L, hiddenAt = hiddenAt,
        deletedAt = if (id in missing) 99L else null
    )

    private fun summary(id: Long, title: String) =
        SongSummary(id, title, "Artist", "Album", 200_000L, "/music/$title.mp3")

    private val songs = mapOf(
        "1" to BackupSongMetadata("One", "Artist", "Album", 200_000L, "/music/One.mp3"),
        "2" to BackupSongMetadata("Two", "Artist", "Album", 200_000L, "/music/Two.mp3")
    )
    private val payload = """[{"songId":1,"hiddenAt":10},{"songId":2,"hiddenAt":20}]"""

    @Test
    fun `export names the hidden songs, for the archive to describe`() = runTest {
        hidden[1L] = 10L

        assertEquals("""[{"songId":1,"hiddenAt":10}]""", handler.export())
        assertEquals(setOf("1"), handler.songIds())
    }

    @Test
    fun `a restore hides the same songs under their ids here and shows the others`() = runTest {
        library = listOf(summary(1, "Other"), summary(41, "One"), summary(42, "Two"))
        hidden[1L] = 5L

        handler.restore(payload, songs)

        assertEquals(mapOf(41L to 10L, 42L to 20L), hidden.toMap())
        assertTrue(pendingStore.waitingFor(BackupSection.HIDDEN_SONGS).isEmpty())
    }

    @Test
    fun `songs that are not here yet are hidden once a scan finds them`() = runTest {
        handler.restore(payload, songs)
        assertTrue(hidden.isEmpty())

        library = listOf(summary(1, "Other"), summary(42, "Two"))
        handler.applyPending(pendingStore)
        assertEquals(mapOf(42L to 20L), hidden.toMap())

        library += summary(41, "One")
        handler.applyPending(pendingStore)
        assertEquals(mapOf(41L to 10L, 42L to 20L), hidden.toMap())
        assertTrue(pendingStore.waitingFor(BackupSection.HIDDEN_SONGS).isEmpty())
    }

    @Test
    fun `a rollback brings the hidden songs back as they were`() = runTest {
        library = listOf(summary(1, "One"), summary(2, "Two"), summary(3, "Three"))
        hidden[3L] = 30L
        val snapshot = handler.snapshot()
        handler.restore(payload, songs)

        handler.rollback(snapshot)

        assertEquals(mapOf(3L to 30L), hidden.toMap())
    }

    @Test
    fun `a hidden song whose file is missing is backed up and keeps its mark in a rollback`() = runTest {
        hidden[3L] = 30L
        missing += 3L
        val snapshot = handler.snapshot()

        assertEquals("""[{"songId":3,"hiddenAt":30}]""", handler.export())
        assertEquals(setOf("3"), handler.songIds())

        hidden.clear()
        handler.rollback(snapshot)
        assertEquals(mapOf(3L to 30L), hidden.toMap())
    }

    @Test
    fun `a backup without hidden songs clears the mark of a missing one`() = runTest {
        hidden[3L] = 30L
        missing += 3L

        handler.restore("[]")

        assertTrue(hidden.isEmpty())
    }

    @Test
    fun `a missing song that the backup hides too stays hidden`() = runTest {
        hidden[3L] = 30L
        hidden[4L] = 40L
        missing += setOf(3L, 4L)
        val metadata = mapOf("7" to BackupSongMetadata("Song 3", "Artist", "Album", 200_000L, "/music/3.mp3"))

        handler.restore("""[{"songId":7,"hiddenAt":10}]""", metadata)

        assertEquals(mapOf(3L to 30L), hidden.toMap())
    }
}
