package com.pixel.player.data.playlist.nlp

import kotlin.math.max
import kotlin.math.min

/** How much music a request asks for in words: a number of songs, or else minutes. */
data class RequestedLength(val songs: Int? = null, val minutes: Int? = null)

/** What a run of words in a request stands for. */
internal sealed interface Meaning {
    class Artist(val names: Set<String>) : Meaning
    class Genre(val entries: List<GenreTaxonomy.Entry>) : Meaning

    /** A genre tag of the library that [GenreTaxonomy] has no entry for, or that is more specific. */
    class GenreTag(val tag: String) : Meaning
    class Mood(val moods: Set<MoodProfile>) : Meaning
    class Years(val range: IntRange) : Meaning
    data object Length : Meaning
    class Cue(val cue: RequestCue) : Meaning

    /** Not understood; searched for in titles, artists and albums. */
    data object Word : Meaning
}

/** The words from [start] until [end] of a request, and whether the user wants them left out. */
internal class RequestPart(val start: Int, val end: Int, val meaning: Meaning) {
    var excluded = false

    val cue: RequestCue? get() = (meaning as? Meaning.Cue)?.cue
    val isFiller: Boolean get() = cue.let { it != null && it >= RequestCue.AND }
}

/** The songs a "similar to …" request compares with, and the [parts] that name them. */
internal class Likeness(val parts: Set<RequestPart>, val artists: Set<String>, val songIds: Set<String>)

/**
 * Splits a normalized request into parts and finds out what each one means: first the names the
 * library knows, which may contain any other word ("No Doubt", "The 1975"), then years, lengths
 * and genres, then moods and the words of [RequestVocabulary]. Every word belongs to exactly one
 * part, and longer matches win over the words inside them.
 *
 * With [looseNames], words that mean nothing else may also be an artist's name with a typing
 * mistake or without its punctuation.
 */
internal class RequestReader(text: String, private val index: LibraryIndex, private val looseNames: Boolean = false) {
    val words = ArrayList<String>()

    /** The [words] as [NlpText.fold] leaves them, to look up vocabulary. */
    val keys = ArrayList<String>()
    val stems: List<String>
    private val aliasStems: List<String>

    /** What stands in the text before each word: spaces, punctuation or nothing. */
    private val gaps = ArrayList<String>()
    private val partOf: Array<RequestPart?>
    var length: RequestedLength? = null
        private set
    val parts: List<RequestPart>

    init {
        var previousEnd = 0
        for (range in NlpText.wordRanges(text)) {
            var gap = text.substring(previousEnd, range.first)
            for (word in cut(text.substring(range))) {
                words.add(word)
                keys.add(NlpText.fold(word))
                gaps.add(gap)
                gap = ""
            }
            previousEnd = range.last + 1
        }
        stems = words.map(NlpText::stem)
        aliasStems = words.map(GenreTaxonomy::aliasStem)
        partOf = arrayOfNulls(words.size)
        claimArtists()
        claimYears()
        claimLength()
        claimGenres()
        claimPhrases()
        parts = partOf.filterNotNull().distinct()
        markExcluded()
    }

    /** The text of [part] as it is searched for, one entry per word. */
    fun stemsOf(part: RequestPart): List<String> = stems.subList(part.start, part.end)

    // ---- Words ---------------------------------------------------------------------------------

    /**
     * Cuts a run of a script written without spaces at the names and vocabulary in it: "周杰伦的歌"
     * is 周杰伦, 的 and 歌. A run stays whole when the library has it as a word, or when nothing in it
     * but filler is understood. A single character left over is a particle and dropped.
     */
    private fun cut(run: String): List<String> {
        if (!NlpText.isUnspaced(run[0]) || index.knows(run)) return listOf(run)
        val pieces = ArrayList<String>()
        var understood = false
        var isComplete = true
        var leftFrom = 0
        fun keepLeftover(until: Int) {
            if (leftFrom == until) return
            val rest = run.substring(leftFrom, until)
            val isKnown = rest in NlpLexicon.unspacedWords
            if (!isKnown) isComplete = false
            if (isKnown || NlpText.letterCount(rest) > 1) pieces.add(rest)
        }
        var at = 0
        while (at < run.length) {
            val piece = knownPieceAt(run, at)
            if (piece == null) {
                at++
                continue
            }
            keepLeftover(until = at)
            pieces.add(piece)
            understood = understood || !NlpLexicon.isFiller(piece)
            // What follows a stem is its ending, not another word.
            at = if (piece in NlpLexicon.unspacedStems) run.length else at + piece.length
            leftFrom = at
        }
        keepLeftover(until = run.length)
        return if (pieces.isNotEmpty() && (understood || isComplete)) pieces else listOf(run)
    }

