package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import com.pixel.player.utils.LocalArtworkUri
import org.junit.jupiter.api.Test

class ImageCacheManagerTest {

    private val cover = LocalArtworkUri.buildSongUri(1L)

    @Test
    fun `every version and size of a cover belongs to it`() {
        listOf(
            cover,
            "${cover}_600x600",
            "$cover?t=1700000000",
            "$cover?artwork_version=0",
            "$cover?t=1700000000&artwork_version=2_2048x2048",
        ).forEach { key -> assertThat(isCacheKeyOfCover(key, cover)).isTrue() }
    }

    @Test
    fun `covers of other songs do not belong to it`() {
        listOf(12L, 100L, 21L).map { LocalArtworkUri.buildSongUri(it) }.forEach { other ->
            assertThat(isCacheKeyOfCover(other, cover)).isFalse()
            assertThat(isCacheKeyOfCover("${other}_600x600", cover)).isFalse()
        }
    }
}
