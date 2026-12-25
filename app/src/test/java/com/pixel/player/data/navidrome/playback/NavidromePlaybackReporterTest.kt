package com.pixel.player.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.NavidromeAccountKey
import com.pixel.player.data.navidrome.NavidromeAccountPresence
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.NavidromeSongRef
import com.pixel.player.data.navidrome.accountsLoader
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.SubsonicException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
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
    private fun api() = mockk<NavidromeApiService> {
        every { cachedCapabilities } returns null
        every { isEndpointMissing(any()) } returns false
        coEvery { reportNowPlaying(any(), any(), any(), any(), any()) } returns Result.success(Unit)
        coEvery { scrobble(any(), any(), any()) } returns Result.success(Unit)
    }
    private val api = api()
    private val otherApi = api()

    private fun repository(accountId: String, key: String, api: NavidromeApiService) = mockk<NavidromeRepository> {
        every { isLoggedIn } answers { loggedIn }
        every { this@mockk.accountId } returns accountId
        every { accountKey } returns NavidromeAccountKey(key)
        every { this@mockk.api } returns api
    }
    private val repository = repository(ACCOUNT, "https://music.example|alice", api)
    private val otherRepository = repository(OTHER_ACCOUNT, "https://other.example|bob", otherApi)
    private val accounts = mockk<NavidromeAccounts> {
        val byId = mapOf(ACCOUNT to repository, OTHER_ACCOUNT to otherRepository)
        every { this@mockk.get(any<String>()) } answers { byId[firstArg<String>()] }
        every { forSong(any()) } answers { byId[firstArg<NavidromeSongRef>().accountId]?.takeIf { loggedIn } }
        every { enabledRepositories } returns MutableStateFlow(listOf(repository, otherRepository))
    }

    private fun song(id: String, accountId: String = ACCOUNT) = NavidromeSongRef(accountId, id)
    private val queue = mockk<NavidromeScrobbleQueue>(relaxed = true) {
        coEvery { hasPending(any()) } returns false
    }

    private fun TestScope.reporter() = reporter(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    /** A reporter whose accounts only open once the test lets background work run. */
    private fun TestScope.reporterWithClosedAccounts() = reporter(CoroutineScope(StandardTestDispatcher(testScheduler)))

    private fun reporter(scope: CoroutineScope) =
        NavidromePlaybackReporter(accountsLoader(scope) { accounts }, queue, clock, scope)

    @Test
    fun `plays that start before the accounts are open count with their own start times`() = runTest {
        val reporter = reporterWithClosedAccounts()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        assertThat(reporter.nextTickDelayMs()).isEqualTo(1_000)
        clock.advance(31_000)
        val nextStartedAt = clock.wall
        reporter.onTrackChanged(song("s2", OTHER_ACCOUNT), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(10_000)

        advanceUntilIdle()
        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
        coVerify(exactly = 0) { otherApi.scrobble(any(), any(), any()) }

        // The seconds heard while the accounts were opening count too.
        clock.advance(20_000)
        reporter.onTick(positionMs = 30_000, playbackRate = 1f)
        advanceUntilIdle()
        coVerify(exactly = 1) { otherApi.scrobble("s2", true, nextStartedAt) }
    }

    @Test
    fun `a play that also stops before the accounts are open is submitted and cleared from now playing`() = runTest {
        val reporter = reporterWithClosedAccounts()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        reporter.onPlaybackStopped(positionMs = 31_000, playbackRate = 1f)

        advanceUntilIdle()

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
        coVerify(exactly = 1) { api.reportNowPlaying("s1", 31_000, NavidromePlaybackReporter.STATE_STOPPED, 1f, true) }
    }

    @Test
    fun `playing local songs without an account leaves the accounts closed`(@TempDir tempDir: File) = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val presence = NavidromeAccountPresence { File(tempDir, "has_accounts") }.apply { update(false) }
        var opened = false
        val loader = accountsLoader(scope, presence) {
            opened = true
            accounts
        }
        val reporter = NavidromePlaybackReporter(loader, queue, clock, scope)

        reporter.onTrackChanged(null, durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        reporter.onPlayingChanged(isPlaying = true, positionMs = 0, playbackRate = 1f)
        reporter.onPlaybackStopped(positionMs = 60_000, playbackRate = 1f)

        assertThat(opened).isFalse()
    }

    @Test
    fun `a play counts once half the track was listened to`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        clock.advance(29_000)
        reporter.onTick(positionMs = 29_000, playbackRate = 1f)
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
        assertThat(reporter.nextTickDelayMs()).isEqualTo(1_000)

        clock.advance(1_000)
        reporter.onTick(positionMs = 30_000, playbackRate = 1f)
        clock.advance(20_000)
        reporter.onTick(positionMs = 50_000, playbackRate = 1f)
        reporter.onTrackChanged(song("s2"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
    }

    @Test
    fun `a manual skip after the threshold still counts the play`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 600_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        // Four minutes cap the threshold of a ten-minute track; no tick ran in between.
        clock.advance(241_000)
        reporter.onTrackChanged(song("s2"), durationMs = 200_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
        coVerify(exactly = 0) { api.scrobble("s2", any(), any()) }
    }

    @Test
    fun `paused time and early skips don't count`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(20_000)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 20_000, playbackRate = 1f)
        clock.advance(600_000)
        reporter.onPlayingChanged(isPlaying = true, positionMs = 20_000, playbackRate = 1f)
        clock.advance(5_000)
        reporter.onPlaybackStopped(positionMs = 25_000, playbackRate = 1f)

        coVerify(exactly = 0) { api.scrobble(any(), true, any()) }
    }

    @Test
    fun `the turns of an A-B loop are not reported but the time listened counts`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        fun loopTurn() {
            clock.advance(10_000)
            reporter.onPlayingChanged(isPlaying = false, positionMs = 0, playbackRate = 1f, reportState = false)
            // Buffering at A again is not listening.
            clock.advance(5_000)
            reporter.onPlayingChanged(isPlaying = true, positionMs = 0, playbackRate = 1f, reportState = false)
        }

        repeat(2) { loopTurn() }
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
        loopTurn()

        coVerify(exactly = 1) { api.scrobble("s1", true, startedAt) }
        // Only the start of the song.
        coVerify(exactly = 1) { api.reportNowPlaying(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a pause is reported once although the player tells about it twice`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        // Hidden: an A-B loop jumped back and is buffering when the pause comes.
        reporter.onPlayingChanged(isPlaying = false, positionMs = 20_000, playbackRate = 1f, reportState = false)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 21_000, playbackRate = 1f)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 22_000, playbackRate = 1f)
        coVerify(exactly = 1) { api.reportNowPlaying("s1", any(), NavidromePlaybackReporter.STATE_PAUSED, any(), any()) }

        reporter.onPlayingChanged(isPlaying = true, positionMs = 22_000, playbackRate = 1f)
        reporter.onPlayingChanged(isPlaying = false, positionMs = 30_000, playbackRate = 1f)
        coVerify(exactly = 2) { api.reportNowPlaying("s1", any(), NavidromePlaybackReporter.STATE_PAUSED, any(), any()) }
    }

    @Test
    fun `now playing reports never count plays themselves`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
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
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        reporter.onTrackChanged(null, durationMs = 0, positionMs = 0, isPlaying = false, playbackRate = 1f)

        coVerify { queue.enqueue("https://music.example|alice", PendingScrobble("s1", startedAt)) }
    }

    @Test
    fun `refused plays are not queued`() = runTest {
        coEvery { api.scrobble(any(), any(), any()) } returns Result.failure(HttpStatusException(404))
        val reporter = reporter()
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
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
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(60_000)
        reporter.onPlaybackStopped(positionMs = 60_000, playbackRate = 1f)

        coVerify(exactly = 0) { api.reportNowPlaying(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
    }

    @Test
    fun `plays go to the server of the song's account`() = runTest {
        val reporter = reporter()
        val startedAt = clock.wall
        reporter.onTrackChanged(song("s1", OTHER_ACCOUNT), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        reporter.onTrackChanged(song("s2"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)

        coVerify(exactly = 1) { otherApi.scrobble("s1", true, startedAt) }
        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
        coVerify { api.reportNowPlaying("s2", any(), any(), any(), ignoreScrobble = true) }
        coVerify(exactly = 0) { otherApi.reportNowPlaying("s2", any(), any(), any(), any()) }
    }

    @Test
    fun `scrobbles for a permanently removed account are dropped instead of enqueued`() = runTest {
        val reporter = reporter()
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
        clock.advance(31_000)
        // Simulate account removal before the track finishes.
        every { accounts.get(ACCOUNT) } returns null
        reporter.onPlaybackStopped(positionMs = 31_000, playbackRate = 1f)

        coVerify(exactly = 0) { api.scrobble(any(), any(), any()) }
        coVerify(exactly = 0) { queue.enqueue(any(), any()) }
    }

    @Test
    fun `replaying the same track after STATE_ENDED starts a fresh session and scrobbles`() = runTest {
        val reporter = reporter()
        val firstStart = clock.wall
        reporter.onTrackChanged(song("s1"), durationMs = 60_000, positionMs = 0, isPlaying = true, playbackRate = 1f)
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
            song = song("s1")
        )
        clock.advance(31_000)
        reporter.onTick(positionMs = 31_000, playbackRate = 1f, durationMs = 60_000)

        coVerify(exactly = 1) { api.scrobble("s1", true, firstStart) }
        coVerify(exactly = 1) { api.scrobble("s1", true, secondStart) }
        coVerify(atLeast = 2) { api.reportNowPlaying("s1", 0, NavidromePlaybackReporter.STATE_STARTING, 1f, true) }
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
        const val OTHER_ACCOUNT = "fedcba9876543210"
    }
}