    private fun knownPieceAt(run: String, start: Int): String? {
        if (!NlpText.isSyllableStart(run, start)) return null
        for (end in run.length downTo start + 1) {
            if (!NlpText.isSyllableStart(run, end)) continue
            val piece = run.substring(start, end)
            // One Hangul syllable is part of too many other words to cut at.
            if (NlpText.letterCount(piece) == 1 && piece.length > 1) continue
            if (piece in index.unspacedWords || piece in NlpLexicon.unspacedWords) return piece
        }
        return null
    }

    // ---- Claiming words ------------------------------------------------------------------------

    private fun isFree(start: Int, end: Int): Boolean = (start until end).all { partOf[it] == null }

    /** Where the free words from [start] on stop. */
    private fun freeEnd(start: Int): Int {
        var end = start
        while (end < words.size && partOf[end] == null) end++
        return end
    }

    /** Where the free words right before [end] begin. */
    private fun freeStart(end: Int): Int {
        var start = end
        while (start > 0 && partOf[start - 1] == null) start--
        return start
    }

    private fun claim(start: Int, end: Int, meaning: Meaning) {
        val part = RequestPart(start, end, meaning)
        for (i in start until end) partOf[i] = part
    }

    private fun claimArtists() {
        for (match in index.artists.matches(words)) {
            // Within a longer request "all" or "for" is not the artist All or For.
            val isWord = match.end - match.start == 1 && words.size > 1 &&
                (NlpLexicon.isFunctionWord(keys[match.start]) || words[match.start].length < 2)
            if (!isWord && isFree(match.start, match.end)) claim(match.start, match.end, Meaning.Artist(match.artists))
        }
        for (i in words.indices) {
            if (partOf[i] != null || index.knows(stems[i])) continue
            val artists = index.artists.spelled(keys[i])
            if (artists.isNotEmpty() && !isVocabulary(i)) claim(i, i + 1, Meaning.Artist(artists))
        }
        if (looseNames) claimLooseArtists()
    }

    private fun claimLooseArtists() {
        for (size in min(MAX_LOOSE_NAME_WORDS, words.size) downTo 1) {
            for (start in 0..words.size - size) {
                val end = start + size
                if (!isFree(start, end) || (start until end).all(::isVocabulary)) continue
                val typed = keys.subList(start, end).joinToString("")
                val artists = index.artists.spelled(typed).ifEmpty { index.artists.misspelled(typed) }
                if (artists.isNotEmpty()) claim(start, end, Meaning.Artist(artists))
            }
        }
    }

    private fun isVocabulary(i: Int): Boolean = NlpLexicon.isFunctionWord(keys[i]) ||
        moodAt(i, i + 1) != null || GenreTaxonomy.namedAt(aliasStems, i, i + 1) != null

    private class YearMention(val start: Int, val end: Int, val range: IntRange, val isDecade: Boolean)

    private fun claimYears() {
        val mentions = ArrayList<YearMention>()
        var at = 0
        while (at < words.size) {
            val mention = if (partOf[at] == null) yearAt(at, mentions.lastOrNull()) else null
            if (mention == null) {
                at++
            } else {
                mentions.add(mention)
                at = mention.end
            }
        }
        var i = 0
        while (i < mentions.size) {
            val first = mentions[i]
            val last = mentions.getOrNull(i + 1)
            if (last != null && isSpan(first, last)) {
                val range = min(first.range.first, last.range.first)..max(first.range.last, last.range.last)
                val opening = beforeFillers(first.start) { NlpLexicon.yearBetween.longestEndingAt(keys, it, freeStart(it)) }
                    ?: beforeFillers(first.start) { NlpLexicon.boundsBeforeYear.longestEndingAt(keys, it, freeStart(it)) }
                claim(opening?.let { (at, match) -> at - match.length } ?: first.start, last.end, Meaning.Years(range))
                i += 2
            } else {
                claimBounded(first)
                i++
            }
        }
    }

