package com.pixel.player.data.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class YouTubeRadioTest {

    private val catalog = mockk<YouTubeMusicCatalog>()
    private val library = mockk<YouTubeLibrary> {
        coEvery { playable(any()) } answers { firstArg<List<YouTubeTrack>>().map(::songOf) }
    }
    private var isEnabled = true
    private val radio = YouTubeRadio(
        catalog = { catalog },
        library = { library },
        preferences = mockk { every { enabled } returns flow { emit(isEnabled) } },
    )

    private fun videoId(name: String) = name.padEnd(11, '_')

    private fun track(name: String) = YouTubeTrack(videoId(name), name, artists = emptyList())

    /** "own" names a track that the device has as a file. */
    private fun songOf(track: YouTubeTrack): Song = if (track.title.startsWith("own")) {
        Song.emptySong().copy(id = track.title, title = track.title, contentUriString = "content://media/${track.title}")
    } else {
        Song.emptySong().copy(
            id = track.videoId,
            title = track.title,
            contentUriString = YouTubeIds.songUri(track.videoId),
        )
    }

    private fun page(vararg names: String, next: String? = null) = YouTubeTrackPage(names.map(::track), next)

    private fun song(name: String) = songOf(track(name))

    private fun List<Song>.titles() = map(Song::title)

    @Test
    fun `a station starts with its seed and goes on page by page`() = runTest {
        coEvery { catalog.radio(videoId("seed")) } returns page("seed", "a", "b", next = "page 2")
        coEvery { catalog.radioMore("page 2") } returns page("b", "c", "d", "e", next = "page 3")

        assertThat(radio.start(track("seed")).titles()).containsExactly("seed", "a", "b").inOrder()
        assertThat(radio.continueAfter(song("b"), setOf(videoId("c")), count = 1).titles()).containsExactly("d")
        // What is left of the page comes first.
        assertThat(radio.continueAfter(song("d"), emptySet(), count = 1).titles()).containsExactly("e")
        coVerify(exactly = 1) { catalog.radioMore(any()) }
    }

    @Test
    fun `a station goes on after a file of the user's own that it brought`() = runTest {
        coEvery { catalog.radio(videoId("seed")) } returns page("seed", "own song", next = "page 2")
        coEvery { catalog.radioMore("page 2") } returns page("a")
        radio.start(track("seed"))

        assertThat(radio.hasOffered("own song")).isTrue()
        assertThat(radio.continueAfter(song("own song"), emptySet(), count = 5).titles()).containsExactly("a")
        assertThat(radio.continueAfter(song("own other"), emptySet(), count = 5)).isEmpty()
    }

    @Test
    fun `a station that has ended is followed by a new one from the last song`() = runTest {
        coEvery { catalog.radio(videoId("seed")) } returns page("seed", "a", next = "expired")
        coEvery { catalog.radioMore("expired") } throws YouTubeException(YouTubeProblem.CHANGED, "expired")
        coEvery { catalog.radio(videoId("a")) } returns page("a", "seed", "b")
        radio.start(track("seed"))

        val songs = radio.continueAfter(song("a"), setOf(videoId("seed"), videoId("a")), count = 5)

        assertThat(songs.titles()).containsExactly("b")
    }

    @Test
    fun `nothing is asked for while the beta is off`() = runTest {
        isEnabled = false

        assertThat(radio.continueAfter(song("a"), emptySet(), count = 5)).isEmpty()
        coVerify(exactly = 0) { catalog.radio(any()) }
    }
}
