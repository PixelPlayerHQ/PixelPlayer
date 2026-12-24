package com.pixel.player.data.offline

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CloudDownloadExportsTest {
    @Test
    fun `export names carry the artist and the title`() {
        assertThat(exportFileName("Artist", "Track", "flac")).isEqualTo("Artist - Track.flac")
    }

    @Test
    fun `export names sanitize path characters without losing the audio extension`() {
        assertThat(exportFileName("AC/DC", "../Artist\\Track:\u0000", "flac"))
            .isEqualTo("AC_DC - _Artist_Track__.flac")
    }

    @Test
    fun `missing parts are left out`() {
        assertThat(exportFileName(null, "Track", "mp3")).isEqualTo("Track.mp3")
        assertThat(exportFileName(" ", " ... ", "mp3")).isEqualTo("Track.mp3")
    }

    @Test
    fun `long names are cut between characters within the limit of a file name`() {
        val name = exportFileName("歌".repeat(100), "🎵".repeat(100), "flac")

        assertThat(name.toByteArray().size).isAtMost(210)
        assertThat(name).isEqualTo("${"歌".repeat(66)}.flac")
        assertThat(exportFileName(null, "🎵".repeat(100), "flac")).isEqualTo("${"🎵".repeat(50)}.flac")
    }
}