    /** A year ("1995") or a decade ("90s", "90'lar", "años 90", "nineties") with its number at [at]. */
    private fun yearAt(at: Int, previous: YearMention?): YearMention? {
        NlpLexicon.decades.longestAt(keys, at, freeEnd(at))?.let { match ->
            val first = match.values.first()
            return YearMention(at, at + match.length, first..first + 9, isDecade = true)
        }
        val digits = keys[at].takeWhile { it in '0'..'9' }
        if (digits.length != 2 && digits.length != 4) return null
        val number = digits.toInt()
        val ending = keys[at].drop(digits.length)
        var start = at
        var end = at + 1
        var isDecade = false
        if (ending.isNotEmpty()) {
            if (NlpLexicon.decadeEndings.longestAt(listOf(ending), 0) == null) return null
            isDecade = true
        } else {
            val match = NlpLexicon.decadeEndings.longestAt(keys, end, freeEnd(end))
            if (match != null && isEndingAttached(end)) {
                end += match.length
                isDecade = true
            }
            val from = max(freeStart(at), previous?.end ?: 0)
            NlpLexicon.decadeOpenings.longestEndingAt(keys, at, from)?.let {
                start -= it.length
                isDecade = true
            }
            // "años 80 y 90", but not "80s and 90 minutes".
            if (previous != null && previous.isDecade && at - previous.end == 1 && isAnd(previous.end) &&
                NlpLexicon.lengthUnits.longestAt(keys, at + 1, freeEnd(at + 1)) == null
            ) isDecade = true
        }
        val isRound = number % 10 == 0
        val range = when {
            digits.length == 2 -> {
                if (!isDecade || !isRound) return null
                val first = number + if (number <= LAST_SHORT_DECADE_OF_2000S) 2000 else 1900
                first..first + 9
            }
            number !in FIRST_YEAR..LAST_YEAR -> return null
            isDecade && isRound -> number..number + 9
            else -> number..number
        }
        return YearMention(start, end, range, isDecade)
    }

    /** "90'lar", "50-an" and "50. léta", but not "90 an hour": short endings need more than a space. */
    private fun isEndingAttached(at: Int): Boolean {
        val gap = gaps[at]
        return gap.isEmpty() || gap.trim() in ENDING_JOINTS || (gap.isBlank() && keys[at].length >= MIN_LOOSE_ENDING)
    }

    private fun isAnd(at: Int): Boolean =
        NlpLexicon.cues.longestAt(keys, at, at + 1)?.values?.contains(RequestCue.AND) == true

    /** "1990 to 2000", "1990-2000", "between the 80s and 90s". */
    private fun isSpan(first: YearMention, last: YearMention): Boolean {
        if (first.end == last.start) return gaps[last.start].trim() in DASHES
        var isConnected = false
        var at = first.end
        while (at < last.start) {
            if (partOf[at] != null) return false
            val to = NlpLexicon.yearTo.longestAt(keys, at, last.start)
            when {
                to != null -> {
                    isConnected = true
                    at += to.length
                }
                NlpLexicon.isFiller(keys[at]) -> at++
                else -> return false
            }
        }
        return isConnected || beforeFillers(first.start) { NlpLexicon.yearBetween.longestEndingAt(keys, it, freeStart(it)) } != null
    }

    /** Claims a year or decade together with a "before", "after", "since" or "until" beside it. */
    private fun claimBounded(year: YearMention) {
        var start = year.start
        var end = year.end
        val before = beforeFillers(start) { NlpLexicon.boundsBeforeYear.longestEndingAt(keys, it, freeStart(it)) }
        val bound = if (before != null) {
            start = before.first - before.second.length
            before.second.values.first()
        } else {
            NlpLexicon.boundsAfterYear.longestAt(keys, end, freeEnd(end))?.let { match ->
                end += match.length
                match.values.first()
            }
        }
        val range = when (bound) {
            YearBound.BEFORE -> 1 until year.range.first
            YearBound.AFTER -> year.range.last + 1..Int.MAX_VALUE
            YearBound.SINCE -> year.range.first..Int.MAX_VALUE
            YearBound.UNTIL -> 1..year.range.last
            null -> year.range
        }
        claim(start, end, Meaning.Years(range))
    }

    /** Looks for a match ending at [end], or before up to two fillers there ("before the year 1990"). */
    private fun <T> beforeFillers(
        end: Int,
        find: (Int) -> PhraseTable.Match<T>?,
    ): Pair<Int, PhraseTable.Match<T>>? {
        for (at in end downTo max(0, end - MAX_FILLERS_BEFORE_YEAR)) {
            if (at < end && (partOf[at] != null || !NlpLexicon.isFiller(keys[at]))) return null
            find(at)?.let { return at to it }
        }
        return null
    }

