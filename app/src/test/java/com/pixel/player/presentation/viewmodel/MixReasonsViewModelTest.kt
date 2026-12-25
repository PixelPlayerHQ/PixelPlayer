package com.pixel.player.presentation.viewmodel

import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class MixReasonsViewModelTest {

    private val holder = mockk<DailyMixStateHolder> { every { dailyMixReasons } returns emptyMap() }
    private val dailyMixManager = mockk<DailyMixManager>()
    private val musicRepository = mockk<MusicRepository>()
    private val viewModel = MixReasonsViewModel(holder, dailyMixManager, musicRepository)

    @Test
    fun `the song is shown at once and its habits follow`() = runTest {
        coEvery { dailyMixManager.getAllEngagementStats() } returns mapOf(
            "played" to SongEngagementStats(playCount = 12),
            "opened" to SongEngagementStats(playCount = 0),
        )
        coEvery { musicRepository.getSongsByIdsOnce(setOf("played")) } returns listOf(song("played"))
        coEvery { musicRepository.getFavoriteSongIdsOnce() } returns setOf("1")

        viewModel.explainDailyMixSong(song("1"))
        assertEquals(ExplainedSong(song("1"), reasons = null), viewModel.explained.value)

        assertEquals(
            listOf(MixReason.Liked, MixReason.FrequentArtist("Queen"), MixReason.NotPlayedYet),
            viewModel.explained.first { it?.reasons != null }?.reasons,
        )
    }

    @Test
    fun `a failed read ends loading without reasons`() = runTest {
        coEvery { dailyMixManager.getAllEngagementStats() } throws IllegalStateException("database closed")

        viewModel.explainDailyMixSong(song("1"))

        assertEquals(emptyList<MixReason>(), viewModel.explained.first { it?.reasons != null }?.reasons)
    }

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id", artist = "Queen")
}
