package com.pixel.player.presentation.settings.search

import android.content.Context
import android.os.LocaleList
import com.pixel.player.R
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A setting with its texts in the language of the app. */
internal class SearchableSetting(
    val spec: SettingSpec,
    val title: String,
    val subtitle: String,
    category: String,
    keywords: List<String>
) {
    private val normalizedTitle = normalizeForSearch(title)
    private val normalizedSubtitle = normalizeForSearch(subtitle)
    private val normalizedCategory = normalizeForSearch(category)
    private val normalizedKeywords = keywords.map(::normalizeForSearch)
    private val titleWords = normalizedTitle.words()
    private val subtitleWords = normalizedSubtitle.words()
    private val keywordWords = normalizedKeywords.flatMap { it.words() }

    /** How well this setting fits the normalized [query] of [queryWords], from 0 to 1. */
    fun score(query: String, queryWords: List<String>): Float = when {
        normalizedTitle == query -> 1f
        normalizedTitle.startsWith(query) -> 0.95f
        else -> normalizedKeywords.firstOrNull { it.startsWith(query) }?.let { if (it == query) 0.92f else 0.88f }
            ?: when {
                normalizedTitle.contains(query) -> 0.85f
                normalizedKeywords.any { it.contains(query) } -> 0.82f
                normalizedSubtitle.contains(query) -> 0.75f
                normalizedCategory.contains(query) -> 0.65f
                queryWords.isEmpty() -> 0f
                else -> queryWords.fold(0f) { sum, word -> sum + wordScore(word) } / queryWords.size
            }
    }

    private fun wordScore(word: String): Float {
        var best = 0f
        for (titleWord in titleWords) {
            val score = when {
                titleWord.startsWith(word) -> 0.8f
                titleWord.contains(word) -> 0.7f
                else -> similarity(word, titleWord) * 0.75f
            }
            best = max(best, score)
        }
        for (keywordWord in keywordWords) {
            val score = if (keywordWord.startsWith(word)) 0.75f else similarity(word, keywordWord) * 0.7f
            best = max(best, score)
        }
        if (best < 0.6f && subtitleWords.any { it.startsWith(word) }) best = 0.6f
        return best
    }
}

/**
 * Every setting as normalized text in one language. Building it takes thousands of string
 * operations, so it is done once in the background; a search then only compares and stays fast
 * enough to run while typing.
 */
class SettingsSearchIndex internal constructor(private val settings: List<SearchableSetting>) {

    fun search(query: String): List<SearchResultSection> {
        val normalizedQuery = normalizeForSearch(query)
        if (normalizedQuery.isEmpty()) return emptyList()
        val queryWords = normalizedQuery.words()

        val results = settings
            .mapNotNull { setting ->
                val score = setting.score(normalizedQuery, queryWords)
                if (score < MIN_SCORE) return@mapNotNull null
                SearchResultItem(
                    spec = setting.spec,
                    score = score,
                    matchedTitle = setting.title,
                    matchedSubtitle = setting.subtitle.ifBlank { null }
                )
            }
            .sortedByDescending { it.score }
        val (topMatches, relatedMatches) = results.partition { it.score >= TOP_MATCH_SCORE }
        return listOf(
            SearchResultSection(R.string.settings_search_section_top_matches, topMatches),
            SearchResultSection(R.string.settings_search_section_related, relatedMatches)
        ).filter { it.items.isNotEmpty() }
    }

    companion object {
        private const val MIN_SCORE = 0.35f
        private const val TOP_MATCH_SCORE = 0.7f

        @Volatile
        private var last: Pair<LocaleList, SettingsSearchIndex>? = null

        /** The index in the language of [context] if [load] has already built it. */
        fun loaded(context: Context): SettingsSearchIndex? =
            last?.takeIf { (locales, _) -> locales == context.resources.configuration.locales }?.second

        suspend fun load(context: Context): SettingsSearchIndex = loaded(context) ?: withContext(Dispatchers.Default) {
            val locales = context.resources.configuration.locales
            SettingsSearchIndex(SettingsRegistry.allSettings.map { it.toSearchable(context) })
                .also { last = locales to it }
        }

        private fun SettingSpec.toSearchable(context: Context) = SearchableSetting(
            spec = this,
            title = getTitle(context),
            subtitle = getSubtitle(context).orEmpty(),
            category = context.getString(category.titleRes),
            keywords = keywordsRes.map { context.getString(it) } + keywordsStatic
        )
    }
}

private val DiacriticalMarks = Regex("\\p{InCombiningDiacriticalMarks}+")
private val Whitespace = Regex("\\s+")

/** Below this two words are different words, not one of them misspelled. */
private const val MIN_SIMILARITY = 0.7f

private fun String.words(): List<String> = split(Whitespace).filter { it.isNotEmpty() }

private fun normalizeForSearch(text: String): String {
    val lowercase = text.lowercase(Locale.ROOT)
    if (lowercase.all { it.code < 0x80 }) return lowercase.trim()
    return Normalizer.normalize(lowercase, Normalizer.Form.NFD).replace(DiacriticalMarks, "").trim()
}

/** The share of characters [a] and [b] have in common, or 0 below [MIN_SIMILARITY]. */
private fun similarity(a: String, b: String): Float {
    val maxLength = max(a.length, b.length)
    // The words differ by at least the difference of their lengths.
    if (1f - abs(a.length - b.length).toFloat() / maxLength < MIN_SIMILARITY) return 0f
    val similarity = 1f - levenshteinDistance(a, b).toFloat() / maxLength
    return if (similarity >= MIN_SIMILARITY) similarity else 0f
}

private fun levenshteinDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = min(substitution, min(previous[j], current[j - 1]) + 1)
        }
        previous = current.also { current = previous }
    }
    return previous[b.length]
}
