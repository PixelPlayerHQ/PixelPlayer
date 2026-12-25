package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MetadataCleanupSuggestionTest {

    @Test
    fun `suggests title case for names typed in one case`() {
        val suggestion = MetadataCleanupSuggestion.of(
            title = "hello world",
            artist = "SOME ARTIST",
            album = "the dark side of the moon",
        )

        assertThat(suggestion).isEqualTo(
            MetadataCleanupSuggestion(
                title = "Hello World",
                artist = "Some Artist",
                album = "The Dark Side of the Moon",
            )
        )
    }

    @Test
    fun `Turkish names keep the dots of their letters and other names are not made Turkish`() {
        fun titleOf(text: String) = MetadataCleanupSuggestion.of(title = text, artist = "", album = "")?.title

        assertThat(titleOf("BARIŞ MANÇO")).isEqualTo("Barış Manço")
        assertThat(titleOf("DENİZ ÜSTÜ KÖPÜRÜR")).isEqualTo("Deniz Üstü Köpürür")
        assertThat(titleOf("istanbul hatırası")).isEqualTo("İstanbul Hatırası")
        assertThat(titleOf("IN THE CITY")).isEqualTo("In the City")
        assertThat(titleOf("ŞIVAN PERWER")).isEqualTo("Şivan Perwer")
    }

    @Test
    fun `collapses extra whitespace`() {
        val suggestion = MetadataCleanupSuggestion.of(
            title = "  Hello   World ",
            artist = "Artist",
            album = "Album",
        )

        assertThat(suggestion).isEqualTo(MetadataCleanupSuggestion(title = "Hello World", artist = null, album = null))
    }

    @Test
    fun `keeps styled, single-word all-caps and blank values`() {
        assertThat(MetadataCleanupSuggestion.of(title = "iPhone Song", artist = "ABBA", album = "")).isNull()
        assertThat(MetadataCleanupSuggestion.of(title = "DNA.", artist = "AC/DC", album = "   ")).isNull()
    }

    @Test
    fun `only changed fields are suggested`() {
        val suggestion = MetadataCleanupSuggestion.of(
            title = "Already Clean",
            artist = "daft punk",
            album = "Discovery",
        )

        assertThat(suggestion).isEqualTo(MetadataCleanupSuggestion(title = null, artist = "Daft Punk", album = null))
    }

    @Test
    fun `particles stay lowercase except as the first word`() {
        val suggestion = MetadataCleanupSuggestion.of(
            title = "SONG FOR THE ROAD FEAT. SOMEONE",
            artist = "Artist",
            album = "Album",
        )

        assertThat(suggestion?.title).isEqualTo("Song for the Road feat. Someone")
    }
}
