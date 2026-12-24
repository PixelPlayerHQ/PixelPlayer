package com.pixel.player.data.musicbrainz

import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class MusicBrainzRepositoryTest {

    private val api = mockk<MusicBrainzApiService>(relaxed = true)
    private val repository = MusicBrainzRepository(
        api,
        mockk<MusicDao>(relaxed = true),
        mockk<UserPreferencesRepository>(relaxed = true)
    )

    @Test
    fun `a missing artist is not sent when the title names a guest`() = runTest {
        val song = Song.emptySong().copy(
            artist = "<unknown>",
            // The library sync credits the guest next to the missing artist.
            artists = listOf(ArtistRef(1L, "<unknown>", isPrimary = true), ArtistRef(2L, "Dido"))
        )

        repository.search(song.copy(title = "Eminem - Stan (feat. Dido)"))
        repository.search(song.copy(title = "Eminem feat. Dido - Stan"))

        coVerify(exactly = 2) { api.searchRecording("Eminem - Stan", null, any(), any()) }
    }
}
