package com.lostf1sh.pixelplayeross.data.stats

import android.content.Context
import android.util.AtomicFile
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.lostf1sh.pixelplayeross.data.database.PlaybackEventDao
import com.lostf1sh.pixelplayeross.data.database.PlaybackEventEntity
import com.lostf1sh.pixelplayeross.data.database.PlaybackHistoryRow
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PlaybackStatsRepositoryRoomTest {

    @TempDir
    lateinit var filesDir: File

    private val historyFile get() = File(filesDir, "playback_history.json")
    private val dao = FakeDao()

    /** Behaves like the real DAO: [replaceAll] is one transaction. */
    private class FakeDao : PlaybackEventDao {
        val rows = mutableListOf<PlaybackEventEntity>()
        var replaceFailure: Throwable? = null
        var replaceCalls = 0
        var insertDelayMs = 0L
        var loadDelayMs = 0L

        override suspend fun insert(event: PlaybackEventEntity): Long {
            synchronized(rows) { rows += event }
            delay(insertDelayMs)
            return 1L
        }
        override suspend fun insertAll(events: List<PlaybackEventEntity>) { synchronized(rows) { rows += events } }
        override suspend fun getAllOrdered(): List<PlaybackEventEntity> {
            val snapshot = synchronized(rows) { rows.toList() }
            delay(loadDelayMs)
            return snapshot
        }
        override suspend fun getDistinctSongIds() = synchronized(rows) { rows.map { it.songId }.distinct() }
        override suspend fun getRecentHistory(limit: Int) =
            synchronized(rows) { rows.takeLast(limit).map { PlaybackHistoryRow(it.songId, it.timestamp) } }
        override suspend fun count() = synchronized(rows) { rows.size }
        override suspend fun deleteOlderThan(cutoffMs: Long) {
            synchronized(rows) { rows.removeAll { it.endTimestamp < cutoffMs } }
        }
        override suspend fun deleteAll() { synchronized(rows) { rows.clear() } }
        override suspend fun replaceAll(events: List<PlaybackEventEntity>) {
            replaceCalls++
            replaceFailure?.let { throw it }
            deleteAll()
            insertAll(events)
        }
    }

    @BeforeEach
    fun setUp() {
        // android.util.AtomicFile is an empty stub on the JVM; back it with the real file.
        mockkConstructor(AtomicFile::class)
        every { anyConstructed<AtomicFile>().openRead() } answers { historyFile.inputStream() }
        every { anyConstructed<AtomicFile>().delete() } answers { historyFile.delete() }
    }

    @AfterEach
    fun tearDown() = unmockkConstructor(AtomicFile::class)

    private fun repository() = PlaybackStatsRepository(
        context = mockk<Context>(relaxed = true) { every { filesDir } returns this@PlaybackStatsRepositoryRoomTest.filesDir },
        gsonProvider = dagger.Lazy { Gson() },
        playbackEventDao = dao
    )

    private fun writeLegacyHistory(count: Int = 50) = historyFile.writeText(
        (0 until count).joinToString(",", "[", "]") {
            """{"songId":"old-$it","timestamp":${BASE + it * 60_000L},"durationMs":30000}"""
        }
    )

    @Test
    fun `legacy history moves to Room and its file is removed`() = runBlocking {
        writeLegacyHistory()

        assertThat(repository().loadPlayedSongIds()).hasSize(50)

        assertThat(dao.rows).hasSize(50)
        assertThat(historyFile.exists()).isFalse()
    }

    @Test
    fun `history survives a move that was cancelled and a play recorded before the restart`() = runBlocking {
        writeLegacyHistory()
        dao.replaceFailure = CancellationException("screen closed")
        val first = repository()
        assertThat(runCatching { first.loadPlayedSongIds() }.exceptionOrNull())
            .isInstanceOf(CancellationException::class.java)
        assertThat(dao.replaceCalls).isEqualTo(1)

        // The move fails again, this time with an error, so the play is stored next to the file.
        dao.replaceFailure = IllegalStateException("disk full")
        first.recordPlayback("new", 30_000L, BASE + 10_000_000L)
        assertThat(dao.rows.map { it.songId }).containsExactly("new")
        assertThat(historyFile.exists()).isTrue()

        dao.replaceFailure = null
        assertThat(repository().loadPlayedSongIds()).hasSize(51)
        assertThat(historyFile.exists()).isFalse()
    }

    @Test
    fun `a move that stopped before removing the file does not duplicate plays`() = runBlocking {
        writeLegacyHistory()
        repository().loadPlayedSongIds()
        writeLegacyHistory()

        repository().loadPlayedSongIds()

        assertThat(dao.rows).hasSize(50)
    }

    @Test
    fun `an unreadable history file is kept`() = runBlocking {
        historyFile.writeText("""[{"songId":"old-0","timest""")

        val repository = repository()
        repository.recordPlayback("new", 30_000L, BASE)

        assertThat(repository.loadPlayedSongIds()).containsExactly("new")
        assertThat(historyFile.exists()).isTrue()
    }

    @Test
    fun `a play recorded while the history loads is counted exactly once`() = runBlocking {
        // Slow load: the play arrives after the rows were read. Slow insert: the load sees the row
        // before the play reaches the cache.
        for ((loadDelay, insertDelay, recordFirst) in listOf(Triple(200L, 0L, false), Triple(0L, 200L, true))) {
            dao.deleteAll()
            dao.loadDelayMs = loadDelay
            dao.insertDelayMs = insertDelay
            val repository = repository()
            val record = suspend { repository.recordPlayback("song", 30_000L, BASE) }
            val load = suspend { repository.exportEventsForBackup(); Unit }

            val first = async(Dispatchers.IO) { if (recordFirst) record() else load() }
            delay(50)
            val second = async(Dispatchers.IO) { if (recordFirst) load() else record() }
            first.await()
            second.await()

            assertThat(repository.exportEventsForBackup().map { it.songId }).containsExactly("song")
        }
    }

    private companion object {
        const val BASE = 1_770_000_000_000L
    }
}
