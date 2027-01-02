package com.pixel.player.desktop.ui.language

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.ui.Texts

/** The language of everything on screen. */
var appLanguage: Language by mutableStateOf(Language.English)

/** The languages of the Android app, by their own [label] in the order of a list. [tag] is what the settings store. */
enum class Language(val tag: String, val label: String) {
    Indonesian("id", "Bahasa Indonesia"),
    Czech("cs", "Čeština"),
    German("de", "Deutsch"),
    English("en", "English"),
    Spanish("es", "Español"),
    French("fr", "Français"),
    Italian("it", "Italiano"),
    Norwegian("nb", "Norsk bokmål"),
    Portuguese("pt-BR", "Português (Brasil)"),
    Slovak("sk", "Slovenčina"),
    Vietnamese("vi", "Tiếng Việt"),
    Turkish("tr", "Türkçe"),
    Russian("ru", "Русский"),
    Arabic("ar", "العربية"),
    Korean("ko", "한국어"),
    Chinese("zh-CN", "简体中文"),
    ;

    val isRightToLeft get() = this == Arabic

    /** Nothing of a language is loaded before it is spoken. */
    val texts: Texts
        get() = when (this) {
            Indonesian -> IndonesianTexts
            Czech -> CzechTexts
            German -> GermanTexts
            English -> EnglishTexts
            Spanish -> SpanishTexts
            French -> FrenchTexts
            Italian -> ItalianTexts
            Norwegian -> NorwegianTexts
            Portuguese -> PortugueseTexts
            Slovak -> SlovakTexts
            Vietnamese -> VietnameseTexts
            Turkish -> TurkishTexts
            Russian -> RussianTexts
            Arabic -> ArabicTexts
            Korean -> KoreanTexts
            Chinese -> ChineseTexts
        }

    companion object {
        /** Null for no tag, and for one of a language that the app doesn't have. */
        fun of(tag: String?): Language? = entries.firstOrNull { it.tag == tag }

        /** The first of [tags], such as "de-AT", that the app speaks. English without one. */
        fun preferred(tags: List<String>): Language = tags.firstNotNullOfOrNull(::closestTo) ?: English

        private fun closestTo(tag: String): Language? {
            val parts = tag.split('-', '_')
            return when (val language = parts.first().lowercase()) {
                "zh" -> Chinese.takeIf { parts.none { it in TRADITIONAL } }
                "no", "nn" -> Norwegian
                "in" -> Indonesian
                else -> entries.firstOrNull { it.tag.substringBefore('-') == language }
            }
        }

        /** Who reads one of these forms of Chinese doesn't read the simplified one. */
        private val TRADITIONAL = setOf("Hant", "TW", "HK", "MO")
    }
}

private object EnglishTexts : Texts()