    /** "30 songs", "50 rock songs", "two hours", "1.5 hours", "half an hour". */
    private fun claimLength() {
        var songs: Int? = null
        var minutes = 0.0
        var at = 0
        while (at < words.size) {
            if (partOf[at] != null) {
                at++
                continue
            }
            val duration = NlpLexicon.durations.longestAt(keys, at, freeEnd(at))
            if (duration != null) {
                minutes += duration.values.first()
                claim(at, at + duration.length, Meaning.Length)
                at += duration.length
                continue
            }
            val number = numberAt(at)
            if (number == null) {
                at++
                continue
            }
            val time = number.minutesWith(unitsAfter(number))
            if (time != null && time >= MIN_MINUTES) {
                minutes += time
                val end = number.end + (NlpLexicon.lengthUnits.longestAt(keys, number.end, freeEnd(number.end))
                    ?.length?.takeIf { number.attachedUnits == null } ?: 0)
                claim(at, end, Meaning.Length)
                at = end
                continue
            }
            val counted = if (songs == null) countedSongs(number) else null
            if (counted != null) {
                songs = counted.first
                claim(at, number.end, Meaning.Length)
                claim(counted.second.first, counted.second.last + 1, Meaning.Length)
            }
            at = number.end
        }
        length = when {
            songs != null -> RequestedLength(songs = songs.coerceIn(1, MAX_SONGS))
            minutes > 0 -> RequestedLength(minutes = minutes.toInt())
            else -> null
        }
    }

    /** A number ending before word [end]. [values] holds it by language, or under "" when written in digits. */
    private class Number(
        val end: Int,
        val values: Map<String, Double>,
        val attachedUnits: List<NlpLexicon.Worded<LengthUnit>>? = null,
    ) {
        fun valueIn(language: String): Double? = values[""] ?: values[language]

        fun minutesWith(units: List<NlpLexicon.Worded<LengthUnit>>): Double? = units.firstNotNullOfOrNull { unit ->
            when (unit.value) {
                LengthUnit.HOURS -> valueIn(unit.language)?.times(60)
                LengthUnit.MINUTES -> valueIn(unit.language)
                LengthUnit.SONGS -> null
            }
        }
    }

    private fun numberAt(at: Int): Number? {
        val digits = keys[at].takeWhile { it in '0'..'9' }
        if (digits.isEmpty()) {
            val match = NlpLexicon.numbers.longestAt(keys, at, freeEnd(at)) ?: return null
            return Number(at + match.length, match.values.associate { it.language to it.value.toDouble() })
        }
        if (digits.length > MAX_COUNT_DIGITS) return null
        val ending = keys[at].drop(digits.length)
        if (ending.isNotEmpty()) {
            val units = NlpLexicon.lengthUnits.longestAt(listOf(ending), 0)?.values ?: return null
            return Number(at + 1, mapOf("" to digits.toDouble()), units)
        }
        val hasDecimal = at + 1 < words.size && partOf[at + 1] == null && gaps[at + 1] in DECIMAL_POINTS && keys[at + 1].toIntOrNull() != null
        return if (hasDecimal) Number(at + 2, mapOf("" to "$digits.${keys[at + 1]}".toDouble()))
        else Number(at + 1, mapOf("" to digits.toDouble()))
    }

    private fun unitsAfter(number: Number): List<NlpLexicon.Worded<LengthUnit>> = number.attachedUnits
        ?: NlpLexicon.lengthUnits.longestAt(keys, number.end, freeEnd(number.end))?.values.orEmpty()

    /** How many songs [number] counts, with the words of "songs" a few words on: "50 best rock songs". */
    private fun countedSongs(number: Number): Pair<Int, IntRange>? {
        if (number.attachedUnits != null) return null
        for (at in number.end until min(words.size, number.end + MAX_WORDS_TO_UNIT)) {
            if (endsClause(gaps[at])) return null
            val part = partOf[at]
            if (part != null) {
                if (part.meaning is Meaning.Years) return null
                continue
            }
            val match = NlpLexicon.lengthUnits.longestAt(keys, at, freeEnd(at)) ?: continue
            val count = match.values.firstNotNullOfOrNull { unit ->
                if (unit.value == LengthUnit.SONGS) number.valueIn(unit.language)?.toInt() else null
            } ?: continue
            // "A song" and "one song" are a way of speaking; "1 song" is a number.
            val isCount = count >= if ("" in number.values) 1 else 2
            return if (isCount) count to (at until at + match.length) else null
        }
        return null
    }

