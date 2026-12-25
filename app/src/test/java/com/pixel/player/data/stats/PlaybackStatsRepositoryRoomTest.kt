package com.pixel.player.data.stats

import android.content.Context
import android.util.AtomicFile
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.pixel.player.data.database.PlaybackEventDao
import com.pixel.player.data.database.PlaybackEventEntity
import com.pixel.player.data.database.PlaybackHistoryRow
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.ZoneId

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
        override suspend fun getOverlapping(startMs: Long, endMs: Long) = synchronized(rows) {
            rows.filter { it.endTimestamp > startMs && it.startTimestamp < endMs }
        }
        override suspend fun getDistinctSongIds() = synchronized(rows) { rows.map { it.songId }.distinct() }
        override suspend fun getRecentHistory(limit: Int) =
            synchronized(rows) { rows.takeLast(limit).map { PlaybackHistoryRow(it.songId, it.timestamp) } }
        override fun observeLastPlays(sinceMs: Long) = emptyFlow<List<PlaybackHistoryRow>>()
        override suspend fun count() = synchronized(rows) { rows.size }
        override suspend fun deleteAll() { synchronized(rows) { rows.clear() } }
        override suspend fun moveSong(fromId: String, toId: String) {
            synchronized(rows) { rows.replaceAll { if (it.songId == fromId) it.copy(songId = toId) else it } }
        }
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
    fun `a play recorded while the clock is years ahead keeps the history`() = runBlocking {
        val repository = repository()
        repository.recordPlayback("real", 30_000L, timestamp = BASE)

        repository.recordPlayback("ahead", 30_000L, timestamp = BASE + 3 * 366 * 86_400_000L)

        assertThat(repository.loadPlayedSongIds()).containsExactly("real", "ahead")
        assertThat(dao.rows.map { it.songId }).isEqualTo(listOf("real", "ahead"))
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

    @Test
    fun `a restore that cannot store the history fails and keeps the old one`() = runBlocking {
        val repository = repository()
        repository.recordPlayback("mine", 30_000L, BASE)
        dao.replaceFailure = IllegalStateException("disk full")

        val result = runCatching {
            repository.importEventsFromBackup(listOf(PlaybackStatsRepository.PlaybackEvent("theirs", BASE, 30_000L)))
        }

        assertThat(repository.loadPlayedSongIds()).containsExactly("mine")
        assertThat(result.exceptionOrNull()).hasMessageThat().isEqualTo("disk full")
    }

    @Test
    fun `a week reads its own plays and songs, and the backup still gets the whole history`() = runBlocking {
        val now = BASE
        val lastYear = now - 400L * 24 * 60 * 60_000L
        for ((songId, end) in listOf("old" to lastYear, "carried" to weekStart(now) + 10_000L, "new" to now - 1_000L)) {
            dao.insert(PlaybackEventEntity(0L, songId, end, 30_000L, end - 30_000L, end))
        }
        val repository = repository()
        val askedFor = mutableListOf<Set<String>>()

        val summary = repository.loadSummary(StatsTimeRange.WEEK, { askedFor += it; emptyList() }, now)

        assertThat(askedFor).containsExactly(setOf("carried", "new"))
        // "carried" started last week: its time counts, the play does not.
        assertThat(summary.totalPlayCount).isEqualTo(1)
        assertThat(summary.totalDurationMs).isEqualTo(40_000L)
        assertThat(repository.exportEventsForBackup().map { it.songId }).containsExactly("old", "carried", "new")

        // The same with the whole history in memory.
        assertThat(repository.loadSummary(StatsTimeRange.WEEK, { emptyList() }, now)).isEqualTo(summary)
    }

    private fun weekStart(now: Long) = checkNotNull(StatsTimeRange.WEEK.startMillis(now, ZoneId.systemDefault()))

    @Test
    fun `moved plays count for the new song id`() = runBlocking {
        val repository = repository()
        repository.recordPlayback("restored:1", 30_000L, BASE)
        repository.recordPlayback("2", 30_000L, BASE + 60_000L)
        assertThat(repository.exportEventsForBackup()).hasSize(2)

        repository.moveSongs(mapOf("restored:1" to "41"))

        assertThat(repository.exportEventsForBackup().map { it.songId }).containsExactly("41", "2").inOrder()
    }

    private companion object {
        const val BASE = 1_770_000_000_000L
    }
}
