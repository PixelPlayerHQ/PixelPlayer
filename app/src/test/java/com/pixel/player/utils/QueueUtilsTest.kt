package com.pixel.player.utils

import com.pixel.player.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.random.Random

class QueueUtilsTest {

    @Test
    fun buildAnchoredShuffleQueueSuspending_handles10kSongsWithoutLosingItems() = runBlocking {
        val songs = buildSongs(10_000)
        val anchorIndex = 7_654

        val shuffled = withTimeout(5_000L) {
            QueueUtils.buildAnchoredShuffleQueueSuspending(
                currentQueue = songs,
                anchorIndex = anchorIndex,
                random = Random(42)
            )
        }

        assertEquals(songs.size, shuffled.size, "Queue size must stay the same")
        assertEquals(
            songs[anchorIndex].id,
            shuffled[anchorIndex].id,
            "Current song must stay anchored so playback is not redirected"
        )

        val originalIds = songs.map { it.id }.toSet()
        val shuffledIds = shuffled.map { it.id }.toSet()
        assertEquals(originalIds, shuffledIds, "Shuffled queue must contain the same songs")
    }

    @Test
    fun buildAnchoredShuffleQueueSuspending_yieldsForLargeQueues() = runBlocking {
        val songs = buildSongs(10_000)
        val started = CompletableDeferred<Unit>()
        var heartbeat = 0

        val heartbeatJob = launch {
            started.complete(Unit)
            while (true) {
                heartbeat++
                yield()
            }
        }

        started.await()
        yield()
        val beforeShuffleHeartbeat = heartbeat

        withTimeout(5_000L) {
            QueueUtils.buildAnchoredShuffleQueueSuspending(
                currentQueue = songs,
                anchorIndex = 4_321,
                random = Random(7)
            )
        }

        val afterShuffleHeartbeat = heartbeat
        heartbeatJob.cancelAndJoin()

        assertTrue(
            afterShuffleHeartbeat > beforeShuffleHeartbeat,
            "Shuffle should yield cooperatively so sibling coroutines can run"
        )
    }

    @Test
    fun buildAnchoredShuffleQueueSuspending_startAtZero_placesAnchorFirst() = runBlocking {
        val songs = buildSongs(32)
        val anchorIndex = 11

        val shuffled = QueueUtils.buildAnchoredShuffleQueueSuspending(
            currentQueue = songs,
            anchorIndex = anchorIndex,
            startAtZero = true,
            random = Random(99)
        )

        assertEquals(songs[anchorIndex].id, shuffled.first().id, "Anchor song must become the first item")
        assertEquals(songs.size, shuffled.size, "Queue size must stay the same")
        assertEquals(
            songs.map { it.id }.toSet(),
            shuffled.map { it.id }.toSet(),
            "Shuffled queue must contain the same songs"
        )
    }

    @Nested
    inner class NeighborArtworkUris {

        @Test
        fun `middle index returns the artwork of the previous and next songs`() {
            val queue = songsWithArtwork("art-0", "art-1", "art-2", "art-3", "art-4")

            assertEquals(listOf("art-1", "art-3"), QueueUtils.neighborArtworkUris(queue, index = 2))
        }

        @Test
        fun `first and last index only have one neighbour`() {
            val queue = songsWithArtwork("art-0", "art-1", "art-2")

            assertEquals(listOf("art-1"), QueueUtils.neighborArtworkUris(queue, index = 0))
            assertEquals(listOf("art-1"), QueueUtils.neighborArtworkUris(queue, index = 2))
        }

        @Test
        fun `single song queue has no neighbours`() {
            val queue = songsWithArtwork("art-0")

            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(queue, index = 0))
        }

