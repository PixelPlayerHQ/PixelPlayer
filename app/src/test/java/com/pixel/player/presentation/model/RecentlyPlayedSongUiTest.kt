package com.pixel.player.presentation.model

import com.pixel.player.data.model.Song
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackHistoryEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecentlyPlayedSongUiTest {

    private val firstPlay = PlaybackHistoryEntry(songId = "a", timestamp = 10L)
    private val laterPlay = PlaybackHistoryEntry(songId = "b", timestamp = 20L)
    private val historyLoads = MutableStateFlow(0)

    @Test
    fun `plays made during a visit do not change the held history`() = runTest {
        val history = MutableStateFlow(listOf(firstPlay))
        val shown = mutableListOf<List<PlaybackHistoryEntry>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            history.heldWhileCollected(historyLoads).toList(shown)
        }

        history.value = listOf(laterPlay, firstPlay)

        assertEquals(listOf(listOf(firstPlay)), shown)
    }

    @Test
    fun `a history replaced during a visit takes the place of the held one`() = runTest {
        val history = MutableStateFlow(listOf(firstPlay))
        val shown = mutableListOf<List<PlaybackHistoryEntry>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            history.heldWhileCollected(historyLoads).toList(shown)
        }

        val movedPlay = firstPlay.copy(songId = "new-id-of-a")
        history.value = listOf(movedPlay)
        historyLoads.value++
        history.value = listOf(laterPlay, movedPlay)

        assertEquals(listOf(listOf(firstPlay), listOf(movedPlay)), shown)
    }

    @Test
    fun `a history that loads late or is cleared still comes through`() = runTest {
        val history = MutableStateFlow(emptyList<PlaybackHistoryEntry>())
        val shown = mutableListOf<List<PlaybackHistoryEntry>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            history.heldWhileCollected(historyLoads).toList(shown)
        }

        history.value = listOf(firstPlay)
        history.value = emptyList()
        historyLoads.value++

        val nothing = emptyList<PlaybackHistoryEntry>()
        assertEquals(listOf(nothing, listOf(firstPlay), nothing), shown)
    }

    @Test
    fun `recent songs come newest first, once each, without songs that left the library`() {
        val history = listOf(
            PlaybackHistoryEntry("a", 40L),
            PlaybackHistoryEntry("deleted", 30L),
            PlaybackHistoryEntry("b", 20L),
            PlaybackHistoryEntry("a", 10L)
        )

        val result = mapRecentlyPlayedSongs(history, songs = listOf(song("b"), song("a")))

        assertEquals(listOf("a", "b"), result.map { it.song.id })
        assertEquals(listOf(40L, 20L), result.map { it.lastPlayedTimestamp })
    }

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id", artist = "Artist $id")
}
