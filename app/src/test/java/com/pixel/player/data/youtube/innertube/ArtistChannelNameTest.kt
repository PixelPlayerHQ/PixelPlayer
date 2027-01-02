package com.pixel.player.data.youtube.innertube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ArtistChannelNameTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "Yeat - Topic", "Yeat - Konu", "Yeat – Thema", "Yeat: Tema", "Yeat (tema)", "Yeat – тема",
            "Yeat - 주제", "Yeat - Chủ đề", "Yeat - トピック", "Yeat - Θέμα", "الموضوع - Yeat",
        ]
    )
    fun `the channel of an artist is named like the artist`(channel: String) {
        assertThat(artistOfChannel(channel)).isEqualTo("Yeat")
    }

    @Test
    fun `other names with dashes, colons and brackets stay whole`() {
        for (name in listOf("Jay-Z", "Topic", "Tema", "A - ha", "CIRCLE: 2", "Konu Komşu", "MØ (DK)", "Topic & A7S")) {
            assertThat(artistOfChannel(name)).isEqualTo(name)
        }
    }
}
