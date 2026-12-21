package com.lostf1sh.pixelplayeross.utils

import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class SearchPlaybackQueueTest {
    @Test
    fun `four results precede the entire large library without duplicates`() {
        val library = List(20_000) { song(it.toString()) }
        val results = listOf(library[9000], library[2], library[19999], library[81])

        val queue = SearchPlaybackQueue.build(results, library)

        assertEquals(results, queue.take(4))
        assertEquals(library.filter { it !in results }, queue.drop(4))
        assertEquals(20_000, queue.size)
    }

    @Test
    fun `external result and search metadata are retained and duplicate ids appear once`() {
        val result = song("one").copy(title = "Search metadata")
        val external = song("external")
        val queue = SearchPlaybackQueue.build(
            listOf(result, external, result),
            listOf(song("two"), song("one"), song("two"))
        )

        assertEquals(listOf("one", "external", "two"), queue.map { it.id })
        assertSame(result, queue.first())
        assertSame(external, queue[1])
    }

    @Test
    fun `empty library still plays results`() {
        val results = listOf(song("one"), song("two"))
        assertEquals(results, SearchPlaybackQueue.build(results, emptyList()))
    }

    private fun song(id: String) = Song(
        id = id, title = "Song $id", artist = "Artist", artistId = 1L,
        album = "Album", albumId = 1L, path = "/music/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null, duration = 180_000L, mimeType = "audio/mpeg",
        bitrate = 320_000, sampleRate = 44_100
    )
}
