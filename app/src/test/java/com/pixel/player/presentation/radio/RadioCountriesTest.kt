package com.pixel.player.presentation.radio

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.radio.RadioCountry
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.Locale

class RadioCountriesTest {

    /** Named as the Radio Browser directory names them. */
    private val directory = listOf(
        RadioCountry("CN", "China", 10),
        RadioCountry("DE", "Germany", 10),
        RadioCountry("CI", "Côte D Ivoire", 10),
        RadioCountry("KR", "The Republic Of Korea", 10),
        RadioCountry("TR", "Türkiye", 10),
        RadioCountry("UA", "Ukraine", 10),
        RadioCountry("GB", "The United Kingdom Of Great Britain And Northern Ireland", 10),
    )

    @Test
    fun `countries are named and ordered in the app language`() {
        val names = countryChoices(directory, Locale.forLanguageTag("tr")).map { it.name }

        assertThat(names).containsExactly(
            "Almanya", "Birleşik Krallık", "Çin", "Côte d’Ivoire", "Güney Kore", "Türkiye", "Ukrayna",
        )
        assertThat(names.indexOf("Çin")).isLessThan(names.indexOf("Güney Kore"))
        assertThat(names.first()).isEqualTo("Almanya")
        assertThat(names.last()).isEqualTo("Ukrayna")
    }

    @ParameterizedTest(name = "{0}: \"{1}\" finds {2}")
    @CsvSource(
        "tr, almanya, DE",
        "tr, Cin, CN",
        "tr, germany, DE",
        "tr, ' GUNEY ', KR",
        "en, Turkey, TR",
        "en, turkiye, TR",
        "en, South Korea, KR",
        "en, republic of korea, KR",
        "en, cote d'ivoire, CI",
        "en, de, DE",
    )
    fun `a country is found by its local name, its directory name and its code`(
        language: String,
        filter: String,
        code: String,
    ) {
        val found = countryChoices(directory, Locale.forLanguageTag(language)).matching(filter)

        assertThat(found.map { it.country.code }).contains(code)
    }
}
