package com.lostf1sh.pixelplayeross.data.playlist.importer

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlin.math.abs

/** How sure a match is: [EXACT] needs no review, [LIKELY] is worth a look, [NONE] found nothing. */
enum class MatchConfidence { EXACT, LIKELY, NONE }

data class ImportMatch(val song: Song?, val confidence: MatchConfidence)

/**
 * Finds the library song an [ImportEntry] names. Titles and artists are compared as
 * [PlaylistTextNormalizer] keys (no case, diacritics or "feat." credits), then without version
 * notes, then by edit distance among songs sharing a title word. The artist decides between
 * songs with the same title; album and duration break remaining ties.
 *
 * Builds its indexes once per library, so matching a long list stays fast.
 */
class PlaylistMatcher(library: List<Song>) {

    private class Candidate(
        val song: Song,
        val titleKey: String,
        val looseTitleKey: String,
        val artistKeys: Set<String>,
        val artistKey: String,
        val albumKey: String,
    )

    private val candidates = library.map { song ->
        val credits = buildSet {
            add(song.artist)
            song.artists.forEach { add(it.name) }
            song.albumArtist?.let(::add)
        }
        Candidate(
            song = song,
            titleKey = PlaylistTextNormalizer.titleKey(song.title),
            looseTitleKey = PlaylistTextNormalizer.looseTitleKey(song.title),
            artistKeys = credits.flatMapTo(HashSet()) { PlaylistTextNormalizer.artistKeys(it) },
            artistKey = PlaylistTextNormalizer.artistKey(song.artist),
            albumKey = PlaylistTextNormalizer.normalize(song.album),
        )
    }
    private val byTitle = candidates.groupBy { it.titleKey }
    private val byLooseTitle = candidates.groupBy { it.looseTitleKey }
    private val byWord: Map<String, List<Candidate>> = HashMap<String, MutableList<Candidate>>().apply {
        for (candidate in candidates) {
            for (word in candidate.looseTitleKey.split(' ').toSet()) {
                if (word.length >= MIN_WORD_LENGTH) getOrPut(word) { ArrayList() } += candidate
            }
        }
    }

    fun match(entry: ImportEntry): ImportMatch {
        val direct = best(entry)
        if (!entry.ambiguousOrder || entry.artist == null || direct.score >= EXACT_SCORE) return direct.toMatch()
        // "A - B" may be "Title - Artist"; keep whichever reading fits better.
        val swapped = best(entry.copy(title = entry.artist, artist = entry.title))
        return (if (swapped.score > direct.score) swapped else direct).toMatch()
    }

    private class Scored(val candidate: Candidate?, val score: Double, val titleScore: Double, val artistMatched: Boolean, val ambiguous: Boolean) {
        fun toMatch(): ImportMatch = when {
            candidate == null || score < LIKELY_SCORE || titleScore < MIN_TITLE_SCORE -> ImportMatch(null, MatchConfidence.NONE)
            score >= EXACT_SCORE && !ambiguous -> ImportMatch(candidate.song, MatchConfidence.EXACT)
            else -> ImportMatch(candidate.song, MatchConfidence.LIKELY)
        }
    }

