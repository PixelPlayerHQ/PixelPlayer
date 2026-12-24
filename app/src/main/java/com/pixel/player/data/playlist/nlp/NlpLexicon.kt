package com.pixel.player.data.playlist.nlp

/**
 * What a word or phrase does in a request besides naming music; see [RequestVocabulary].
 * From [AND] on they carry no meaning of their own.
 */
internal enum class RequestCue { EXCLUDE, EXCLUDE_ONE, EXCLUDE_BEFORE, ONLY, LIKE, LIKE_BEFORE, AND, TURN, FILLER }

/** Which side of a named year a request asks for. */
internal enum class YearBound { BEFORE, AFTER, SINCE, UNTIL }

internal enum class LengthUnit { SONGS, HOURS, MINUTES }

/** The [REQUEST_VOCABULARIES] of every language, compiled once into lookup tables. */
internal object NlpLexicon {

    /** A value that only holds within one language: Norwegian "to sanger" counts, "to songs" does not. */
    class Worded<T>(val language: String, val value: T)

    val cues: PhraseTable<RequestCue> = table { language ->
        words(language.exclude, RequestCue.EXCLUDE) +
            words(language.excludeOne, RequestCue.EXCLUDE_ONE) +
            words(language.excludeBefore, RequestCue.EXCLUDE_BEFORE) +
            words(language.only, RequestCue.ONLY) +
            words(language.like, RequestCue.LIKE) +
            words(language.likeBefore, RequestCue.LIKE_BEFORE) +
            words(language.and, RequestCue.AND) +
            words(language.turn, RequestCue.TURN) +
            words(language.filler, RequestCue.FILLER)
    }

    val moods: PhraseTable<MoodProfile> = table { language ->
        language.moods.flatMap { (mood, phrases) -> words(phrases, mood) }
    }

    /** First years of spelled-out decades. */
    val decades: PhraseTable<Int> = table { language ->
        language.decades.split(',').flatMapIndexed { i, names ->
            names.split('/').map { phrase(it) to FIRST_SPELLED_DECADE + i * 10 }
        }
    }
    val decadeOpenings: PhraseTable<Unit> = table { words(it.decadeOpening, Unit) }
    val decadeEndings: PhraseTable<Unit> = table { words(it.decadeEnding, Unit) }

    val boundsBeforeYear: PhraseTable<YearBound> = table { language ->
        words(language.yearBefore, YearBound.BEFORE) + words(language.yearAfter, YearBound.AFTER) +
            words(language.yearSince, YearBound.SINCE) + words(language.yearUntil, YearBound.UNTIL)
    }
    val boundsAfterYear: PhraseTable<YearBound> = table { language ->
        words(language.beforeYearEnding, YearBound.BEFORE) + words(language.afterYearEnding, YearBound.AFTER) +
            words(language.sinceYearEnding, YearBound.SINCE) + words(language.untilYearEnding, YearBound.UNTIL)
    }
    val yearTo: PhraseTable<Unit> = table { words(it.yearTo, Unit) }
    val yearBetween: PhraseTable<Unit> = table { words(it.yearBetween, Unit) }

    val lengthUnits: PhraseTable<Worded<LengthUnit>> = PhraseTable(
        REQUEST_VOCABULARIES.flatMap { (code, language) ->
            words(language.songs, Worded(code, LengthUnit.SONGS)) +
                words(language.hours, Worded(code, LengthUnit.HOURS)) +
                words(language.minutes, Worded(code, LengthUnit.MINUTES))
        }
    )
    val numbers: PhraseTable<Worded<Int>> = PhraseTable(
        REQUEST_VOCABULARIES.flatMap { (code, language) ->
            valued(language.numbers).map { (words, number) -> words to Worded(code, number) }
        }
    )

    /** Lengths of time in minutes that are not a number and a unit, like "half an hour". */
    val durations: PhraseTable<Int> = table { valued(it.durations) }

    /** Vocabulary words of scripts written without spaces, to find them inside a run of text. */
    val unspacedWords: Set<String>

    /** Those of [unspacedWords] that take endings, which are part of the same word. */
    val unspacedStems: Set<String>

    private val singleCues: Set<String>

    init {
        val tables = listOf(
            cues, moods, decades, decadeOpenings, decadeEndings, boundsBeforeYear, boundsAfterYear,
            yearTo, yearBetween, lengthUnits, numbers, durations,
        )
        unspacedWords = tables.flatMapTo(HashSet()) { it.vocabulary() }
            .filterTo(HashSet()) { it.isNotEmpty() && NlpText.isUnspaced(it[0]) }
        unspacedStems = REQUEST_VOCABULARIES.values.asSequence()
            .flatMap { it.moods.values }
            .flatMap { it.split(',', ' ') }
            .filter { it.endsWith(PhraseTable.ANY_ENDING) }
            .map { NlpText.normalize(it.dropLast(1)) }
            .filterTo(HashSet()) { it in unspacedWords }
        singleCues = REQUEST_VOCABULARIES.values.asSequence()
            .flatMap { sequenceOf(it.exclude, it.excludeBefore, it.only, it.like, it.likeBefore, it.and, it.turn, it.filler) }
            .flatMap { it.split(',') }
            .map(::phrase)
            .filter { it.size == 1 }
            .mapTo(HashSet()) { it.single() }
    }

    /** True if a folded word alone is a cue or filler, so it is not taken for an artist or a search word. */
    fun isFunctionWord(key: String): Boolean = key in singleCues

    /** True if a folded word says nothing about which songs to pick. */
    fun isFiller(key: String): Boolean =
        cues.longestAt(listOf(key), 0)?.values?.all { it >= RequestCue.AND } == true

    private fun <T> table(phrases: (RequestVocabulary) -> List<Pair<List<String>, T>>): PhraseTable<T> =
        PhraseTable(REQUEST_VOCABULARIES.values.flatMap(phrases))

    private fun <T> words(list: String, value: T): List<Pair<List<String>, T>> =
        list.split(',').map { phrase(it) to value }

    /** Reads `number=phrase/phrase, …`. */
    private fun valued(list: String): List<Pair<List<String>, Int>> =
        list.split(',').filter { it.isNotBlank() }.flatMap { entry ->
            val number = entry.substringBefore('=').trim().toInt()
            entry.substringAfter('=').split('/').map { phrase(it) to number }
        }

    /** A phrase as the folded words of a request, keeping the mark that accepts any ending. */
    private fun phrase(text: String): List<String> = text.trim().split(' ').flatMap { part ->
        val open = part.endsWith(PhraseTable.ANY_ENDING)
        val words = NlpText.words(NlpText.normalize(if (open) part.dropLast(1) else part)).map(NlpText::fold)
        if (open && words.isNotEmpty()) words.dropLast(1) + (words.last() + PhraseTable.ANY_ENDING) else words
    }

    private const val FIRST_SPELLED_DECADE = 1950
}