    private fun claimGenres() {
        var at = 0
        while (at < words.size) {
            val end = freeEnd(at)
            val alias = GenreTaxonomy.namedAt(aliasStems, at, end)
            val tag = index.genreTags.longestAt(words, at, end)?.takeIf { addsToAlias(it, at, alias?.length ?: 0) }
            at = when {
                tag != null -> at + tag.length.also { claim(at, at + it, Meaning.GenreTag(tag.values.first())) }
                alias != null -> at + alias.length.also { claim(at, at + it, Meaning.Genre(alias.values)) }
                else -> at + 1
            }
        }
    }

    /** A library tag counts when it says more than the genre in it, and is not just a mood like "Chill Out". */
    private fun addsToAlias(tag: PhraseTable.Match<String>, start: Int, aliasLength: Int): Boolean {
        val end = start + tag.length
        if ((start until end).count { !NlpLexicon.isFiller(keys[it]) } <= aliasLength) return false
        var at = start
        while (at < end) {
            at += when {
                NlpLexicon.isFiller(keys[at]) -> 1
                else -> moodAt(at, end)?.first ?: return true
            }
        }
        return false
    }

    private fun claimPhrases() {
        var at = 0
        while (at < words.size) {
            if (partOf[at] != null) {
                at++
                continue
            }
            val end = freeEnd(at)
            val cue = NlpLexicon.cues.longestAt(keys, at, end)
            val mood = moodAt(at, end)
            val length = max(cue?.length ?: 0, mood?.first ?: 0)
            val cues = if (cue?.length == length) cue.values else emptyList()
            val controlling = cues.filter { it < RequestCue.AND }.minOrNull()
            val meaning = when {
                controlling != null -> Meaning.Cue(controlling)
                mood != null && mood.first == length -> Meaning.Mood(mood.second)
                cues.isNotEmpty() -> Meaning.Cue(cues.min())
                NlpText.letterCount(words[at]) < 2 -> Meaning.Cue(RequestCue.FILLER)
                else -> Meaning.Word
            }
            val next = at + max(1, length)
            claim(at, next, meaning)
            at = next
        }
    }

    /** The longest mood word or phrase starting at [start], as its number of words and its moods. */
    fun moodAt(start: Int, end: Int): Pair<Int, Set<MoodProfile>>? {
        val own = MoodProfile.triggers.longestAt(stems, start, end)
        val other = NlpLexicon.moods.longestAt(keys, start, end)
        val length = max(own?.length ?: 0, other?.length ?: 0)
        if (length == 0) return null
        val moods = HashSet<MoodProfile>()
        if (own?.length == length) moods.addAll(own.values)
        if (other?.length == length) moods.addAll(other.values)
        return length to moods
    }

    // ---- What is left out ----------------------------------------------------------------------

    private fun markExcluded() {
        var isExcluding = false
        var hasExcluded = false
        var onlyOne = false
        var isListed = false
        for ((i, part) in parts.withIndex()) {
            if (i > 0 && endsClause(gaps[part.start])) isExcluding = false
            when (part.cue) {
                RequestCue.EXCLUDE, RequestCue.EXCLUDE_ONE -> {
                    isExcluding = true
                    hasExcluded = false
                    onlyOne = part.cue == RequestCue.EXCLUDE_ONE
                }
                // With nothing before it, as in "hariç Drake", it can only mean what follows.
                RequestCue.EXCLUDE_BEFORE -> {
                    isExcluding = !excludeBefore(i)
                    hasExcluded = false
                    onlyOne = false
                }
                RequestCue.ONLY, RequestCue.TURN -> if (hasExcluded) isExcluding = false
                RequestCue.AND -> isListed = true
                RequestCue.LIKE, RequestCue.LIKE_BEFORE, RequestCue.FILLER -> Unit
                null -> {
                    if (part.meaning == Meaning.Length) continue
                    if (onlyOne && hasExcluded && !isListed && !hasComma(gaps[part.start])) isExcluding = false
                    part.excluded = isExcluding
                    hasExcluded = hasExcluded || isExcluding
                    isListed = false
                }
            }
        }
    }