    private fun best(entry: ImportEntry): Scored {
        val titleKey = PlaylistTextNormalizer.titleKey(entry.title)
        val looseKey = PlaylistTextNormalizer.looseTitleKey(entry.title)
        if (looseKey.isEmpty()) return Scored(null, 0.0, 0.0, false, false)
        val artistKeys = entry.artist?.let(PlaylistTextNormalizer::artistKeys).orEmpty()
        val artistKey = entry.artist?.let(PlaylistTextNormalizer::artistKey)
        val albumKey = entry.album?.let(PlaylistTextNormalizer::normalize)

        val pool = LinkedHashSet<Candidate>()
        byTitle[titleKey]?.let(pool::addAll)
        byLooseTitle[looseKey]?.let(pool::addAll)
        if (pool.isEmpty()) pool += fuzzyPool(looseKey)

        var best: Scored? = null
        var tiedArtists = HashSet<String>()
        for (candidate in pool) {
            val titleScore = when {
                candidate.titleKey == titleKey -> 1.0
                candidate.looseTitleKey == looseKey -> LOOSE_TITLE_SCORE
                // Lengths this far apart cannot reach MIN_TITLE_SCORE; skip the edit distance.
                abs(candidate.looseTitleKey.length - looseKey.length) >
                    maxOf(candidate.looseTitleKey.length, looseKey.length) * (1 - MIN_TITLE_SCORE) -> continue
                else -> PlaylistTextNormalizer.similarity(candidate.looseTitleKey, looseKey) * FUZZY_TITLE_FACTOR
            }
            val artistScore = if (artistKeys.isEmpty()) null else artistScore(candidate, artistKeys, artistKey)
            var score = if (artistScore == null) titleScore else TITLE_WEIGHT * titleScore + ARTIST_WEIGHT * artistScore
            if (albumKey != null && albumKey.isNotEmpty() && albumKey == candidate.albumKey) score += TIE_BREAK
            if (entry.durationMs != null && candidate.song.duration > 0 &&
                abs(entry.durationMs - candidate.song.duration) <= DURATION_TOLERANCE_MS
            ) score += TIE_BREAK
            val current = best
            if (current == null || score > current.score + 1e-9) {
                best = Scored(candidate, score, titleScore, artistScore == 1.0, false)
                tiedArtists = hashSetOf(candidate.artistKey)
            } else if (abs(score - current.score) <= 1e-9) {
                tiedArtists += candidate.artistKey
            }
        }
        val result = best ?: return Scored(null, 0.0, 0.0, false, false)
        // Without an artist, the same title by different artists needs the user to choose.
        val ambiguous = artistKeys.isEmpty() && tiedArtists.size > 1
        return Scored(result.candidate, result.score, result.titleScore, result.artistMatched, ambiguous)
    }

    private fun artistScore(candidate: Candidate, keys: Set<String>, wholeKey: String?): Double {
        if (keys.any { it in candidate.artistKeys } || (wholeKey != null && wholeKey == candidate.artistKey)) return 1.0
        if (keys.any { key -> candidate.artistKeys.any { it.length >= 3 && key.length >= 3 && (key in it || it in key) } }) {
            return PARTIAL_ARTIST_SCORE
        }
        val closest = keys.maxOfOrNull { key ->
            candidate.artistKeys.maxOfOrNull { PlaylistTextNormalizer.similarity(it, key) } ?: 0.0
        } ?: 0.0
        return if (closest >= MIN_FUZZY_ARTIST) closest * PARTIAL_ARTIST_SCORE else 0.0
    }

    /** Songs sharing the rarest words of [looseKey], for an edit-distance comparison. */
    private fun fuzzyPool(looseKey: String): Collection<Candidate> {
        val words = looseKey.split(' ').filter { it.length >= MIN_WORD_LENGTH }.distinct()
        val lists = words.mapNotNull { byWord[it] }.sortedBy { it.size }
        val pool = LinkedHashSet<Candidate>()
        for (list in lists) {
            if (pool.size + list.size > MAX_FUZZY_POOL && pool.isNotEmpty()) break
            list.asSequence().take(MAX_FUZZY_POOL).forEach(pool::add)
        }
        return pool
    }

    private companion object {
        const val EXACT_SCORE = 0.97
        const val LIKELY_SCORE = 0.72
        const val MIN_TITLE_SCORE = 0.75
        /** A version note apart ("Live", "Remastered"): worth a look unless album or length agree. */
        const val LOOSE_TITLE_SCORE = 0.93
        const val FUZZY_TITLE_FACTOR = 0.95
        const val TITLE_WEIGHT = 0.65
        const val ARTIST_WEIGHT = 0.35
        const val PARTIAL_ARTIST_SCORE = 0.8
        const val MIN_FUZZY_ARTIST = 0.8
        const val TIE_BREAK = 0.02
        const val DURATION_TOLERANCE_MS = 3_000L
        const val MIN_WORD_LENGTH = 2
        const val MAX_FUZZY_POOL = 300
    }
}
