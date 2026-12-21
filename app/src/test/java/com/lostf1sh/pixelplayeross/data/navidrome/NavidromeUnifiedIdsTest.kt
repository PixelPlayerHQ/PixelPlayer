package com.lostf1sh.pixelplayeross.data.navidrome

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class NavidromeUnifiedIdsTest {

    private val accountA = NavidromeAccountKey.of("https://a.example", "alice").accountId
    private val accountB = NavidromeAccountKey.of("https://b.example", "alice").accountId

    @Test
    fun `fifty thousand songs per account get distinct ids, also across accounts`() {
        val ids = HashSet<Long>()
        for (account in listOf(accountA, accountB)) {
            // Numeric ids (Airsonic, gonic) are the same on every server.
            for (n in 1..50_000) ids += NavidromeUnifiedIds.songId(account, n.toString())
        }
        assertThat(ids).hasSize(100_000)
    }

    @Test
    fun `song ids are negative, stable and far from local, legacy and Jellyfin ids`() {
        val id = NavidromeUnifiedIds.songId(accountA, "song-1")

        assertThat(id).isEqualTo(NavidromeUnifiedIds.songId(accountA, "song-1"))
        assertThat(NavidromeUnifiedIds.isDerivedSongId(id)).isTrue()
        assertThat(id).isLessThan(-(1L shl 60) + 1)
        assertThat(NavidromeUnifiedIds.isDerivedSongId(NavidromeUnifiedIds.legacySongId("song-1"))).isFalse()
        // Jellyfin songs sit around -1.2e13.
        assertThat(NavidromeUnifiedIds.isDerivedSongId(-12_000_000_000_123L)).isFalse()
    }

    @Test
    fun `albums are per account and never collide with songs`() {
        val albumA = NavidromeUnifiedIds.albumId(accountA, "al-1", "Album")
        val albumB = NavidromeUnifiedIds.albumId(accountB, "al-1", "Album")

        assertThat(albumA).isNotEqualTo(albumB)
        assertThat(NavidromeUnifiedIds.isDerivedSongId(albumA)).isFalse()
        assertThat(NavidromeUnifiedIds.albumId(accountA, null, "Album"))
            .isEqualTo(NavidromeUnifiedIds.albumId(accountA, "", "album"))
    }

    @Test
    fun `artists are shared by name across accounts`() {
        assertThat(NavidromeUnifiedIds.artistId("Björk")).isEqualTo(NavidromeUnifiedIds.artistId("björk"))
    }
}
