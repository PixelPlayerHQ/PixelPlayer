package com.pixel.player.data.radio

import java.util.Locale

/** The station's country in the language of [locale], or as the directory names it. */
internal fun RadioStation.countryName(locale: Locale): String? =
    countryCode?.let { localCountryName(it, locale) } ?: country

/** The country [code] in the language of [locale], or null when it has no name. */
internal fun localCountryName(code: String, locale: Locale): String? =
    runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() && it != code }
