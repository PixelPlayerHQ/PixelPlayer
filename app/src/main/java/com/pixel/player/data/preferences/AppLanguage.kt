package com.pixel.player.data.preferences

import android.content.Context
import androidx.annotation.StringRes
import com.pixel.player.R
import com.pixel.player.utils.foldedNameOrder
import java.util.Locale

enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    SYSTEM("", R.string.setcat_language_system),
    ENGLISH("en", R.string.setcat_language_english),
    ARABIC("ar", R.string.setcat_language_arabic),
    CZECH("cs", R.string.setcat_language_czech),
    GERMAN("de", R.string.setcat_language_german),
    SPANISH("es", R.string.setcat_language_spanish),
    FRENCH("fr", R.string.setcat_language_french),
    INDONESIAN("in", R.string.setcat_language_indonesian),
    ITALIAN("it", R.string.setcat_language_italian),
    KOREAN("ko", R.string.setcat_language_korean),
    NORWEGIAN_BOKMAL("nb", R.string.setcat_language_norwegian_bokmal),
    RUSSIAN("ru", R.string.setcat_language_russian),
    SLOVAK("sk", R.string.setcat_language_slovak),
    TURKISH("tr", R.string.setcat_language_turkish),
    ZH_RCN("zh-CN", R.string.language_zh_rCN),
    VIETNAMESE("vi", R.string.setcat_language_vietnamese),
    PORTUGUESE_BR("pt-BR", R.string.setcat_language_portuguese_br);

    companion object {
        val supportedLanguageTags: Set<String> = entries.map { it.tag }.toSet()

        fun getLanguageOptions(context: Context): Map<String, String> {
            val systemOption = SYSTEM.tag to context.getString(SYSTEM.labelRes)
            val otherOptions = entries
                .filter { it != SYSTEM }
                .map { it.tag to context.getString(it.labelRes) }
                .sortedWith(compareBy(foldedNameOrder()) { it.second })

            val result = LinkedHashMap<String, String>()
            result[systemOption.first] = systemOption.second
            for (option in otherOptions) {
                result[option.first] = option.second
            }
            return result
        }

        /**
         * The tag of the app language that Android shows for [languageTag], or [SYSTEM]'s if the
         * app has none. Android can return another form of the tag it was given: "id" for "in",
         * or one with a region or script.
         */
        fun normalize(languageTag: String?): String {
            val normalized = languageTag?.trim().orEmpty()
            if (normalized.isEmpty()) return SYSTEM.tag
            entries.find { it.tag.equals(normalized, ignoreCase = true) }?.let { return it.tag }

            val locale = Locale.forLanguageTag(normalized)
            if (locale.usesTraditionalChinese()) return SYSTEM.tag
            return entries.find { it != SYSTEM && Locale.forLanguageTag(it.tag).language == locale.language }?.tag
                ?: SYSTEM.tag
        }

        /** The app's Chinese is simplified only, and Android does not mix the two scripts. */
        private fun Locale.usesTraditionalChinese(): Boolean = language == "zh" &&
            (script == "Hant" || script.isEmpty() && country in setOf("TW", "HK", "MO"))
    }
}
