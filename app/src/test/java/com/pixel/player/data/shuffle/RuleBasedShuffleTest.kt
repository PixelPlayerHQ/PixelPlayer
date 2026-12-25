package com.pixel.player.data.shuffle

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Test
import kotlin.random.Random

class RuleBasedShuffleTest {

    private val spread = ShuffleRules(spreadArtists = true)

    @Test
    fun `the same seed gives the same order`() {
        val songs = songs(artistCounts = mapOf("a" to 10, "b" to 10, "c" to 10))
        val rules = ShuffleRules(favorLiked = true, spreadArtists = true, likedSongIds = setOf("a-1", "b-2", "c-3"))

        val first = RuleBasedShuffle.songs(songs, rules, Random(7)).map { it.id }
        val second = RuleBasedShuffle.songs(songs, rules, Random(7)).map { it.id }

        assertThat(first).isEqualTo(second)
        assertThat(first).containsExactlyElementsIn(songs.map { it.id })
    }

    @Test
    fun `spreading artists leaves no artist twice in a row when the mix allows it`() {
        // 40 + 30 + 20 + 10: the largest artist holds less than half, so zero repeats is possible.
        val songs = songs(artistCounts = mapOf("a" to 40, "b" to 30, "c" to 20, "d" to 10))

        repeat(50) { seed ->
            val order = RuleBasedShuffle.songs(songs, spread, Random(seed))

            assertThat(order.map { it.id }).containsExactlyElementsIn(songs.map { it.id })
            assertThat(adjacentRepeats(order)).isEqualTo(0)
        }
    }

    @Test
    fun `a dominant artist gets only the repeats it cannot avoid`() {
        // 7 songs of one artist and 3 others: at best 7 - (3 + 1) = 3 repeats.
        val songs = songs(artistCounts = mapOf("a" to 7, "b" to 2, "c" to 1))

        repeat(50) { seed ->
            val order = RuleBasedShuffle.songs(songs, spread, Random(seed))

            assertThat(adjacentRepeats(order)).isEqualTo(3)
        }
    }

    @Test
    fun `songs without a known artist never count as repeats`() {
        val songs = songs(artistCounts = mapOf("unknown" to 6, "a" to 2))

        repeat(20) { seed ->
            val order = RuleBasedShuffle.songs(songs, spread, Random(seed))

            assertThat(adjacentRepeats(order)).isEqualTo(0)
        }
    }

    @Test
    fun `the anchored song leads and the next song avoids its artist`() {
        val songs = songs(artistCounts = mapOf("a" to 3, "b" to 3))
        val anchorIndex = songs.indexOfFirst { it.id == "a-2" }

        repeat(20) { seed ->
            val order = RuleBasedShuffle
                .anchoredOrder(songs, anchorIndex, startAtZero = true, rules = spread, random = Random(seed))
                .map(songs::get)

            assertThat(order.first().id).isEqualTo("a-2")
            assertThat(adjacentRepeats(order)).isEqualTo(0)
        }
    }

    @Test
    fun `an anchor kept in place stays at its index`() {
        val songs = songs(artistCounts = mapOf("a" to 5, "b" to 5))

        val order = RuleBasedShuffle
            .anchoredOrder(songs, anchorIndex = 4, startAtZero = false, rules = spread, random = Random(3))
            .map(songs::get)

        assertThat(order[4]).isEqualTo(songs[4])
        assertThat(order.map { it.id }).containsExactlyElementsIn(songs.map { it.id })
    }

    @Test
    fun `favoring liked songs plays them earlier on average`() {
        val songs = songs(artistCounts = mapOf("a" to 50, "b" to 50))
        val liked = songs.filterIndexed { index, _ -> index % 10 == 0 }.map { it.id }.toSet()
        val rules = ShuffleRules(favorLiked = true, likedSongIds = liked)

        var likedPositions = 0.0
        var otherPositions = 0.0
        repeat(200) { seed ->
            RuleBasedShuffle.songs(songs, rules, Random(seed)).forEachIndexed { position, song ->
                if (song.id in liked) likedPositions += position else otherPositions += position
            }
        }
        val likedMean = likedPositions / (200 * liked.size)
        val otherMean = otherPositions / (200 * (songs.size - liked.size))

        // With weight 3 a liked song lands around the first third; uniform would be the middle.
        assertThat(likedMean).isLessThan(otherMean * 0.75)
    }

    @Test
    fun `rules without liked songs to favor are inactive`() {
        assertThat(ShuffleRules(favorLiked = true).isActive).isFalse()
        assertThat(ShuffleRules(spreadArtists = true).isActive).isTrue()
    }

    @Test
    fun `a large library shuffles quickly`() {
        val songs = songs(artistCounts = (1..500).associate { "artist$it" to 40 })
        val rules = ShuffleRules(favorLiked = true, spreadArtists = true, likedSongIds = songs.take(2_000).map { it.id }.toSet())

        val started = System.nanoTime()
        val order = RuleBasedShuffle.songs(songs, rules, Random(1))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertThat(order).hasSize(20_000)
        assertThat(adjacentRepeats(order)).isEqualTo(0)
        assertThat(elapsedMs).isLessThan(2_000)
    }

    private fun adjacentRepeats(order: List<Song>): Int = order.zipWithNext().count { (a, b) ->
        val artist = RuleBasedShuffle.artistKey(a.artist)
        artist != null && artist == RuleBasedShuffle.artistKey(b.artist)
    }

    private fun songs(artistCounts: Map<String, Int>): List<Song> = artistCounts.flatMap { (artist, count) ->
        (1..count).map { n -> song("$artist-$n", artist) }
    }

    private fun song(id: String, artist: String) = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = artist.hashCode().toLong(),
        album = "Album",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )
}
