package com.pixel.player.data.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.cue.cueTrackId
import com.pixel.player.data.navidrome.NavidromeAccountKey
import com.pixel.player.data.navidrome.NavidromeUnifiedIds
import org.junit.jupiter.api.Test

class YouTubeIdsTest {

    private val account = NavidromeAccountKey.of("https://a.example", "alice").accountId

    @Test
    fun `songs, albums and the ids of every other source lie in ranges of their own`() {
        val keys = (1..20_000).map { "key$it" }
        val songs = keys.map(YouTubeIds::songId)
        val albums = keys.map(YouTubeIds::albumId)
        val others = keys.flatMap {
            listOf(
                NavidromeUnifiedIds.songId(account, it),
                NavidromeUnifiedIds.albumId(account, it, it),
                NavidromeUnifiedIds.legacySongId(it),
                NavidromeUnifiedIds.legacyAlbumId(it, it),
                cueTrackId(it)
            )
            // Jellyfin's are the offset and a 31-bit hash; MediaStore counts up from 1.
        } + listOf(-12_000_000_000_000L, -13_000_000_000_000L - Int.MAX_VALUE, -1L, 0L, 1L, Long.MAX_VALUE)

        assertThat(songs.toSet()).hasSize(keys.size)
        assertThat(albums.toSet()).hasSize(keys.size)
        assertThat(songs.all { YouTubeIds.isSongId(it) }).isTrue()
        assertThat((albums + others).none { YouTubeIds.isSongId(it) }).isTrue()
        assertThat(albums.max()).isLessThan(songs.min())
        assertThat(songs.max()).isLessThan(others.min())
        assertThat(songs.none(NavidromeUnifiedIds::isDerivedSongId)).isTrue()
    }

    @Test
    fun `only ids and addresses of songs are taken for one`() {
        val id = YouTubeIds.songId("dQw4w9WgXcQ")

        assertThat(YouTubeIds.isSongId(id.toString())).isTrue()
        assertThat(listOf("", "42", "-7", "navidrome_7", "youtube://dQw4w9WgXcQ").none { YouTubeIds.isSongId(it) }).isTrue()
        assertThat(YouTubeIds.videoIdOf(YouTubeIds.songUri("dQw4w9WgXcQ"))).isEqualTo("dQw4w9WgXcQ")
        assertThat(YouTubeIds.videoIdOf("youtube://short")).isNull()
        assertThat(YouTubeIds.videoIdOf("navidrome://dQw4w9WgXcQ")).isNull()
        assertThat(YouTubeIds.videoIdOf(null)).isNull()
    }
}