    /** Excludes what stands right before part [cue]: one name or word, or the whole list it ends. */
    private fun excludeBefore(cue: Int): Boolean {
        var found = false
        var isList = false
        var i = cue - 1
        while (i >= 0) {
            while (i >= 0 && parts[i].cue == RequestCue.FILLER) i--
            if (i < 0 || !isTerm(parts[i]) || endsClause(gaps[parts[i + 1].start])) break
            // Unknown words next to each other are one name.
            do {
                parts[i].excluded = true
                i--
            } while (i >= 0 && parts[i].meaning == Meaning.Word && parts[i + 1].meaning == Meaning.Word && gaps[parts[i + 1].start].isBlank())
            found = true
            val followsComma = hasComma(gaps[parts[i + 1].start])
            if (i >= 0 && parts[i].cue == RequestCue.AND) {
                isList = true
                i--
            } else if (!(isList && followsComma)) {
                break
            }
        }
        return found
    }

    private fun isTerm(part: RequestPart): Boolean = part.cue == null && part.meaning != Meaning.Length

    private fun endsClause(gap: String): Boolean = gap.any { it in CLAUSE_ENDS }

    private fun hasComma(gap: String): Boolean = gap.any { it in COMMAS }

    // ---- Likeness ------------------------------------------------------------------------------

    /** The words after a "like" cue, or before one that follows its subject; null without a cue. */
    fun likenessWords(): List<String>? = parts.indexOfFirst { it.cue == RequestCue.LIKE || it.cue == RequestCue.LIKE_BEFORE }
        .takeIf { it >= 0 }
        ?.let { i ->
            if (parts[i].cue == RequestCue.LIKE) words.subList(parts[i].end, words.size) else words.subList(0, parts[i].start)
        }

    /**
     * What a "like …" request compares with: artists, else a song or album named in full, else an
     * artist named in part. Null when nothing in the library fits, so "I'd like happy songs" and
     * "songs like that" stay ordinary requests.
     */
    fun likeness(): Likeness? = parts.indices.firstNotNullOfOrNull { i ->
        when (parts[i].cue) {
            RequestCue.LIKE -> likenessTo(parts.subList(i + 1, parts.size))
            RequestCue.LIKE_BEFORE -> likenessTo(parts.subList(0, i).asReversed())
            else -> null
        }
    }

    /** [nearest] are the parts on the cue's subject side, the one next to the cue first. */
    private fun likenessTo(nearest: List<RequestPart>): Likeness? {
        val subject = nearest.dropWhile { it.isFiller }
        if (subject.isEmpty() || subject.first().excluded) return null
        val artists = subject.takeWhile { it.cue == RequestCue.AND || (it.meaning is Meaning.Artist && !it.excluded) }
            .filter { it.meaning is Meaning.Artist }
        if (artists.isNotEmpty()) {
            return Likeness(artists.toSet(), artists.flatMapTo(LinkedHashSet()) { (it.meaning as Meaning.Artist).names }, emptySet())
        }
        val clause = subject.takeWhile { it.cue != RequestCue.TURN && it.cue != RequestCue.EXCLUDE && it.cue != RequestCue.ONLY }
        for (name in listOf(subject, clause)) {
            if (name.all { it.isFiller || it.meaning is Meaning.Genre }) continue
            val songs = index.songsNamed(words.subList(name.minOf { it.start }, name.maxOf { it.end }).joinToString(" "))
            if (songs.isNotEmpty()) return Likeness(name.toSet(), emptySet(), songs)
        }
        val unknown = subject.takeWhile { it.meaning == Meaning.Word }
        val partial = index.artists.containing(unknown.map { words[it.start] })
        return if (partial.isEmpty()) null else Likeness(unknown.toSet(), partial, emptySet())
    }

    private companion object {
        const val FIRST_YEAR = 1900
        const val LAST_YEAR = 2099

        /** "20s" is the 2020s, "30s" the 1930s. */
        const val LAST_SHORT_DECADE_OF_2000S = 20
        const val MIN_LOOSE_ENDING = 3
        const val MAX_FILLERS_BEFORE_YEAR = 2
        const val MAX_LOOSE_NAME_WORDS = 5

        const val MAX_SONGS = 100
        const val MAX_COUNT_DIGITS = 3
        const val MAX_WORDS_TO_UNIT = 5

        /** Shorter times describe a song ("3 minute songs"), not a mix. */
        const val MIN_MINUTES = 10

        const val CLAUSE_ENDS = ";.!?\n；。！？؛؟"
        const val COMMAS = ",，、،"
        val DASHES = setOf("-", "–", "—", "−", "~")
        val ENDING_JOINTS = setOf("'", "’", "ʼ", "`", "´", "-", "–", ".")
        val DECIMAL_POINTS = setOf(".", ",")
    }
}
