package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackHistoryEntry
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.di.DispatcherProvider
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class RecentlyPlayedViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    private val dispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    /** Latest play per song, newest first, as the repository returns them for all time. */
    private val lastPlays = MutableStateFlow<List<PlaybackHistoryEntry>>(emptyList())

    private val playbackStatsRepository = mockk<PlaybackStatsRepository> {
        every { observeLastPlays(any()) } answers {
            val since = firstArg<Long?>() ?: 0L
            lastPlays.map { plays -> plays.filter { it.timestamp >= since } }
        }
    }

    private val musicRepository = mockk<MusicRepository> {
        every { getSongsByIds(any()) } answers {
            flowOf(firstArg<List<String>>().map { Song.emptySong().copy(id = it) })
        }
    }

    private fun viewModel() =
        RecentlyPlayedViewModel(SavedStateHandle(), playbackStatsRepository, musicRepository, dispatchers)

    @Test
    fun `all time lists every played song with its last play, newest first`() = runTest {
        val now = System.currentTimeMillis()
        lastPlays.value = (0 until 700).map { PlaybackHistoryEntry("$it", now - TimeUnit.HOURS.toMillis(it.toLong())) }
        val viewModel = viewModel()
        viewModel.selectRange(StatsTimeRange.ALL)

        val state = viewModel.uiState.filterNotNull().first()

        assertThat(state.range).isEqualTo(StatsTimeRange.ALL)
        assertThat(state.songs.map { it.id }).containsExactlyElementsIn((0 until 700).map { "$it" }).inOrder()
        assertThat(state.groups.flatMap { it.songs }.map { it.song.id })
            .containsExactlyElementsIn(state.songs.map { it.id })
            .inOrder()
        // By day, so far fewer headers than songs.
        assertThat(state.groups.map { it.start.toLocalDate() }).containsNoDuplicates()
    }
}
