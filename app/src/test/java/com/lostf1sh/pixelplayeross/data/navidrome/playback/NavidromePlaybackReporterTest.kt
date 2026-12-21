package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NavidromePlaybackReporterTest {

    private class FakeClock : NavidromePlaybackClock() {
        var realtime = 1_000L
        var wall = 1_700_000_000_000L
        override fun elapsedRealtimeMs() = realtime
        override fun currentTimeMs() = wall
        fun advance(ms: Long) {
            realtime += ms
            wall += ms
        }
    }

    private val clock = FakeClock()
    private var loggedIn = true
    private val repository = mockk<NavidromeRepository> {
        every { isLoggedIn } answers { loggedIn }
        every { serverUrl } returns "https://music.example"
        every { username } returns "alice"
    }
    private val api = mockk<NavidromeApiService> {
        every { cachedCapabilities } returns null
        every { isEndpointMissing(any()) } returns false
        coEvery { reportNowPlaying(any(), any(), any(), any(), any()) } returns Result.success(Unit)
        coEvery { scrobble(any(), any(), any()) } returns Result.success(Unit)
    }
    private val queue = mockk<NavidromeScrobbleQueue>(relaxed = true) {
        coEvery { hasPending(any()) } returns false
    }

    private fun TestScope.reporter() = NavidromePlaybackReporter(
        repository, api, queue, clock, CoroutineScope(UnconfinedTestDispatcher(testScheduler))
    )

    @Test
    fun `a play counts once half the track was listened to`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        clock.advance(29_000)
        reporter.onTick(positionMs = 29_000, playbackRate = 1f)
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
        assertThat(reporter.nextTickDelayMs()).isEqualTo(1_000)

        clock.advance(1_000)
        reporter.onTick(positionMs = 30_000, playbackRate = 1f)
        clock.advance(20_000)
        reporter.onTick(positionMs = 50_000, playbackRate = 1f)
        reporter.onTrackChanged("s2", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
    }

    @Test
    fun `a manual skip after the threshold still counts the play`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged("s1", durationMs = 600_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        // Four minutes cap the threshold of a ten-minute track; no tick ran in between.
        clock.advance(241_000)
        reporter.onTrackChanged("s2", durationMs = 200_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
        coVerify(exactly = 0) { api.scrobble("s2", any(), any()) }
    }

    @Test
    fun `paused time and early skips don't count`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(20_000)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 20_000, playbackRate = 1f)
        clock.advance(600_000)
        reporter.onPlayingChanged(isPlaying = true, positionMs = 20_000, playbackRate = 1f)
        clock.advance(5_000)
        reporter.onPlaybackStopped(positionMs = 25_000, playbackRate = 1f)

        coVerify(exactly = 0) { api.scrobble(any(), true, any()) }
    }

    @Test
    fun `now playing reports never count plays themselves`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(10_000)
        reporter.onTick(positionMs = 10_000, playbackRate = 1f)
        reporter.onSeek(positionMs = 40_000, isPlaying = true, playbackRate = 1f)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 40_000, playbackRate = 1f)
        reporter.onPlaybackStopped(positionMs = 40_000, playbackRate = 1f)

        coVerify(exactly = 5) { api.reportNowPlaying("s1", any(), any(), any(), ignoreScrobble = true) }
        coVerify(exactly = 0) { api.reportNowPlaying(any(), any(), any(), any(), ignoreScrobble = false) }
    }

    @Test
    fun `a play the server can't take now waits in the queue with its start time`() = runTest {
        coEvery { api.scrobble(any(), any(), any()) } returns Result.failure(IOException("offline"))
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        reporter.onTrackChanged(null, durationMs = 0, positionMs = 0, isPlaying = false, playbackRate = 1f)

        coVerify { queue.enqueue("https://music.example|alice", PendingScrobble("s1", startedAt)) }
    }

    @Test
    fun `refused plays are not queued`() = runTest {
        coEvery { api.scrobble(any(), any(), any()) } returns Result.failure(HttpStatusException(404))
        val reporter = reporter()
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        reporter.onPlaybackStopped(positionMs = 31_000, playbackRate = 1f)

        coVerify(exactly = 1) { api.scrobble("s1", true, any()) }
        coVerify(exactly = 0) { queue.enqueue(any(), any()) }
    }

    @Test
    fun `send failures are classified for retry`() {
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(IOException()))
            .isEqualTo(ScrobbleSendOutcome.RETRY_LATER)
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(HttpStatusException(503)))
            .isEqualTo(ScrobbleSendOutcome.RETRY_LATER)
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(HttpStatusException(429)))
            .isEqualTo(ScrobbleSendOutcome.RETRY_LATER)
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(SubsonicException(40, "wrong")))
            .isEqualTo(ScrobbleSendOutcome.RETRY_LATER)
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(SubsonicException(70, "gone")))
            .isEqualTo(ScrobbleSendOutcome.DROPPED)
        assertThat(NavidromePlaybackReporter.scrobbleOutcomeFor(HttpStatusException(501)))
            .isEqualTo(ScrobbleSendOutcome.DROPPED)
    }

    @Test
    fun `nothing is reported while signed out`() = runTest {
        loggedIn = false
        val reporter = reporter()
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(60_000)
        reporter.onPlaybackStopped(positionMs = 60_000, playbackRate = 1f)

        coVerify(exactly = 0) { api.reportNowPlaying(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
    }

    @Test
    fun `replaying the same track after STATE_ENDED starts a fresh session and scrobbles`() = runTest {
        val reporter = reporter()
        val firstStart = clock.wall
        reporter.onTrackChanged("s1", durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(60_000)
        reporter.onPlaybackStopped(positionMs = 60_000, playbackRate = 1f)

        // User hits Play again on the ended single-track queue (no onMediaItemTransition).
        clock.advance(5_000)
        val secondStart = clock.wall
        reporter.onPlayingChanged(
            isPlaying = true,
            positionMs = 0,
            playbackRate = 1f,
            durationMs = 60_000,
            songId = "s1"
        )
        clock.advance(31_000)
        reporter.onTick(positionMs = 31_000, playbackRate = 1f, durationMs = 60_000)

        coVerify(exactly = 1) { api.scrobble("s1", true, firstStart) }
        coVerify(exactly = 1) { api.scrobble("s1", true, secondStart) }
        coVerify(atLeast = 2) { api.reportNowPlaying("s1", 0, NavidromePlaybackReporter.STATE_STARTING, 1f, true) }
    }
}
