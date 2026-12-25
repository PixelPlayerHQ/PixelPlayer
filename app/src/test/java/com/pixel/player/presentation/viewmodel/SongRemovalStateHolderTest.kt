package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class SongRemovalStateHolderTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)
    private val playlists = mockk<PlaylistPreferencesRepository>(relaxed = true)
    private val holder = SongRemovalStateHolder(
        musicRepository = musicRepository,
        playlistPreferencesRepository = playlists,
        libraryStateHolder = mockk(relaxed = true)
    )

    private fun song(id: String) = Song.emptySong().copy(id = id)

    @Test
    fun `songs from outside the library leave the playlists without a library delete`() = runTest {
        holder.removeSongsFromLibrary(listOf(song("radio:abc"), song("7"), song("external:content://files/1")))

        coVerify(exactly = 1) { musicRepository.deleteSongs(listOf(7L)) }
        coVerify { playlists.removeSongsFromAllPlaylists(setOf("radio:abc", "7", "external:content://files/1")) }
    }

    @Test
    fun `many songs are deleted in one write`() = runTest {
        holder.removeSongsFromLibrary((1..500).map { song("$it") })

        coVerify(exactly = 1) { musicRepository.deleteSongs(any()) }
        coVerify { musicRepository.deleteSongs((1L..500L).toList()) }
    }
}
