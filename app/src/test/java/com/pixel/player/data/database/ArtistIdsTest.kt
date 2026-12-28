package com.pixel.player.data.database

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.jupiter.api.Test

class ArtistIdsTest {

    @Test
    fun `spellings that differ in case, spacing or unicode form share one id`() {
        val id = ArtistIds.forName("Şebnem Ferah")

        assertThat(ArtistIds.forName("ŞEBNEM FERAH")).isEqualTo(id)
        assertThat(ArtistIds.forName("  şebnem ferah ")).isEqualTo(id)
        assertThat(ArtistIds.forName("S\u0327ebnem Ferah")).isEqualTo(id)
        assertThat(ArtistIds.forName("Sebnem Ferah")).isNotEqualTo(id)
    }

    @Test
    fun `Arabic vowel signs do not make another artist, but other letters do`() {
        val id = ArtistIds.forName("محمد عبده")

        assertThat(ArtistIds.forName("مُحَمَّد عَبْدُه")).isEqualTo(id)
        assertThat(ArtistIds.forName("أَحْمَد")).isEqualTo(ArtistIds.forName("أحمد"))
        assertThat(ArtistIds.forName("هٰذا")).isEqualTo(ArtistIds.forName("هذا"))
        assertThat(ArtistIds.forName("أحمد")).isNotEqualTo(ArtistIds.forName("احمد"))
        assertThat(ArtistIds.forName("آدم")).isNotEqualTo(ArtistIds.forName("ادم"))
    }

    @Test
    fun `the device language does not change an id`() {
        val id = ArtistIds.forName("IRON MAIDEN")
        val deviceLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertThat(ArtistIds.forName("IRON MAIDEN")).isEqualTo(id)
            assertThat(ArtistIds.forName("Iron Maiden")).isEqualTo(id)
        } finally {
            Locale.setDefault(deviceLocale)
        }
    }
}
