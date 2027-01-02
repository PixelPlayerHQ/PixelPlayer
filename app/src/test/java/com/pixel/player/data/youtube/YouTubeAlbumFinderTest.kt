package com.pixel.player.data.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class YouTubeAlbumFinderTest {

    private val catalog = mockk<YouTubeMusicCatalog>()
    private val library = mockk<YouTubeLibrary> { coEvery { albumPageOf(any()) } returns null }
    private val finder = YouTubeAlbumFinder({ catalog }, { library })
    private val found = mutableListOf<YouTubeAlbum>()

    private fun album(title: String, artist: String = "Artist", albumArtist: String? = null) =
        Album.empty().copy(id = 1L, title = title, artist = artist, albumArtist = albumArtist)

    private fun file(title: String, artist: String = "Artist", trackNumber: Int = 0) = Song.emptySong().copy(
        id = "${title.hashCode().toLong() and 0xFFFFFFL or 1L}",
        title = title,
        artist = artist,
        duration = 200_000,
        contentUriString = "content://media/external/audio/media/1",
        trackNumber = trackNumber
    )

    /** An album of YouTube Music that the search answers with. */
    private fun onYouTube(
        browseId: String,
        title: String,
        tracks: List<String>,
        artist: String = "Artist",
        laterTracks: List<String> = emptyList()
    ) {
        val header = YouTubeAlbum(browseId, title, listOf(YouTubeArtistRef(artist)))
        found += header
        coEvery { catalog.search(any(), YouTubeSearchFilter.ALBUMS) } returns YouTubeSearchPage(items = found)
        fun tracksOf(titles: List<String>) = titles.map {
            YouTubeTrack(videoId = "$browseId$it", title = it, artists = listOf(YouTubeArtistRef(artist)), durationMs = 200_000)
        }
        coEvery { catalog.collection(browseId) } returns
            YouTubeCollectionPage(header, tracks = tracksOf(tracks), continuation = browseId.takeIf { laterTracks.isNotEmpty() })
        coEvery { catalog.collectionMore(browseId) } returns YouTubeTrackPage(tracksOf(laterTracks))
    }

    @Test
    fun `the album with the most of the user's songs wins over the single, and the same edition over any other`() = runTest {
        onYouTube("single", "Currents", listOf("One"))
        onYouTube("standard", "Currents (Remastered)", listOf("One", "Two", "Three", "Four"))
        onYouTube("deluxe", "Currents (Deluxe)", listOf("One", "Two", "Three", "Four", "Bonus"))

        assertThat(finder.find(album("Currents"), listOf(file("One"), file("Two")))).isEqualTo("standard")
        // Songs of the deluxe one would not stand in this album.
        assertThat(finder.find(album("Currents"), listOf(file("One"), file("Two"), file("Bonus")))).isEqualTo("standard")
        assertThat(finder.find(album("Currents (Deluxe Edition)"), listOf(file("One"), file("Two")))).isEqualTo("deluxe")
    }

    @Test
    fun `another edition is opened when the own one isn't there`() = runTest {
        onYouTube("deluxe", "Currents (Deluxe)", listOf("One", "Two"))
        onYouTube("expanded", "Currents (Expanded)", listOf("One"))

        assertThat(finder.find(album("Currents"), listOf(file("One"), file("Two")))).isEqualTo("deluxe")
    }

    @Test
    fun `a song on a later page of the album counts as well`() = runTest {
        onYouTube("long", "Currents", listOf("Another"), laterTracks = listOf("One"))

        assertThat(finder.find(album("Currents"), listOf(file("One")))).isEqualTo("long")
    }

    @Test
    fun `of two as good ones the length of the album decides`() = runTest {
        onYouTube("long", "Hello", listOf("Hello", "Two", "Three", "Four", "Five", "Six"))
        onYouTube("single", "Hello", listOf("Hello"))

        assertThat(finder.find(album("Hello"), listOf(file("Hello")))).isEqualTo("single")
        assertThat(finder.find(album("Hello"), listOf(file("Hello", trackNumber = 5)))).isEqualTo("long")
    }

    @Test
    fun `an album without any of the user's songs is not it`() = runTest {
        onYouTube("namesake", "Currents", listOf("Another", "Song"))

        assertThat(finder.find(album("Currents"), listOf(file("One")))).isNull()
    }

    @Test
    fun `albums of other names and artists aren't even loaded`() = runTest {
        onYouTube("other", "Currents II", listOf("One"))
        onYouTube("cover", "Currents", listOf("One"), artist = "Tribute Band")

        assertThat(finder.find(album("Currents"), listOf(file("One")))).isNull()
        coVerify(exactly = 0) { catalog.collection(any()) }
    }

    @Test
    fun `one common artist is enough, and a compilation can be by anyone`() = runTest {
        onYouTube("shared", "Watch the Throne", listOf("Otis"), artist = "JAY-Z")
        val otis = file("Otis", artist = "JAY-Z & Kanye West")
        assertThat(finder.find(album("Watch the Throne", "JAY-Z & Kanye West"), listOf(otis))).isEqualTo("shared")

        found.clear()
        onYouTube("compilation", "Trainspotting", listOf("Lust for Life"), artist = "Iggy Pop")
        val song = file("Lust for Life", artist = "Iggy Pop")
        assertThat(finder.find(album("Trainspotting", "Various Artists"), listOf(song))).isEqualTo("compilation")
    }

    @Test
    fun `the page of a song that was saved from it is known without asking`() = runTest {
        val saved = file("One").copy(id = "${YouTubeIds.songId("aaaaaaaaaaa")}", contentUriString = "youtube://aaaaaaaaaaa")
        val songs = listOf(saved, file("Two"))
        coEvery { library.albumPageOf(songs) } returns "MPREb_known"

        assertThat(finder.find(album("Currents"), songs)).isEqualTo("MPREb_known")
        coVerify(exactly = 0) { catalog.search(any(), any()) }
    }

    @Test
    fun `a page that fails only matters when it was the only one`() = runTest {
        onYouTube("gone", "Currents", listOf("One"))
        coEvery { catalog.collection("gone") } throws YouTubeException(YouTubeProblem.UNAVAILABLE, "gone")

        val failure = runCatching { finder.find(album("Currents"), listOf(file("One"))) }.exceptionOrNull()
        assertEquals(YouTubeProblem.UNAVAILABLE, (failure as YouTubeException).problem)

        onYouTube("there", "Currents", listOf("One"))
        assertThat(finder.find(album("Currents"), listOf(file("One")))).isEqualTo("there")
    }
}
