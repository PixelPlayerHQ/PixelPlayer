package com.pixel.player.presentation.viewmodel

import android.os.SystemClock
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.listenbrainz.ScrobbleManager
import com.pixel.player.data.model.Song
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.stats.PlaybackStatsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ListeningStatsTrackerTest {

    private val dailyMixManager: DailyMixManager = mockk(relaxed = true)
    private val playbackStatsRepository: PlaybackStatsRepository = mockk(relaxed = true)
    private val scrobbleManager: ScrobbleManager = mockk(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkStatic(SystemClock::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(SystemClock::class)
    }

    @Test
    fun `finalizeCurrentSession preserves listening longer than track duration`() {
        val tracker = ListeningStatsTracker(
            dailyMixManager = dailyMixManager,
            playbackStatsRepository = playbackStatsRepository,
            scrobbleManager = scrobbleManager
        )
        val song = song(
            songId = "looped-song",
            durationMs = TimeUnit.MINUTES.toMillis(3)
        )
        val listenedMs = TimeUnit.MINUTES.toMillis(12)

        every { SystemClock.elapsedRealtime() } returnsMany listOf(
            1_000L,
            1_000L + listenedMs
        )

        tracker.onSongChanged(
            song = song,
            positionMs = 0L,
            durationMs = song.duration,
            isPlaying = true
        )
        tracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        coVerify(timeout = 2_000) {
            dailyMixManager.recordPlay(song.id, listenedMs, any())
        }
        coVerify(timeout = 2_000) {
            playbackStatsRepository.recordPlayback(song.id, listenedMs, any())
        }
    }

    @Test
    fun `onProgress accumulates incremental listening time`() {
        val tracker = ListeningStatsTracker(
            dailyMixManager = dailyMixManager,
            playbackStatsRepository = playbackStatsRepository,
            scrobbleManager = scrobbleManager
        )
        val song = song(songId = "song-1")
        val firstChunkMs = 7_000L
        val secondChunkMs = 8_000L
        val expectedDurationMs = firstChunkMs + secondChunkMs

        every { SystemClock.elapsedRealtime() } returnsMany listOf(
            5_000L,
            5_000L + firstChunkMs,
            5_000L + firstChunkMs + secondChunkMs
        )

        tracker.onSongChanged(
            song = song,
            positionMs = 0L,
            durationMs = song.duration,
            isPlaying = true
        )
        tracker.onProgress(positionMs = firstChunkMs, isPlaying = true)
        tracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        coVerify(timeout = 2_000) {
            playbackStatsRepository.recordPlayback(song.id, expectedDurationMs, any())
        }
        assertThat(expectedDurationMs).isGreaterThan(TimeUnit.SECONDS.toMillis(5))
    }

    @Test
    fun `live radio stations never count as plays or scrobbles`() {
        val tracker = ListeningStatsTracker(
            dailyMixManager = dailyMixManager,
            playbackStatsRepository = playbackStatsRepository,
            scrobbleManager = scrobbleManager
        )
        val song = song(songId = "song-1")
        val station = RadioStationMedia.toSong(
            RadioStation(uuid = "station-uuid", name = "Jazz FM", streamUrl = "https://jazz.example/live")
        )
        val songListenMs = TimeUnit.MINUTES.toMillis(1)

        every { SystemClock.elapsedRealtime() } returnsMany listOf(
            1_000L,
            1_000L + songListenMs,
            1_000L + songListenMs + TimeUnit.MINUTES.toMillis(30)
        )

        tracker.onSongChanged(song = song, positionMs = 0L, durationMs = song.duration, isPlaying = true)
        // Switching to the station still ends the song's play.
        tracker.onSongChanged(song = station, positionMs = 0L, durationMs = 0L, isPlaying = true)
        tracker.ensureSession(song = station, positionMs = 0L, durationMs = 0L, isPlaying = true)
        tracker.onPlayStateChanged(isPlaying = false, positionMs = 0L)
        tracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        coVerify(exactly = 1, timeout = 2_000) {
            playbackStatsRepository.recordPlayback(song.id, songListenMs, any())
        }
        coVerify(exactly = 0) { playbackStatsRepository.recordPlayback(station.id, any(), any()) }
        coVerify(exactly = 0) { dailyMixManager.recordPlay(station.id, any(), any()) }
        verify(exactly = 0) { scrobbleManager.onPlayingNow(station.id) }
        verify(exactly = 0) { scrobbleManager.onSessionFinalized(station.id, any(), any(), any()) }
        assertThat(tracker.playbackHistory.value.map { it.songId }).containsExactly(song.id)
    }

    @Test
    fun `a restored history replaces the shown one but keeps a play that is still being stored`() = runBlocking {
        val gone = PlaybackStatsRepository.PlaybackHistoryEntry("gone", 1L)
        val restored = PlaybackStatsRepository.PlaybackHistoryEntry("restored", 2L)
        val historyReplaced = MutableSharedFlow<Unit>()
        every { playbackStatsRepository.historyReplaced } returns historyReplaced
        coEvery { playbackStatsRepository.loadPlaybackHistory(any()) } returnsMany
            listOf(listOf(gone), listOf(restored))
        coEvery { playbackStatsRepository.recordPlayback(any(), any(), any()) } coAnswers { awaitCancellation() }
        every { SystemClock.elapsedRealtime() } returnsMany listOf(0L, 60_000L)
        val scope = CoroutineScope(Job())
        val tracker = ListeningStatsTracker(
            dailyMixManager = dailyMixManager,
            playbackStatsRepository = playbackStatsRepository,
            scrobbleManager = scrobbleManager
        )
        withTimeout(5_000) {
            tracker.initialize(scope)
            val firstLoad = tracker.historyLoads.first { it > 0 }
            assertThat(tracker.playbackHistory.value).containsExactly(gone)

            val song = song(songId = "song-1")
            tracker.onSongChanged(song = song, positionMs = 0L, durationMs = song.duration, isPlaying = true)
            tracker.finalizeCurrentSession()
            assertThat(tracker.historyLoads.value).isEqualTo(firstLoad)
            historyReplaced.subscriptionCount.first { it > 0 }
            historyReplaced.emit(Unit)

            tracker.historyLoads.first { it > firstLoad }
            assertThat(tracker.playbackHistory.value.map { it.songId }).containsExactly("song-1", "restored").inOrder()
        }
        scope.cancel()
    }

    private fun song(songId: String, durationMs: Long = 5 * 60 * 1000L): Song = Song(
        id = songId,
        title = "Song $songId",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "/music/$songId.mp3",
        contentUriString = "content://media/external/audio/media/$songId",
        albumArtUriString = null,
        duration = durationMs,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )
}
