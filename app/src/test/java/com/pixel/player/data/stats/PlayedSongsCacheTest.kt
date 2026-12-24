package com.pixel.player.data.stats

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class PlayedSongsCacheTest {

    private var playedIds = setOf("1", "deleted")
    private var library = listOf(song("1"), song("2"))
    private val version = MutableStateFlow(0)

    private val playbackStatsRepository = mockk<PlaybackStatsRepository> {
        coEvery { loadPlayedSongIds() } answers { playedIds }
    }
    private val musicRepository = mockk<MusicRepository> {
        every { libraryVersion } returns version
        coEvery { getSongsByIdsOnce(any()) } answers {
            val ids = firstArg<Collection<String>>()
            library.filter { it.id in ids }
        }
    }
    private val cache = PlayedSongsCache(playbackStatsRepository, musicRepository)

    @Test
    fun `a played song that was deleted does not make every call read the library again`() = runTest {
        repeat(3) { assertThat(cache.allSongs().map { it.id }).containsExactly("1") }

        coVerify(exactly = 1) { musicRepository.getSongsByIdsOnce(any()) }
    }

    @Test
    fun `an edited library and a newly played song are read again`() = runTest {
        cache.allSongs()

        library = listOf(song("1").copy(title = "Renamed"), song("2"))
        version.value++
        assertThat(cache.allSongs().single().title).isEqualTo("Renamed")

        playedIds = setOf("1", "2")
        assertThat(cache.allSongs().map { it.id }).containsExactly("1", "2")
    }

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id")
}
