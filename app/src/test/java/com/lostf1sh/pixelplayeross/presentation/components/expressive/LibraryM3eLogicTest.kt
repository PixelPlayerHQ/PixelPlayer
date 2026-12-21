package com.lostf1sh.pixelplayeross.presentation.components.expressive

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import kotlin.random.Random
import org.junit.jupiter.api.Test

class LibraryM3eLogicTest {

    private fun song(id: String) = Song(
        id = id,
        title = "Song $id",
        artist = "Artist",
        artistId = 1L,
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

    @Test
    fun radioSeedsAreDistinctSongsFromTheCollectionUpToTheLimit() {
        val songs = (1..12).map { song("s$it") } + song("s1")

        val seeds = collectionRadioSeeds(songs, count = 5, random = Random(7))

        assertThat(seeds).hasSize(5)
        assertThat(seeds.map { it.id }).containsNoDuplicates()
        assertThat(songs).containsAtLeastElementsIn(seeds)
    }

    @Test
    fun shortCollectionsSeedWithEverySong() {
        val songs = listOf(song("a"), song("b"))

        assertThat(collectionRadioSeeds(songs, count = 5, random = Random(1)).map { it.id })
            .containsExactly("a", "b")
        assertThat(collectionRadioSeeds(emptyList())).isEmpty()
    }

    @Test
    fun locateIsOfferedOnlyWhenThePlayingRowIsOffScreen() {
        assertThat(shouldOfferLocate(targetIndex = 40, firstVisibleIndex = 0, lastVisibleIndex = 12)).isTrue()
        assertThat(shouldOfferLocate(targetIndex = 3, firstVisibleIndex = 10, lastVisibleIndex = 22)).isTrue()
        assertThat(shouldOfferLocate(targetIndex = 12, firstVisibleIndex = 0, lastVisibleIndex = 12)).isFalse()
        assertThat(shouldOfferLocate(targetIndex = -1, firstVisibleIndex = 0, lastVisibleIndex = 12)).isFalse()
    }

    @Test
    fun equalizerBarsStayInRangeAndWrapWithoutAJump() {
        val turn = (2 * Math.PI).toFloat()
        for (index in 0 until 3) {
            for (step in 0..64) {
                val phase = step * turn / 64f
                assertThat(barHeightFraction(phase, index)).isAtLeast(0.3f)
                assertThat(barHeightFraction(phase, index)).isAtMost(1f)
            }
            assertThat(barHeightFraction(turn, index)).isWithin(1e-4f).of(barHeightFraction(0f, index))
        }
    }
}
