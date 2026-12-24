package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackEvent
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.pixel.player.data.stats.PlayedSongsCache
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.di.DispatcherProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    // Loads run on the test scheduler: one still running on a real pool when a test ends would
    // resume through Dispatchers.Main after it is reset and fail a later test.
    private val dispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    /**
     * Builds summaries with the real aggregation code. Its history file is not used: AtomicFile is
     * a no-op stub in JVM tests, so the "recorded" plays live in [events] instead.
     */
    private val summaryBuilder = PlaybackStatsRepository(
        mockk(relaxed = true) {
            every { filesDir } returns createTempDirectory("stats-view-model-test-").toFile()
            every {
                getString(R.string.presentation_batch_g_stats_week_label, *anyVararg())
            } returns "Week"
        }
    )

    @Volatile
    private var events: List<PlaybackEvent> = emptyList()

    @Volatile
    private var loadGate: CompletableDeferred<Unit>? = null

    /** Holds back the summary of a single range. */
    @Volatile
    private var rangeGates: Map<StatsTimeRange, CompletableDeferred<Unit>> = emptyMap()

    @Volatile
    private var loadDelayMs = 0L

    @Volatile
    private var loadFailure: Exception? = null

    private val refreshVersion = MutableStateFlow(0L)

    private val playbackStatsRepository = mockk<PlaybackStatsRepository> {
        every { refreshFlow } returns refreshVersion
        every { requestRefresh() } answers { refreshVersion.update { it + 1 } }
        coEvery { loadPlayedSongIds() } answers { events.mapTo(HashSet()) { it.songId } }
        coEvery { loadSummary(any(), any(), any()) } coAnswers {
            loadGate?.await()
            rangeGates[firstArg<StatsTimeRange>()]?.await()
            if (loadDelayMs > 0L) delay(loadDelayMs)
            loadFailure?.let { throw it }
            summaryBuilder.buildSummaryFromEvents(
                range = firstArg(),
                songs = secondArg(),
                nowMillis = thirdArg(),
                allEvents = events
            )
        }
    }

    @Volatile
    private var library: List<Song> = listOf(song("s1"), song("s2"))

    private val libraryVersion = MutableStateFlow(0)

    private val musicRepository = mockk<MusicRepository>(relaxed = true) {
        every { libraryVersion } returns this@StatsViewModelTest.libraryVersion
        coEvery { getSongsByIdsOnce(any()) } answers {
            val ids = firstArg<Collection<String>>().toSet()
            library.filter { it.id in ids }
        }
    }

    private val artistImageRepository = mockk<ArtistImageRepository>(relaxed = true)

    @Test
    fun `home and stats read the played songs only once between them`() = runTest {
        events = listOf(playThisWeek("s1"))
        val libraryGate = CompletableDeferred<Unit>()
        coEvery { musicRepository.getSongsByIdsOnce(any()) } coAnswers {
            libraryGate.await()
            listOf(song("s1"))
        }
        val viewModel = createViewModel()

        val stats = async { viewModel.uiState.first { it.summary != null } }
        val home = async { viewModel.homeOverviewState.first { it != HomeStatsOverviewState.Loading } }
        runCurrent()
        libraryGate.complete(Unit)

        assertThat(stats.await().summary?.totalPlayCount).isEqualTo(1)
        assertThat(home.await()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
        coVerify(exactly = 1) { musicRepository.getSongsByIdsOnce(any()) }
    }

    @Test
    fun `a summary that finishes late never replaces the selected range`() = runTest {
        events = listOf(playThisWeek("s1"))
        val yearGate = CompletableDeferred<Unit>()
        rangeGates = mapOf(StatsTimeRange.YEAR to yearGate)
        val viewModel = createViewModel()

        viewModel.uiState.test {
            assertThat(awaitLoaded().summary?.range).isEqualTo(StatsTimeRange.WEEK)

            viewModel.onRangeSelected(StatsTimeRange.YEAR)
            // The week stays up meanwhile, and still says that it is the week.
            val loadingYear = awaitItem()
            assertThat(loadingYear.selectedRange).isEqualTo(StatsTimeRange.YEAR)
            assertThat(loadingYear.isLoading).isTrue()
            assertThat(loadingYear.summary?.range).isEqualTo(StatsTimeRange.WEEK)

            viewModel.onRangeSelected(StatsTimeRange.MONTH)
            val month = awaitLoaded()
            assertThat(month.selectedRange).isEqualTo(StatsTimeRange.MONTH)
            assertThat(month.summary?.range).isEqualTo(StatsTimeRange.MONTH)

            yearGate.complete(Unit)
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `stats open on the range they were asked for and on the week otherwise`() = runTest {
        assertThat(createViewModel(range = "YEAR").uiState.first { !it.isLoading }.summary?.range)
            .isEqualTo(StatsTimeRange.YEAR)
        assertThat(createViewModel(range = "DECADE").uiState.first { !it.isLoading }.summary?.range)
            .isEqualTo(StatsTimeRange.WEEK)
    }

    @Test
    fun `an empty range knows whether anything was played outside it`() = runTest {
        val withoutHistory = createViewModel().uiState.first { !it.isLoading }
        assertThat(withoutHistory.hasListeningHistory).isFalse()

        val longAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(400)
        events = listOf(play("s1", startMillis = longAgo, durationMs = 60_000L))
        val withOldPlays = createViewModel().uiState.first { !it.isLoading }
        assertThat(withOldPlays.summary?.hasListeningActivity()).isFalse()
        assertThat(withOldPlays.hasListeningHistory).isTrue()
    }

    @Test
    fun `a new day reloads the home overview without a new play`() = runTest {
        events = listOf(playThisWeek("s1"))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)

            // Stands for the week that ended at midnight taking its plays with it.
            events = emptyList()
            viewModel.clock = Clock.fixed(Instant.now().plusSeconds(TimeUnit.DAYS.toSeconds(1)), ZoneId.systemDefault())

            assertThat(awaitItem()).isEqualTo(HomeStatsOverviewState.Empty)
        }
    }

    @Test
    fun `an edited song is shown without a new play`() = runTest {
        events = listOf(playThisWeek("s1"))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult().topSongTitle()).isEqualTo("Song s1")

            library = listOf(song("s1").copy(title = "Renamed"))
            libraryVersion.update { it + 1 }

            assertThat(awaitItem().topSongTitle()).isEqualTo("Renamed")
        }
    }

    @Test
    fun `summaries read only the played songs, not the whole library`() = runTest {
        events = listOf(playThisWeek("s1"))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
        }

        coVerify(exactly = 0) { musicRepository.getAllSongsOnce() }
        coVerify { musicRepository.getSongsByIdsOnce(setOf("s1")) }
        coVerify(exactly = 0) { musicRepository.getSongsByIdsOnce(match { "s2" in it }) }
    }

    @Test
    fun `each genre of a multi-genre song opens as a library genre`() = runTest {
        // Stats only list genres of played songs.
        events = listOf(playThisWeek("s1"))
        library = listOf(song("s1").copy(genre = "Alternative; Indie Rock"))
        val viewModel = createViewModel()

        assertThat(viewModel.isLibraryGenre("Indie Rock")).isTrue()
        assertThat(viewModel.isLibraryGenre("alternative")).isTrue()
        assertThat(viewModel.isLibraryGenre("Alternative Rock")).isFalse()
        assertThat(viewModel.isLibraryGenre("Unknown Genre")).isFalse()
    }

    @Test
    fun `home overview is Empty instead of hidden when there is no listening history`() = runTest {
        loadGate = CompletableDeferred()
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitItem()).isEqualTo(HomeStatsOverviewState.Loading)
            loadGate?.complete(Unit)
            assertThat(awaitItem()).isEqualTo(HomeStatsOverviewState.Empty)
        }
    }

    @Test
    fun `home overview is Ready for the week after a play is recorded`() = runTest {
        events = listOf(playThisWeek("s1"))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            val state = awaitFirstResult()

            assertThat(state).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
            val summary = (state as HomeStatsOverviewState.Ready).summary
            assertThat(summary.range).isEqualTo(StatsTimeRange.WEEK)
            assertThat(summary.totalPlayCount).isEqualTo(1)
        }
    }

    @Test
    fun `home overview falls back to all time when only old plays exist`() = runTest {
        val longAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(400)
        events = listOf(play("s1", startMillis = longAgo, durationMs = 60_000L))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            val state = awaitFirstResult()

            assertThat(state).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
            assertThat((state as HomeStatsOverviewState.Ready).summary.range)
                .isEqualTo(StatsTimeRange.ALL)
        }
    }

    @Test
    fun `home overview switches from Empty to Ready when the repository records a play`() = runTest {
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult()).isEqualTo(HomeStatsOverviewState.Empty)

            // What recordPlayback does once the play is persisted.
            events = listOf(playThisWeek("s1"))
            playbackStatsRepository.requestRefresh()

            val state = awaitItem()
            assertThat(state).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
            assertThat((state as HomeStatsOverviewState.Ready).summary.totalPlayCount).isEqualTo(1)
        }
    }

    @Test
    fun `home overview is Empty when loading songs fails`() = runTest {
        events = listOf(playThisWeek("s1"))
        coEvery { musicRepository.getSongsByIdsOnce(any()) } throws IllegalStateException("library unavailable")
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult()).isEqualTo(HomeStatsOverviewState.Empty)
        }
    }

    @Test
    fun `a superseded refresh does not publish Empty before the newer result`() = runTest {
        events = listOf(playThisWeek("s1"))
        loadGate = CompletableDeferred()
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitItem()).isEqualTo(HomeStatsOverviewState.Loading)

            // Replaces the initial load while it is still running.
            playbackStatsRepository.requestRefresh()
            loadGate?.complete(Unit)

            assertThat(awaitItem()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
        }
    }

    @Test
    fun `back to back refreshes settle on the newest summary without passing through Empty`() = runTest {
        events = listOf(playThisWeek("s1"))
        val viewModel = createViewModel()

        viewModel.homeOverviewState.test {
            assertThat(awaitFirstResult()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)

            events = listOf(playThisWeek("s1"), playThisWeek("s2", endsAgoMs = 120_000L))
            // Slow loads guarantee the first two refreshes are cancelled while in flight.
            loadDelayMs = 200L
            repeat(3) { playbackStatsRepository.requestRefresh() }

            do {
                val state = awaitItem()
                assertThat(state).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
            } while ((state as HomeStatsOverviewState.Ready).summary.totalPlayCount != 2)
        }
    }

    @Test
    fun `a failed refresh keeps the last Ready summary`() = runTest {
        events = listOf(playThisWeek("s1"))
        val failure = IllegalStateException("history unreadable")
        val failureLogged = CompletableDeferred<Unit>()
        val tree = object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                // Coroutine stack-trace recovery may hand over a copy that wraps the original.
                if (generateSequence(t) { it.cause }.any { it === failure }) {
                    failureLogged.complete(Unit)
                }
            }
        }
        Timber.plant(tree)
        try {
            val viewModel = createViewModel()

            viewModel.homeOverviewState.test {
                assertThat(awaitFirstResult()).isInstanceOf(HomeStatsOverviewState.Ready::class.java)

                loadFailure = failure
                playbackStatsRepository.requestRefresh()
                failureLogged.await()

                loadFailure = null
                events = listOf(playThisWeek("s1"), playThisWeek("s2", endsAgoMs = 120_000L))
                playbackStatsRepository.requestRefresh()

                // The next state is the new summary, not an Empty left behind by the failure.
                val state = awaitItem()
                assertThat(state).isInstanceOf(HomeStatsOverviewState.Ready::class.java)
                assertThat((state as HomeStatsOverviewState.Ready).summary.totalPlayCount)
                    .isEqualTo(2)
            }
        } finally {
            Timber.uproot(tree)
        }
    }

    @Test
    fun `firstSummaryWithActivity returns the first active range and stops loading after it`() = runTest {
        val loaded = mutableListOf<StatsTimeRange>()

        val result = firstSummaryWithActivity(HomeRanges) { range ->
            loaded += range
            if (range == StatsTimeRange.MONTH) activeSummary(range) else emptySummary(range)
        }

        assertThat(result?.range).isEqualTo(StatsTimeRange.MONTH)
        assertThat(loaded).containsExactly(StatsTimeRange.WEEK, StatsTimeRange.MONTH).inOrder()
    }

    @Test
    fun `firstSummaryWithActivity returns null when no range has activity`() = runTest {
        val loaded = mutableListOf<StatsTimeRange>()

        val result = firstSummaryWithActivity(HomeRanges) { range ->
            loaded += range
            emptySummary(range)
        }

        assertThat(result).isNull()
        assertThat(loaded).containsExactlyElementsIn(HomeRanges).inOrder()
    }

    private fun createViewModel(range: String? = null) = StatsViewModel(
        savedStateHandle = SavedStateHandle(mapOf(StatsViewModel.RANGE_ARG to range)),
        playbackStatsRepository = playbackStatsRepository,
        playedSongsCache = PlayedSongsCache(playbackStatsRepository, musicRepository),
        musicRepository = musicRepository,
        artistImageRepository = artistImageRepository,
        dispatchers = dispatchers
    )

    private suspend fun ReceiveTurbine<StatsViewModel.StatsUiState>.awaitLoaded(): StatsViewModel.StatsUiState {
        var state = awaitItem()
        while (state.isLoading || state.isRefreshing) state = awaitItem()
        return state
    }

    private fun HomeStatsOverviewState.topSongTitle(): String? =
        (this as HomeStatsOverviewState.Ready).summary.topSongs.single().title

    /** Skips the initial Loading state when the first load has not finished yet. */
    private suspend fun ReceiveTurbine<HomeStatsOverviewState>.awaitFirstResult(): HomeStatsOverviewState {
        val first = awaitItem()
        return if (first == HomeStatsOverviewState.Loading) awaitItem() else first
    }

    private fun emptySummary(range: StatsTimeRange): PlaybackStatsSummary =
        summaryBuilder.buildSummaryFromEvents(
            range = range,
            songs = listOf(song("s1")),
            nowMillis = System.currentTimeMillis(),
            allEvents = emptyList()
        )

    private fun activeSummary(range: StatsTimeRange): PlaybackStatsSummary =
        summaryBuilder.buildSummaryFromEvents(
            range = range,
            songs = listOf(song("s1")),
            nowMillis = System.currentTimeMillis(),
            allEvents = listOf(playThisWeek("s1"))
        )

    /** A one-minute play that ends [endsAgoMs] before now, clipped to the current week. */
    private fun playThisWeek(songId: String, endsAgoMs: Long = 0L): PlaybackEvent {
        val now = System.currentTimeMillis()
        val weekStart = Instant.ofEpochMilli(now)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val end = (now - endsAgoMs).coerceAtLeast(weekStart + 2L)
        val start = (end - 60_000L).coerceAtLeast(weekStart + 1L)
        return play(songId, startMillis = start, durationMs = end - start)
    }

    private fun play(songId: String, startMillis: Long, durationMs: Long) = PlaybackEvent(
        songId = songId,
        timestamp = startMillis + durationMs,
        durationMs = durationMs,
        startTimestamp = startMillis,
        endTimestamp = startMillis + durationMs
    )

    private fun song(songId: String): Song = Song(
        id = songId,
        title = "Song $songId",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "/music/$songId.mp3",
        contentUriString = "content://media/external/audio/media/$songId",
        albumArtUriString = null,
        duration = 5 * 60 * 1000L,
        genre = null,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )

    private companion object {
        val HomeRanges = listOf(
            StatsTimeRange.WEEK,
            StatsTimeRange.MONTH,
            StatsTimeRange.YEAR,
            StatsTimeRange.ALL
        )
    }
}
