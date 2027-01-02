package com.pixel.player.data.youtube.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeIds
import java.io.StringWriter
import org.junit.jupiter.api.Test

class NamedSongIdsTest {

    private val first = YouTubeIds.songId("dQw4w9WgXcQ")
    private val second = YouTubeIds.songId("aaaaaaaaaaa")
    private val albumId = YouTubeIds.albumId("MPREb_post")

    private val section = """{"a":[{"songId":$first},"$second","-7",5,-9000000000042],"albumId":$albumId,""" +
        """"longer":${first}0,"positive":${-first},"date":"2026-01-02","huge":-9999999999999999999999}"""

    @Test
    fun `finds the songs in numbers and texts, and nothing else`() {
        val named = NamedSongIds()

        named.readFrom(section.reader())

        assertThat(named.ids).containsExactly(first, second)
    }

    @Test
    fun `what is written in pieces is collected and passed on`() {
        val named = NamedSongIds()
        val written = StringWriter()

        named.watch(written).use { out -> section.chunked(7).forEach(out::write) }

        assertThat(named.ids).containsExactly(first, second)
        assertThat(written.toString()).isEqualTo(section)
    }
}
