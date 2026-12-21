package com.lostf1sh.pixelplayeross.data.playlist.nlp

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Test
import kotlin.random.Random

class RadioMixRankerTest {

    private fun song(id: String, artist: String, genre: String?, year: Int = 1995) =
        Song.emptySong().copy(
            id = id, title = "Track $id", artist = artist, album = "Album $id",
            genre = genre, year = year, duration = 200_000,
        )

    private val library = listOf(
        song("seed", "Seed Band", "Rock"),
        song("sameGenre", "Other Band", "Rock"),
        song("sameArtist", "Seed Band", "Rock"),
        song("unrelated", "Composer", "Classical", year = 1780),
        song("excluded", "Fourth Band", "Rock"),
    )

    private fun rank(seeds: List<String>, count: Int = 10) = RadioMixRanker.rank(
        index = LibraryIndex.build(library),
        seedIds = seeds,
        isEligible = { it.id != "excluded" },
        engagements = emptyMap(),
        count = count,
        random = Random(7),
    )

    @Test
    fun `similar songs come before unrelated fill and seeds are never repeated`() {
        val ids = rank(listOf("seed"))

        assertThat(ids).containsExactly("sameGenre", "sameArtist", "unrelated")
        assertThat(ids.last()).isEqualTo("unrelated")
    }

    @Test
    fun `ineligible songs are left out`() {
        assertThat(rank(listOf("seed"))).doesNotContain("excluded")
    }

    @Test
    fun `nothing without a seed in the library`() {
        assertThat(rank(listOf("missing"))).isEmpty()
    }

    @Test
    fun `count caps the result`() {
        assertThat(rank(listOf("seed"), count = 1)).hasSize(1)
    }
}
