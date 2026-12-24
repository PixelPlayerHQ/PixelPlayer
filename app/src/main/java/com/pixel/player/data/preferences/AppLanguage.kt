package com.pixel.player.data.preferences

import android.content.Context
import androidx.annotation.StringRes
import com.pixel.player.R
import com.pixel.player.utils.foldedNameOrder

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

        fun normalize(languageTag: String?): String {
            val normalized = languageTag?.trim() ?: return SYSTEM.tag
            return entries.find { it.tag.equals(normalized, ignoreCase = true) }?.tag ?: SYSTEM.tag
        }
    }
}
