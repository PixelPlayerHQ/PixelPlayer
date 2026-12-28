package com.pixel.player.data.stats

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.pixel.player.data.database.PlaybackEventDao
import com.pixel.player.data.database.PlaybackEventEntity
import com.pixel.player.data.database.PlaybackHistoryRow
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import io.mockk.every
import io.mockk.mockk
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class PlaybackStatsRepositoryTest {

    @Test
    fun `loadSummary excludes event that only touches the start boundary`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val now = LocalDate.of(2026, 4, 10)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()

        val boundaryTouchingEvent = PlaybackStatsRepository.PlaybackEvent(
            songId = "song-1",
            timestamp = now,
            durationMs = 10_000L,
            startTimestamp = now - 10_000L,
            endTimestamp = now
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1")),
            allEvents = listOf(boundaryTouchingEvent),
            nowMillis = now
        )

        assertThat(summary.totalDurationMs).isEqualTo(0L)
        assertThat(summary.totalPlayCount).isEqualTo(0)
    }

    @Test
    fun `loadSummary preserves playback longer than track duration`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(10, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val listenedMs = TimeUnit.MINUTES.toMillis(15)
        val event = PlaybackStatsRepository.PlaybackEvent(
            songId = "song-1",
            timestamp = start + listenedMs,
            durationMs = listenedMs,
            startTimestamp = start,
            endTimestamp = start + listenedMs
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1", durationMs = TimeUnit.MINUTES.toMillis(3))),
            allEvents = listOf(event),
            nowMillis = start + listenedMs + 1_000L
        )

        assertThat(summary.totalDurationMs).isEqualTo(listenedMs)
        assertThat(summary.totalPlayCount).isEqualTo(1)
        assertThat(summary.songs.single().totalDurationMs).isEqualTo(listenedMs)
    }

    @Test
    fun `loadSummary does not count short gaps between spans as listened time`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(12, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val firstDurationMs = 10_000L
        val secondDurationMs = 10_000L
        val gapMs = 1_000L
        val events = listOf(
            PlaybackStatsRepository.PlaybackEvent(
                songId = "song-1",
                timestamp = start + firstDurationMs,
                durationMs = firstDurationMs,
                startTimestamp = start,
                endTimestamp = start + firstDurationMs
            ),
            PlaybackStatsRepository.PlaybackEvent(
                songId = "song-2",
                timestamp = start + firstDurationMs + gapMs + secondDurationMs,
                durationMs = secondDurationMs,
                startTimestamp = start + firstDurationMs + gapMs,
                endTimestamp = start + firstDurationMs + gapMs + secondDurationMs
            )
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1"), song("song-2")),
            allEvents = events,
            nowMillis = start + firstDurationMs + gapMs + secondDurationMs + 1_000L
        )

        assertThat(summary.totalDurationMs).isEqualTo(firstDurationMs + secondDurationMs)
        assertThat(summary.totalPlayCount).isEqualTo(2)
    }

    @Test
    fun `buildSummaryFromEvents uses event spans without filesystem persistence`() = runTest {
        val repository = createRepository()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(9, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val durationMs = 30_000L
        val events = listOf(
            PlaybackStatsRepository.PlaybackEvent(
                songId = "song-1",
                timestamp = start + durationMs,
                durationMs = durationMs,
                startTimestamp = start,
                endTimestamp = start + durationMs
            )
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1")),
            allEvents = events,
            nowMillis = start + durationMs + 1_000L
        )

        assertThat(summary.totalDurationMs).isEqualTo(durationMs)
        assertThat(summary.uniqueSongs).isEqualTo(1)
    }

    @Test
    fun `spellings of one artist share a place in top artists`() = runTest {
        val start = millis(LocalDateTime.of(2026, 4, 10, 14, 0))
        val spellings = listOf("مُحَمَّد عَبْدُه", "محمد عبده", "محمد عبده")

        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = spellings.mapIndexed { index, name -> song(songId = "song-$index", artist = name) },
            allEvents = spellings.indices.map { event("song-$it", start + it * 60_000L, 60_000L) },
            nowMillis = start + 10 * 60_000L
        )

        val artist = summary.topArtists.single()
        assertThat(artist.artist).isEqualTo("محمد عبده")
        assertThat(artist.uniqueSongs).isEqualTo(3)
        assertThat(artist.totalDurationMs).isEqualTo(180_000L)
    }

    @Test
    fun `loadSummary separates multi artist playback in top artists`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(14, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val durationMs = 60_000L
        val event = PlaybackStatsRepository.PlaybackEvent(
            songId = "song-1",
            timestamp = start + durationMs,
            durationMs = durationMs,
            startTimestamp = start,
            endTimestamp = start + durationMs
        )
        val collaboration = song(
            songId = "song-1",
            artist = "Artist A",
            artists = listOf(
                ArtistRef(id = 1L, name = "Artist A", isPrimary = true),
                ArtistRef(id = 2L, name = "Artist B", isPrimary = false)
            )
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(collaboration),
            allEvents = listOf(event),
            nowMillis = start + durationMs + 1_000L
        )

        assertThat(summary.topArtists.map { it.artist })
            .containsExactly("Artist A", "Artist B")
            .inOrder()
        summary.topArtists.forEach { artist ->
            assertThat(artist.totalDurationMs).isEqualTo(durationMs)
            assertThat(artist.playCount).isEqualTo(1)
            assertThat(artist.uniqueSongs).isEqualTo(1)
        }
    }

    @Test
    fun `loadSummary counts separated artists in genre uniqueness`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(15, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val durationMs = 30_000L
        val event = PlaybackStatsRepository.PlaybackEvent(
            songId = "song-1",
            timestamp = start + durationMs,
            durationMs = durationMs,
            startTimestamp = start,
            endTimestamp = start + durationMs
        )
        val collaboration = song(
            songId = "song-1",
            artist = "Artist A",
            artists = listOf(
                ArtistRef(id = 1L, name = "Artist A", isPrimary = true),
                ArtistRef(id = 2L, name = "Artist B", isPrimary = false)
            ),
            genre = "Pop"
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(collaboration),
            allEvents = listOf(event),
            nowMillis = start + durationMs + 1_000L
        )

        assertThat(summary.topGenres.single().uniqueArtists).isEqualTo(2)
    }

    @Test
    fun `loadSummary credits a multi-genre song to each of its genres`() = runTest {
        val repository = createRepository()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(15, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        fun play(songId: String, offsetMs: Long, durationMs: Long) = PlaybackStatsRepository.PlaybackEvent(
            songId = songId,
            timestamp = start + offsetMs + durationMs,
            durationMs = durationMs,
            startTimestamp = start + offsetMs,
            endTimestamp = start + offsetMs + durationMs
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(
                song("song-1", genre = "House; Electronic"),
                song("song-2", genre = "house"),
                song("song-3", genre = null)
            ),
            allEvents = listOf(
                play("song-1", offsetMs = 0L, durationMs = 60_000L),
                play("song-2", offsetMs = 120_000L, durationMs = 30_000L),
                play("song-3", offsetMs = 240_000L, durationMs = 10_000L)
            ),
            nowMillis = start + 600_000L
        )

        val genres = summary.topGenres.associate { it.genre to it.totalDurationMs }
        assertThat(genres).containsExactly(
            "House", 90_000L,
            "Electronic", 60_000L
        )
        assertThat(summary.topGenres.single { it.genre == "House" }.playCount).isEqualTo(2)
    }

    @Test
    fun `hasListeningActivity is false for an empty summary and true when a play falls in range`() {
        val repository = createRepository()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(9, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val now = start + 60_000L

        val empty = repository.buildSummaryFromEvents(
            range = StatsTimeRange.WEEK,
            songs = listOf(song("song-1")),
            allEvents = emptyList(),
            nowMillis = now
        )
        val active = repository.buildSummaryFromEvents(
            range = StatsTimeRange.WEEK,
            songs = listOf(song("song-1")),
            allEvents = listOf(event("song-1", start, durationMs = 30_000L)),
            nowMillis = now
        )

        assertThat(empty.hasListeningActivity()).isFalse()
        assertThat(active.hasListeningActivity()).isTrue()
    }

    @Test
    fun `timeline entries and the peak day name their place in the range`() {
        val repository = createRepository()
        // A Wednesday.
        val start = millis(LocalDateTime.of(2026, 4, 8, 10, 0))
        fun summary(range: StatsTimeRange) = repository.buildSummaryFromEvents(
            range = range,
            songs = listOf(song("song-1")),
            allEvents = listOf(event("song-1", start, durationMs = 30_000L)),
            nowMillis = start + 60_000L
        )
        fun playedAt(range: StatsTimeRange) = summary(range).timeline.single { it.playCount > 0 }.position

        assertThat(playedAt(StatsTimeRange.DAY)).isEqualTo(8)
        assertThat(playedAt(StatsTimeRange.WEEK)).isEqualTo(DayOfWeek.WEDNESDAY.value)
        assertThat(playedAt(StatsTimeRange.MONTH)).isEqualTo(2)
        assertThat(playedAt(StatsTimeRange.YEAR)).isEqualTo(4)
        assertThat(playedAt(StatsTimeRange.ALL)).isEqualTo(2026)
        assertThat(summary(StatsTimeRange.WEEK).peakDay).isEqualTo(DayOfWeek.WEDNESDAY)
    }

    @Test
    fun `repeats without a pause are separate plays while their time counts once`() {
        val start = millis(LocalDateTime.of(2026, 4, 10, 10, 0))
        val length = TimeUnit.MINUTES.toMillis(3)
        // Every other play is recorded as starting a millisecond before the previous one ended.
        val plays = (0 until 10).map { index ->
            val early = (index % 2).toLong()
            event("song-1", start + index * length - early, durationMs = length + early)
        }

        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1", genre = "Rock")),
            allEvents = plays,
            nowMillis = start + 10 * length
        )

        assertThat(summary.totalPlayCount).isEqualTo(10)
        assertThat(summary.totalDurationMs).isEqualTo(10 * length)
        assertThat(summary.songs.single().playCount).isEqualTo(10)
        assertThat(summary.songs.single().totalDurationMs).isEqualTo(10 * length)
        assertThat(summary.topArtists.single().playCount).isEqualTo(10)
        assertThat(summary.topAlbums.single().playCount).isEqualTo(10)
        assertThat(summary.topGenres.single().playCount).isEqualTo(10)
        assertThat(summary.timeline.sumOf { it.playCount }).isEqualTo(10)
    }

    @Test
    fun `a play recorded twice counts once`() {
        val start = millis(LocalDateTime.of(2026, 4, 10, 10, 0))

        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1")),
            allEvents = listOf(
                event("song-1", start, durationMs = 180_000L),
                event("song-1", start, durationMs = 180_000L),
                event("song-1", start + 60_000L, durationMs = 130_000L)
            ),
            nowMillis = start + 600_000L
        )

        assertThat(summary.totalPlayCount).isEqualTo(1)
        assertThat(summary.totalDurationMs).isEqualTo(190_000L)
    }

    @Test
    fun `totals and averages cover every song of a long history, not only the listed ones`() {
        val start = millis(LocalDateTime.of(2026, 4, 1, 0, 0))
        val length = TimeUnit.MINUTES.toMillis(1)
        val songIds = (0 until 150).map { "song-$it" }
        val plays = (0 until 600).map { index -> event(songIds[index % 150], start + index * 2 * length, length) }

        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.YEAR,
            // The first song has been deleted since.
            songs = songIds.drop(1).map { song(it) },
            allEvents = plays,
            nowMillis = start + 1_200 * length
        )

        assertThat(summary.songs).hasSize(100)
        assertThat(summary.uniqueSongs).isEqualTo(150)
        assertThat(summary.totalPlayCount).isEqualTo(600)
        assertThat(summary.averagePlaysPerSong).isEqualTo(4.0)
        assertThat(summary.songDurationsMs).hasSize(150)
        assertThat(summary.songDurationsMs.sum()).isEqualTo(600 * length)
    }

    @Test
    fun `day timeline follows the clock on days it changes`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val minutes30 = TimeUnit.MINUTES.toMillis(30)
        fun timeline(vararg starts: LocalDateTime): List<Long> = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1")),
            allEvents = starts.map { event("song-1", millis(it, berlin), minutes30) },
            nowMillis = millis(starts.last().toLocalDate().atTime(23, 59), berlin),
            zoneId = berlin
        ).timeline.map { it.totalDurationMs }

        // 25 hours: the last one is still part of the day.
        assertThat(timeline(LocalDateTime.of(2026, 10, 25, 3, 15), LocalDateTime.of(2026, 10, 25, 23, 10)))
            .containsExactly(minutes30, 0L, 0L, 0L, 0L, minutes30).inOrder()
        // 23 hours: 4:15 is only three and a quarter hours after midnight.
        assertThat(timeline(LocalDateTime.of(2026, 3, 29, 4, 15)))
            .containsExactly(0L, minutes30, 0L, 0L, 0L, 0L).inOrder()
    }

    @Test
    fun `a week starts on Monday midnight and its averages count the days without listening`() {
        val hour = TimeUnit.HOURS.toMillis(1)
        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.WEEK,
            songs = listOf(song("song-1"), song("song-2")),
            allEvents = listOf(
                event("song-2", millis(LocalDateTime.of(2026, 4, 5, 20, 0)), hour),
                // Runs from Sunday into Monday: only the Monday part belongs to the week, and the
                // play was already counted in the week it started in.
                event("song-1", millis(LocalDateTime.of(2026, 4, 5, 23, 0)), 3 * hour),
                event("song-1", millis(LocalDateTime.of(2026, 4, 6, 2, 0)), hour)
            ),
            nowMillis = millis(LocalDateTime.of(2026, 4, 12, 18, 0))
        )

        assertThat(summary.startTimestamp).isEqualTo(millis(LocalDateTime.of(2026, 4, 6, 0, 0)))
        assertThat(summary.uniqueSongs).isEqualTo(1)
        assertThat(summary.totalDurationMs).isEqualTo(3 * hour)
        assertThat(summary.totalPlayCount).isEqualTo(1)
        assertThat(summary.timeline.map { it.playCount }).containsExactly(1, 0, 0, 0, 0, 0, 0).inOrder()
        assertThat(summary.averageDailyDurationMs).isEqualTo(3 * hour / 7)
        assertThat(summary.averageSessionsPerDay).isWithin(0.001).of(1.0 / 7)
    }

    @Test
    fun `albums that share a title stay apart and name their artist`() {
        val start = millis(LocalDateTime.of(2026, 4, 10, 10, 0))

        val summary = createRepository().buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(
                song("song-1", artist = "Aurora", album = "Greatest Hits", albumId = 1L),
                song("song-2", artist = "Mira feat. Aurora", album = "Greatest Hits", albumId = 2L, albumArtist = "Mira")
            ),
            allEvents = listOf(
                event("song-1", start, durationMs = 60_000L),
                event("song-2", start + 100_000L, durationMs = 30_000L)
            ),
            nowMillis = start + 200_000L
        )

        assertThat(summary.topAlbums.map { Triple(it.albumId, it.artist, it.totalDurationMs) })
            .containsExactly(Triple(1L, "Aurora", 60_000L), Triple(2L, "Mira", 30_000L))
            .inOrder()
    }

    private fun millis(dateTime: LocalDateTime, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        dateTime.atZone(zoneId).toInstant().toEpochMilli()

    private fun event(songId: String, startMillis: Long, durationMs: Long) =
        PlaybackStatsRepository.PlaybackEvent(
            songId = songId,
            timestamp = startMillis + durationMs,
            durationMs = durationMs,
            startTimestamp = startMillis,
            endTimestamp = startMillis + durationMs
        )

    private fun createRepository(): PlaybackStatsRepository {
        val uniqueDir = createTempDirectory(
            "playback-stats-test-${Instant.now().toEpochMilli()}-"
        ).toFile()
        val testContext = mockk<android.content.Context>(relaxed = true)
        every { testContext.filesDir } returns uniqueDir
        return PlaybackStatsRepository(testContext)
    }

    @Test
    fun `unknown buckets from deleted songs stay out of rankings but count in totals`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(10, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        fun event(songId: String, offsetMs: Long) = PlaybackStatsRepository.PlaybackEvent(
            songId = songId,
            timestamp = start + offsetMs + 60_000L,
            durationMs = 60_000L,
            startTimestamp = start + offsetMs,
            endTimestamp = start + offsetMs + 60_000L
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(song("song-1", genre = "Rock")),
            allEvents = listOf(event("song-1", 0L), event("deleted-song", 120_000L)),
            nowMillis = start + 300_000L
        )

        assertThat(summary.totalPlayCount).isEqualTo(2)
        assertThat(summary.topArtists.map { it.artist }).containsExactly("Artist")
        assertThat(summary.topAlbums.map { it.album }).containsExactly("Album")
        assertThat(summary.topGenres.map { it.genre }).containsExactly("Rock")
    }

    @Test
    fun `missing tag placeholders from untagged songs stay out of rankings`() = runTest {
        val repository = createRepository()
        val zoneId = ZoneId.systemDefault()
        val start = LocalDate.of(2026, 4, 10)
            .atTime(10, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        fun event(songId: String, offsetMs: Long) = PlaybackStatsRepository.PlaybackEvent(
            songId = songId,
            timestamp = start + offsetMs + 60_000L,
            durationMs = 60_000L,
            startTimestamp = start + offsetMs,
            endTimestamp = start + offsetMs + 60_000L
        )

        val summary = repository.buildSummaryFromEvents(
            range = StatsTimeRange.DAY,
            songs = listOf(
                song("song-1", genre = "Rock"),
                song("untagged-1", artist = "<unknown>", album = "unknown", genre = "<unknown>"),
                song("untagged-2", artist = "unknown", album = "<unknown>", genre = "unknown")
            ),
            allEvents = listOf(
                event("song-1", 0L),
                event("untagged-1", 120_000L),
                event("untagged-2", 240_000L)
            ),
            nowMillis = start + 420_000L
        )

        assertThat(summary.totalPlayCount).isEqualTo(3)
        assertThat(summary.topArtists.map { it.artist }).containsExactly("Artist")
        assertThat(summary.topAlbums.map { it.album }).containsExactly("Album")
        assertThat(summary.topGenres.map { it.genre }).containsExactly("Rock")
    }

    @Test
    fun `concurrent recordPlayback and loadPlayedSongIds or loadSummary never throw ConcurrentModificationException`() {
        val tempDir = createTempDirectory("stats-concurrency").toFile()
        try {
            val context = mockk<Context>(relaxed = true) {
                every { filesDir } returns tempDir
                every { getString(any()) } returns ""
                every { getString(any(), *anyVararg()) } returns ""
            }
            val rows = java.util.Collections.synchronizedList(mutableListOf<PlaybackEventEntity>())
            val fakeDao = object : PlaybackEventDao {
                override suspend fun insert(event: PlaybackEventEntity): Long {
                    rows.add(event)
                    return rows.size.toLong()
                }
                override suspend fun insertAll(events: List<PlaybackEventEntity>) {
                    rows.addAll(events)
                }
                override suspend fun getAllOrdered(): List<PlaybackEventEntity> = synchronized(rows) { rows.toList() }
                override suspend fun getOverlapping(startMs: Long, endMs: Long): List<PlaybackEventEntity> =
                    error("Only ranges with a start are read in part")
                override suspend fun getDistinctSongIds(): List<String> = synchronized(rows) { rows.map { it.songId }.distinct() }
                override suspend fun getRecentHistory(limit: Int): List<PlaybackHistoryRow> =
                    synchronized(rows) { rows.takeLast(limit).reversed().map { PlaybackHistoryRow(it.songId, it.timestamp) } }
                override fun observeLastPlays(sinceMs: Long): Flow<List<PlaybackHistoryRow>> = emptyFlow()
                override suspend fun count(): Int = rows.size
                override suspend fun deleteAll() {
                    rows.clear()
                }
                override suspend fun moveSong(fromId: String, toId: String) = Unit
            }

            val repository = PlaybackStatsRepository(
                context = context,
                gsonProvider = dagger.Lazy { Gson() },
                playbackEventDao = fakeDao
            )
            val baseTime = 1_770_000_000_000L
            runBlocking {
                // Prime cachedEvents via readEvents()
                repository.recordPlayback("seed", 30_000L, baseTime)
                assertThat(repository.loadSummary(StatsTimeRange.ALL, { listOf(song("seed")) }, baseTime).totalPlayCount).isEqualTo(1)

                coroutineScope {
                    val writer = async(Dispatchers.IO) {
                        repeat(400) { i ->
                            repository.recordPlayback("song-$i", 20_000L, baseTime + (i + 1) * 60_000L)
                        }
                    }
                    val idReader = async(Dispatchers.IO) {
                        repeat(400) {
                            val ids = repository.loadPlayedSongIds()
                            assertThat(ids).contains("seed")
                        }
                    }
                    val summaryReader = async(Dispatchers.IO) {
                        repeat(100) {
                            val summary = repository.loadSummary(StatsTimeRange.ALL, { listOf(song("seed")) }, baseTime + 50_000_000L)
                            assertThat(summary.totalPlayCount).isAtLeast(1)
                        }
                    }
                    writer.await()
                    idReader.await()
                    summaryReader.await()
                }
                assertThat(repository.loadPlayedSongIds()).hasSize(401)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun song(
        songId: String,
        durationMs: Long = 5 * 60 * 1000L,
        artist: String = "Artist",
        artists: List<ArtistRef> = emptyList(),
        genre: String? = null,
        album: String = "Album",
        albumId: Long = 1L,
        albumArtist: String? = null
    ): Song = Song(
        id = songId,
        title = "Song $songId",
        artist = artist,
        artistId = 1L,
        artists = artists,
        album = album,
        albumId = albumId,
        albumArtist = albumArtist,
        path = "/music/$songId.mp3",
        contentUriString = "content://media/external/audio/media/$songId",
        albumArtUriString = null,
        duration = durationMs,
        genre = genre,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )
}
