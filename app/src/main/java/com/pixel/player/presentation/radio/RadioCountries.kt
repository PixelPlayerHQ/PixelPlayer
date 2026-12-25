package com.pixel.player.presentation.radio

import androidx.compose.runtime.Immutable
import com.pixel.player.data.playlist.importer.PlaylistTextNormalizer
import com.pixel.player.data.radio.RadioCountry
import com.pixel.player.data.radio.localCountryName
import java.text.Collator
import java.util.Locale

/** A country of the picker under its [name] in the app language. */
@Immutable
internal class CountryChoice(
    val country: RadioCountry,
    val name: String,
    /** The names the country can be found by, normalized with [PlaylistTextNormalizer]. */
    val searchNames: List<String>,
)

/** Common English names that neither the directory nor the system uses. */
private val EnglishAliases = mapOf(
    "AE" to "UAE",
    "GB" to "UK",
    "TR" to "Turkey",
    "US" to "USA",
)

/** [countries] named and ordered for [locale]. */
internal fun countryChoices(countries: List<RadioCountry>, locale: Locale): List<CountryChoice> =
    countries.map { country ->
        val name = localCountryName(country.code, locale) ?: country.name
        CountryChoice(
            country = country,
            name = name,
            searchNames = listOfNotNull(name, country.name, EnglishAliases[country.code])
                .map(PlaylistTextNormalizer::normalize),
        )
    }.sortedWith(compareBy(Collator.getInstance(locale)) { it.name })

/** The choices [filter] finds by name or code, whatever its case and accents; all when it is blank. */
internal fun List<CountryChoice>.matching(filter: String): List<CountryChoice> {
    val needle = PlaylistTextNormalizer.normalize(filter)
    if (needle.isEmpty()) return this
    return filter { choice ->
        choice.country.code.equals(needle, ignoreCase = true) || choice.searchNames.any { needle in it }
    }
}

/** The country [code] in the language of [locale], or the code itself when it has no name. */
internal fun countryDisplayName(code: String, locale: Locale): String = localCountryName(code, locale) ?: code