        @Test
        fun `index outside the queue returns nothing`() {
            val queue = songsWithArtwork("art-0", "art-1", "art-2")

            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(queue, index = -1))
            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(queue, index = 3))
            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(emptyList(), index = 0))
        }

        @Test
        fun `neighbours without artwork are skipped`() {
            val queue = songsWithArtwork(null, "art-1", "  ", "art-3", "")

            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(queue, index = 1))
            assertEquals(emptyList<String>(), QueueUtils.neighborArtworkUris(queue, index = 3))
            assertEquals(listOf("art-1", "art-3"), QueueUtils.neighborArtworkUris(queue, index = 2))
        }

        @Test
        fun `neighbours from the same album are listed once`() {
            val queue = songsWithArtwork("album-a", "current", "album-a")

            assertEquals(listOf("album-a"), QueueUtils.neighborArtworkUris(queue, index = 1))
        }

        @Test
        fun `radius widens the neighbourhood`() {
            val queue = songsWithArtwork("art-0", "art-1", "art-2", "art-3", "art-4")

            assertEquals(
                listOf("art-0", "art-1", "art-3", "art-4"),
                QueueUtils.neighborArtworkUris(queue, index = 2, radius = 2)
            )
        }

        private fun songsWithArtwork(vararg artworkUris: String?): List<Song> =
            buildSongs(artworkUris.size).mapIndexed { index, song ->
                song.copy(albumArtUriString = artworkUris[index])
            }
    }

    @Nested
    inner class LibraryShuffleSource {

        @Test
        fun `keeps library order with each song once and the exact playing song`() {
            val library = buildSongs(4)
            val playing = library[2].copy(title = "Playing metadata")

            val source = QueueUtils.libraryShuffleSource(library + library[1], playing)

            assertEquals(library.map { it.id }, source.map { it.id })
            assertTrue(source[2] === playing)
        }

        @Test
        fun `an external playing song outside the library is kept`() {
            val library = buildSongs(3)
            val external = buildSongs(4)[3].copy(id = "external:content://file")

            val source = QueueUtils.libraryShuffleSource(library, external)

            assertEquals(library + external, source)
        }

        @Test
        fun `past the limit the playing song and a sample of the others stay in library order`() {
            val library = buildSongs(1_000)
            val playing = library[777]

            val source = QueueUtils.libraryShuffleSource(library, playing, limit = 100, random = Random(3))

            assertEquals(100, source.size)
            assertTrue(playing in source)
            assertEquals(source.size, source.map { it.id }.toSet().size)
            val libraryIndex = library.withIndex().associate { (index, song) -> song.id to index }
            assertEquals(source.map { libraryIndex.getValue(it.id) }.sorted(), source.map { libraryIndex.getValue(it.id) })
        }

        @Test
        fun `a sample without a song to keep holds distinct items in their order`() {
            val items = (1..1_000).toList()

            val sampled = QueueUtils.sampleInOrder(items, limit = 100, random = Random(3))

            assertEquals(100, sampled.size)
            assertEquals(sampled.distinct().sorted(), sampled)
            assertEquals(items, QueueUtils.sampleInOrder(items, limit = 1_000))
        }

        @Test
        fun `sampleLibraryIds bounds large id lists while preserving order and currentSongId`() {
            val ids = (1..1_000).map(Int::toString)

            val sampled = QueueUtils.sampleLibraryIds(ids, currentSongId = "777", limit = 100, random = Random(3))

            assertEquals(100, sampled.size)
            assertTrue("777" in sampled)
            assertEquals(100, sampled.toSet().size)
            assertEquals(sampled.map(String::toInt).sorted(), sampled.map(String::toInt))

            val withExternal = QueueUtils.sampleLibraryIds(listOf("1", "2"), currentSongId = "external:9", limit = 10)
            assertEquals(listOf("1", "2", "external:9"), withExternal)
        }
    }

    private fun buildSongs(count: Int): List<Song> = List(count) { index ->
        Song(
            id = "song-$index",
            title = "Song $index",
            artist = "Artist",
            artistId = 1L,
            album = "Album",
            albumId = 1L,
            path = "/tmp/song-$index.mp3",
            contentUriString = "content://pixelplayer/song/$index",
            albumArtUriString = null,
            duration = 180_000L,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100
        )
    }
}
