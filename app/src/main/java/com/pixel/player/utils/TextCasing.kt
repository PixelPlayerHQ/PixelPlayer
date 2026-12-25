package com.pixel.player.utils

import java.util.Locale

private val TURKISH = Locale.forLanguageTag("tr")

/** Letters only Turkish (and Azerbaijani) use; both pair i with İ and ı with I. */
private const val TURKISH_ONLY_LETTERS = "ıİğĞ"

/** Letters that rule Turkish out in a text with ş, which Kurdish and older Romanian texts also use. */
private const val NON_TURKISH_LETTERS = "qQwWxXêÊţŢ"

/**
 * The locale for changing the case of names and lyrics, whose language is unknown: Turkish when
 * the letters in [text] say so ("BARIŞ" is "barış", not "bariş"), otherwise [Locale.ROOT].
 */
fun casingLocaleFor(text: String): Locale {
    val isTurkish = text.any { it in TURKISH_ONLY_LETTERS } ||
        (text.any { it == 'ş' || it == 'Ş' } && text.none { it in NON_TURKISH_LETTERS })
    return if (isTurkish) TURKISH else Locale.ROOT
}
