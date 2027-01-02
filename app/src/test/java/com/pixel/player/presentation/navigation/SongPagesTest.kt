package com.pixel.player.presentation.navigation

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SongPagesTest {

    private val musicRepository = mockk<MusicRepository>()
    private val youTubeLibrary = mockk<YouTubeLibrary>()
    private val isYouTubeOn = MutableStateFlow(true)
    private val pages = SongPages(
        musicRepository,
        { youTubeLibrary },
        mockk<YouTubeMusicPreferences> { every { enabled } returns isYouTubeOn }
    )

    private val linkedArtist = ArtistRef(ArtistIds.forName("Bonobo"), "Bonobo", isPrimary = true)
    private val unlinkedArtist = ArtistRef(ArtistIds.forName("Guest"), "Guest")
    private val streamed = Song.emptySong().copy(
        id = YouTubeIds.songId(VIDEO_ID).toString(),
        artist = "Bonobo, Guest",
        artistId = linkedArtist.id,
        artists = listOf(linkedArtist, unlinkedArtist),
        albumId = YouTubeIds.albumId(ALBUM_PAGE),
        contentUriString = YouTubeIds.songUri(VIDEO_ID)
    )
    private val track = YouTubeTrack(
        videoId = VIDEO_ID,
        title = "Kerala",
        artists = listOf(YouTubeArtistRef("Bonobo", ARTIST_PAGE), YouTubeArtistRef("Guest")),
        album = YouTubeAlbumRef("Migration", ALBUM_PAGE)
    )

    @BeforeEach
    fun setUp() {
        coEvery { musicRepository.getSongsByIdsOnce(listOf(streamed.id)) } returns listOf(streamed)
        every { musicRepository.getArtistById(any()) } returns flowOf(null)
        coEvery { youTubeLibrary.trackOf(any()) } returns track
    }

    @Test
    fun `a song that is only streamed leads to YouTube Music`() = runTest {
        assertThat(pages.albumOf(streamed)).isEqualTo(MusicPage.youTubeCollection(ALBUM_PAGE))
        assertThat(pages.artistOf(streamed)).isEqualTo(MusicPage.youTubeArtist(ARTIST_PAGE))
    }

    @Test
    fun `a saved song leads to its library album even when it was queued before`() = runTest {
        coEvery { musicRepository.getSongsByIdsOnce(listOf(streamed.id)) } returns
            listOf(streamed.copy(dateAdded = 1L, albumId = -77L))

        assertThat(pages.albumOf(streamed)).isEqualTo(MusicPage.libraryAlbum(-77L))
    }

    @Test
    fun `an artist with songs in the library opens there`() = runTest {
        every { musicRepository.getArtistById(linkedArtist.id) } returns
            flowOf(Artist(linkedArtist.id, "Bonobo", songCount = 3))

        assertThat(pages.artistOf(streamed)).isEqualTo(MusicPage.libraryArtist(linkedArtist.id))
    }

    @Test
    fun `an artist without a page anywhere is not offered`() = runTest {
        // The library keeps the row for the artist's picture.
        every { musicRepository.getArtistById(unlinkedArtist.id) } returns
            flowOf(Artist(unlinkedArtist.id, "Guest", songCount = 0))

        assertThat(pages.artistOf(streamed, unlinkedArtist.id)).isNull()
        assertThat(pages.artistsOf(streamed).map { it.id }).containsExactly(linkedArtist.id)
    }

    @Test
    fun `nothing leads to YouTube Music while it is off`() = runTest {
        isYouTubeOn.value = false

        assertThat(pages.albumOf(streamed)).isNull()
        assertThat(pages.artistOf(streamed)).isNull()
        assertThat(pages.pageOf(PlaybackQueueSource.YouTubeCollection(ALBUM_PAGE), streamed)).isNull()
    }

    @Test
    fun `a queue recognised by its songs leads where they lead`() = runTest {
        val album = PlaybackQueueSource.Album(streamed.albumId, songIdHint = streamed.id)
        val artist = PlaybackQueueSource.Artist(linkedArtist.id)

        assertThat(pages.pageOf(album, streamed)).isEqualTo(MusicPage.youTubeCollection(ALBUM_PAGE))
        assertThat(pages.pageOf(artist, streamed)).isEqualTo(MusicPage.youTubeArtist(ARTIST_PAGE))
    }

    @Test
    fun `local and server songs lead to the library`() = runTest {
        val server = Song.emptySong().copy(id = "-5", albumId = -42L, artistId = 9L, contentUriString = "navidrome://a")

        assertThat(pages.albumOf(server)).isEqualTo(MusicPage.libraryAlbum(-42L))
        assertThat(pages.artistOf(server)).isEqualTo(MusicPage.libraryArtist(9L))
    }

    private companion object {
        const val VIDEO_ID = "S0Q4gqBUs7c"
        const val ALBUM_PAGE = "MPREb_album"
        const val ARTIST_PAGE = "UCartist"
    }
}
