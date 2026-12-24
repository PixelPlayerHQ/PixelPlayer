package com.pixel.player.data.playlist.nlp

import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.model.Song
import java.util.EnumMap
import kotlin.random.Random

/**
 * A song's measured acoustic "vibe vector", decoupled from any DB/Android type so the pure
 * `nlp` package stays dependency-free. Optional: this app performs no on-device audio
 * analysis, so callers typically pass no vibes and the engine falls back to genre-derived
 * energy. Only songs with a *complete* vector (no null feature) should get an entry.
 */
data class SongVibe(
    val energy: Float,
    val brightness: Float,
    val dynamics: Float,
    val percussiveness: Float,
)

/**
 * The heart of the offline playlist curator. Turns a free-text query into a ranked list of
 * song ids using a rule-based slot filler ([parse]) plus TF‑IDF-weighted scoring ([compose]).
 *
 * Design goals:
 *  - **Graceful degradation**: measured BPM and vibe inputs are optional; without them the
 *    engine scores on genre-derived energy and text/behavioral signals alone.
 *  - **Semantic reach without an LLM**: mood/intent is matched via stemmed synonyms and
 *    multi-word phrases ([MoodProfile], [RequestVocabulary]), so "tunes to lift weights to"
 *    triggers the workout profile even though the words "workout"/"gym" never appear.
 *  - **Accent/inflection tolerance**: both sides go through [NlpText.normalize] + stemming,
 *    so "melancólico" == "melancolico" and "relajantes" ~ "relajante".
 *  - **Rarity-aware weighting**: text matches are scaled by [LibraryIndex.termWeight] so a
 *    rare artist name outranks a common word like "love" in a title.
 *  - **Personalized sequencing**: explicit constraints stay hard; [OfflineMixRanker] adds
 *    listening affinity, playlist relationships, discovery, freshness and diversity.
 */
object PlaylistIntentEngine {

    // Structural weights (kept from the previous implementation).
    private const val DECADE_BONUS = 25.0
    private const val GENRE_BONUS = 30.0
    private const val EXACT_ARTIST_BONUS = 40.0

    /** Reward for a song sharing a named genre's super-family without an exact stem match (a
     *  "grunge" track for a "rock" query). Smaller than [GENRE_BONUS], which rewards exact hits. */
    private const val GENRE_FAMILY_BONUS = 18.0

    // Field base weights, multiplied by the term's rarity weight in (0, 1].
    private const val ARTIST_BASE = 15.0
    private const val TITLE_BASE = 10.0
    private const val ALBUM_BASE = 5.0

    // Mood extras that are not simple genre/behavior bonuses.
    private const val CHILL_LONG_DURATION_MS = 200_000L
    private const val CHILL_DURATION_BONUS = 3.0
    private const val WORKOUT_FAMILIARITY_MIN_PLAYS = 5
    private const val WORKOUT_FAMILIARITY_BONUS = 5.0

    /** Relevance of the songs a request names in full, above anything [scoreSong] can reach. */
    private const val NAMED_SONG_RELEVANCE = 1_000_000.0

    /**
     * Relevance between neighbors in a listening order such as "most played". One relevance band of
     * [OfflineMixRanker], so taste and variety decide only between songs that share a place.
     */
    private const val ORDER_STEP = 10.0

    /** How many of the most played or newest songs "not my most played" leaves out. */
    private const val EXCLUDED_ORDER_POOL = 50

    /** Cap for mixes that ask for a length of time. */
    private const val MAX_TIMED_SONGS = 100

    /** Stands in for songs whose length is unknown. */
    private const val TYPICAL_DURATION_MS = 210_000L

    // Tempo/energy scoring. Measured BPM (from embedded tags, when available) is trusted with a tight
    // gaussian; genre-derived energy is a coarse fallback with a wider curve and softer
    // weights. Both add a hard penalty when far off target so a query like "chillout @60bpm"
    // actively excludes high-energy songs instead of merely under-scoring them.
    private const val BPM_MATCH_MAX = 30.0
    private const val BPM_SIGMA = 18.0
    private const val BPM_MISMATCH_THRESHOLD = 45.0
    private const val BPM_MISMATCH_PENALTY = -20.0
    private const val GENRE_ENERGY_MATCH_MAX = 15.0
    private const val GENRE_ENERGY_SIGMA = 32.0
    private const val GENRE_ENERGY_MISMATCH_THRESHOLD = 55.0
    private const val GENRE_ENERGY_MISMATCH_PENALTY = -12.0

    /** BPM spanned by the full 0..1 genre-energy range on the UI's 60–180 slider scale. */
    private const val BPM_PER_ENERGY_UNIT = 120.0

    /**
     * [GENRE_ENERGY_SIGMA] expressed on the 0..1 genre-energy axis, so the reward curve a mood
     * applies to genre energy has exactly the same width as the one the BPM slider applies to
     * the derived pseudo-tempo. Derived rather than hand-tuned so the two cannot drift apart.
     */
    private const val GENRE_ENERGY_AXIS_SIGMA = GENRE_ENERGY_SIGMA / BPM_PER_ENERGY_UNIT

    // Measured acoustic vibe (optional caller-supplied data): proximity in the 4-feature 0..1 space to a matched
    // GENRE mood's target vector. Weighted in the same ballpark as GENRE_ENERGY_MATCH_MAX since
    // it replaces that coarse heuristic whenever a song has real vibe data. Beyond
    // VIBE_MISMATCH_THRESHOLD (Euclidean distance in the 0..1 feature space) it flips to a hard
    // penalty, mirroring bpmAffinity — otherwise the vibe path could only ever *reward*, so a
    // song whose measured vibe is the opposite of the mood would merely score ~0 instead of
    // being excluded, defeating the whole point of measuring it.
    private const val VIBE_MATCH_MAX = 15.0
    private const val VIBE_SIGMA = 0.5
    private const val VIBE_MISMATCH_THRESHOLD = 0.7
    private const val VIBE_MISMATCH_PENALTY = -25.0

    /** Penalty for songs whose genre energy sits outside a matched mood's acceptable band. */
    private const val MOOD_ENERGY_CONFLICT_PENALTY = -25.0

    /**
     * Ceiling on the summed, confidence-weighted mood bonus for a single song. Without a cap a
     * query naming several moods ("happy workout party") would let each matched profile add its
     * full [MoodProfile.bonus], swamping a more specific single-word query. Chosen to comfortably
     * exceed one strong single-mood hit (bonus 15-35 × strength up to 1.0) while still limiting
     * the combined total of several.
     */
    private const val MAX_TOTAL_MOOD_BONUS = 45.0

    /** Reward for sharing a genre stem with the resolved "similar to X" seed artist. */
    private const val SIMILARITY_GENRE_BONUS = 30.0

    /**
     * How sure a mood word or a whole phrase makes the engine of a mood, toward a cap of 1. A phrase
     * ("lift weights") is unambiguous; single words are weaker and add up, so two loosely related
     * ones ("energetic" + "fast") read as confidently as one phrase.
     */
    private const val MOOD_WORD_STRENGTH = 0.5
    private const val MOOD_PHRASE_STRENGTH = 1.0

    /**
     * Minimum [ConceptTable] weight before an inferred genre family is trusted. High, because
     * `queryGenreFamilies` drives a *hard* cross-family exclusion in [satisfies]: a wrong row
     * here does not merely misrank a mix, it empties one. Only consulted when the curated
     * aliases matched nothing at all.
     */
    private const val CONCEPT_FAMILY_MIN_WEIGHT = 0.6

    /** Minimum [ConceptTable] weight before an inferred mood is trusted. */
    private const val CONCEPT_MOOD_MIN_WEIGHT = 0.5

    /**
     * Ceiling on the trigger strength an *inferred* mood can reach, deliberately just under the
     * [MOOD_WORD_STRENGTH] of a curated word. Hand-curated vocabulary is evidence of
     * what the word means; a table row is an inference about it, and must never outrank one.
     */
    private const val CONCEPT_MOOD_STRENGTH = 0.45

    /**
     * UI-injected directives appended to the free-text prompt by MixComposerSheet.
     * Parsed into structured slots and stripped so their words never leak into text matching.
     */
    private val TARGET_BPM_DIRECTIVE = "\\[\\s*target\\s+bpm\\s*:\\s*(\\d+)[^\\]]*\\]".toRegex(RegexOption.IGNORE_CASE)
    private val TARGET_LENGTH_DIRECTIVE = "\\[\\s*target\\s+length\\s*:[^\\]]*\\]".toRegex(RegexOption.IGNORE_CASE)
    private val TEXT_BPM = "\\b(\\d{2,3})\\s*bpm\\b".toRegex(RegexOption.IGNORE_CASE)

    /** Structured interpretation of a query against a specific library. */
    data class ParsedQuery(
        val normalizedQuery: String,
        /** Explicit tempo target from the UI's energy control, or a tempo written in the request. */
        val targetBpm: Float? = null,
        /** Natural-language BPM is measured tempo; the UI directive is an energy control. */
        val requiresMeasuredBpm: Boolean = false,
        /** "30 songs" or "two hours", unless the composer's own length control was used. */
        val requestedLength: RequestedLength? = null,
        val contentStems: Set<String> = emptySet(),
        /** Per-term rarity weight in (0, 1], resolved from the library at parse time. */
        val termWeights: Map<String, Double> = emptyMap(),
        /** True when a song needs to match some of [contentStems] or a mood to be relevant. */
        val hasTextSignal: Boolean = false,
        /** Requested years; a song from any of them fits. */
        val yearRanges: List<IntRange> = emptyList(),
        val excludedYearRanges: List<IntRange> = emptyList(),
        val matchedGenreStems: Set<String> = emptySet(),
        /** Per-mood trigger confidence in `[0, 1]`. */
        val moodStrengths: Map<MoodProfile, Double> = emptyMap(),
        /** Moods the user asked for in words. Moods that a named genre implies are preferences only. */
        val requiredMoods: Set<MoodProfile> = emptySet(),
        val excludedMoods: Set<MoodProfile> = emptySet(),
        /** Stems from negated scopes, assigned to exclusions rather than positive rewards. */
        val negatedStems: Set<String> = emptySet(),
        /** Negated free text after resolved artist/genre spans have been assigned typed slots. */
        val lexicalNegatedStems: Set<String> = emptySet(),
        /** When the user asked for songs *like* an artist: the keys of that artist's credits. */
        val seedArtists: Set<String> = emptySet(),
        /** When the user asked for songs like a song or album: its songs. */
        val seedSongIds: Set<String> = emptySet(),
        /** Genre stems shared across the [seedArtists]' catalog, for the similarity bonus. */
        val similarSeedGenreStems: Set<String> = emptySet(),
        /** What a "like …" request compares with, as its words without spaces; may name a playlist. */
        val likenessKey: String? = null,
        /** Genre super-families the user explicitly named ("rock", "phonk"); drives family reward
         *  and cross-family exclusion. Empty for mood/free-text-only queries. */
        val queryGenreFamilies: Set<GenreFamily> = emptySet(),
        /** Exact local artist identities, as alternatives within a required artist slot. */
        val requiredArtists: Set<String> = emptySet(),
        val excludedArtists: Set<String> = emptySet(),
        /** Concrete genre alternatives, evaluated using genre metadata alone. */
        val requiredGenres: Set<GenreTaxonomy.Entry> = emptySet(),
        val excludedGenres: Set<GenreTaxonomy.Entry> = emptySet(),
        /** Alternatives to [requiredGenres] that name one of the library's own tags. */
        val requiredGenreTags: Set<String> = emptySet(),
        val excludedGenreTags: Set<String> = emptySet(),
        val strictSelection: Boolean = false,
        val requiredTextStems: Set<String> = emptySet(),
        /** Songs whose title or album is the whole request. They lead the mix. */
        val namedSongIds: Set<String> = emptySet(),
    ) {
        val moods: Set<MoodProfile> get() = moodStrengths.keys

        /** The normalized name of the artist a "like …" request compares with. */
        val similarToArtist: String? get() = seedArtists.firstOrNull()

        val namesGenre: Boolean get() = requiredGenres.isNotEmpty() || requiredGenreTags.isNotEmpty()

        /**
         * True when only songs that score count as matches. Named artists, genres and years are
         * checked one by one, so there a mood or title word only decides the order.
         */
        val needsPositiveScore: Boolean
            get() = !namesGenre && requiredArtists.isEmpty() && yearRanges.isEmpty() &&
                (hasTextSignal || hasEnergySignal ||
                    MoodProfile.FAVORITES in moods || MoodProfile.DISCOVERY in moods)

        /** True when the query expresses a tempo/energy preference, explicit or via mood. */
        val hasEnergySignal: Boolean
            get() = targetBpm != null || moods.any { it.kind == MoodKind.GENRE }

        /** The tempo the query is aiming for: explicit slider first, then mood implication. */
        val effectiveTargetBpm: Float?
            get() = targetBpm ?: moods.mapNotNull { it.preferredBpm }.let { prefs ->
                if (prefs.isEmpty()) null else prefs.sum() / prefs.size
            }
    }

    /**
     * Extracts decade, genre, mood, tempo and free-text slots from [query]. Pure and side-effect
     * free. [conceptTable] generalizes the curated vocabulary to words nobody listed; the default
     * empty table reproduces the hand-written behavior exactly.
     */
    fun parse(
        query: String,
        index: LibraryIndex,
        conceptTable: ConceptTable = ConceptTable.EMPTY,
    ): ParsedQuery = parse(query, index, conceptTable, looseNames = false)

    private fun parse(query: String, index: LibraryIndex, conceptTable: ConceptTable, looseNames: Boolean): ParsedQuery {
        // Structured directives come out first so "target"/"bpm"/"60" never pollute the
        // free-text terms (they used to score as ordinary words and break mood detection).
        val freeTextQuery = query
            .replace(TARGET_BPM_DIRECTIVE, " ")
            .replace(TARGET_LENGTH_DIRECTIVE, " ")
        val textBpm = TEXT_BPM.find(freeTextQuery)?.groupValues?.get(1)?.toFloatOrNull()
        val normalizedQuery = NlpText.normalize(freeTextQuery.replace(TEXT_BPM, " ")).trim()
        val base = ParsedQuery(
            normalizedQuery = normalizedQuery,
            // A tempo explicitly written by the user takes precedence over the energy control.
            targetBpm = (textBpm ?: TARGET_BPM_DIRECTIVE.find(query)?.groupValues?.get(1)?.toFloatOrNull())
                ?.takeIf { it in 20f..400f },
            requiresMeasuredBpm = textBpm != null,
        )
        if (normalizedQuery.isEmpty()) return base

        val reader = RequestReader(normalizedQuery, index, looseNames)
        val parts = reader.parts
        val requestKey = NlpText.wordKey(normalizedQuery)
        val namesOnlyGenres = parts.all { it.meaning is Meaning.Genre || it.meaning is Meaning.GenreTag }
        val isArtist = parts.singleOrNull()?.meaning is Meaning.Artist
        val namedSongs = if (namesOnlyGenres || isArtist) emptySet() else index.songsNamed(requestKey)
        if (isTitle(parts, namedSongs, requestKey, index)) {
            val stems = titleStems(reader)
            return base.copy(
                contentStems = stems,
                termWeights = stems.associateWith(index::termWeight),
                hasTextSignal = true,
                namedSongIds = namedSongs,
            )
        }

        val likeness = reader.likeness()
        val terms = parts.filter { it.cue == null && it.meaning != Meaning.Length && it !in likeness?.parts.orEmpty() }
        val (unwanted, wanted) = terms.partition { it.excluded }
        val strictSelection = parts.any { it.cue == RequestCue.ONLY }
        // "Something like Radiohead" is about other artists, even when the request names one more.
        val seedArtists = likeness?.artists.orEmpty()
        val requiredArtists = if (seedArtists.isEmpty()) artistsOf(wanted) else emptySet()

        // Ordinary music words double as act names - Train, Jungle, Alone. When the query names an
        // artist in this library the user is naming something, not describing a vibe, so the table
        // stands down completely: an inference here would hide the very song they asked for, and it
        // would do so through *either* axis (a family exclusion, or a mood's energy band). Curated
        // aliases are untouched by this - "metal" is the user naming a genre even if some band is
        // called Metal Church.
        val concepts = if (requiredArtists.isNotEmpty()) ConceptTable.EMPTY else conceptTable
        val unknownWords = wanted.filter { it.meaning == Meaning.Word }
        val inferred = unknownWords.mapNotNull { part ->
            concepts.lookup(reader.words[part.start])?.let { part to it }
        }.toMap()

        val moodStrengths = curatedMoods(wanted, reader)
        val requiredMoods = wanted.flatMapTo(HashSet()) { (it.meaning as? Meaning.Mood)?.moods.orEmpty() }
        for (concept in inferred.values) {
            for ((mood, weight) in concept.moods) {
                if (weight < CONCEPT_MOOD_MIN_WEIGHT) continue
                // Max, not sum: several inferred words are still only an inference.
                moodStrengths[mood] = maxOf(moodStrengths[mood] ?: 0.0, weight * CONCEPT_MOOD_STRENGTH)
                requiredMoods.add(mood)
            }
        }

        val requiredGenres = genresOf(wanted)
        val requiredGenreTags = genreTagsOf(wanted)
        // Curated aliases first, and they win outright. The table is consulted only where they
        // left a hole. A union of inferred families is fine: a broader set is a *weaker* exclusion,
        // so an ambiguous word errs toward permissiveness.
        val namedFamilies = requiredGenres.mapTo(HashSet()) { it.family }
        wanted.filter { it.meaning is Meaning.Mood }.forEach { part ->
            for (i in part.start until part.end) {
                GenreTaxonomy.familyNamedBy(GenreTaxonomy.aliasStem(reader.words[i]))?.let(namedFamilies::add)
            }
        }
        val queryGenreFamilies = if (namedFamilies.isNotEmpty() || requiredGenreTags.isNotEmpty()) namedFamilies else {
            inferred.values.flatMapTo(HashSet()) { concept ->
                concept.families.filterValues { it >= CONCEPT_FAMILY_MIN_WEIGHT }.keys
            }
        }

        val excludedMoodParts = unwanted.filter { it.meaning is Meaning.Mood }
        // "No dance" and "not too heavy" mean the genre: every energetic genre would be too much.
        val genreOfMoodPart = excludedMoodParts.mapNotNull { part ->
            GenreTaxonomy.excludedBy(GenreTaxonomy.aliasStem(reader.words[part.start]))
                ?.takeIf { part.end - part.start == 1 }?.let { part to it }
        }.toMap()
        val excludedNames = unwanted.filter { it.meaning == Meaning.Word && !index.knows(reader.stems[it.start]) }
            .associateWith { part ->
                index.artists.spelled(reader.keys[part.start]).ifEmpty { index.artists.misspelled(reader.keys[part.start]) }
            }
        val excludedWords = unwanted.filter { part ->
            excludedNames[part].isNullOrEmpty() && when (val meaning = part.meaning) {
                Meaning.Word -> true
                is Meaning.Mood -> part.end - part.start == 1 && part !in genreOfMoodPart &&
                    meaning.moods.any { it.kind == MoodKind.GENRE }
                else -> false
            }
        }

        val contentStems = wanted.flatMapTo(HashSet()) { contentStemsOf(it, reader) }
        return base.copy(
            requestedLength = reader.length.takeUnless { TARGET_LENGTH_DIRECTIVE.containsMatchIn(query) },
            contentStems = contentStems,
            termWeights = contentStems.associateWith(index::termWeight),
            // With an exclusion the request already says something, so words that no song has are
            // taken for filler; without one they may be a name the library does not have.
            hasTextSignal = if (unwanted.isEmpty()) contentStems.isNotEmpty() else contentStems.any(index::knows),
            yearRanges = joinBounds(yearsOf(wanted)),
            excludedYearRanges = yearsOf(unwanted),
            matchedGenreStems = wanted.filter { it.meaning !is Meaning.Artist && it.meaning !is Meaning.Years }
                .flatMap { reader.words.subList(it.start, it.end) }
                .map(GenreTaxonomy::aliasStem).filterTo(HashSet()) { it in index.knownGenreStems },
            moodStrengths = moodStrengths,
            requiredMoods = requiredMoods,
            excludedMoods = (excludedMoodParts - genreOfMoodPart.keys)
                .flatMapTo(HashSet()) { (it.meaning as Meaning.Mood).moods },
            negatedStems = unwanted.flatMapTo(HashSet()) { reader.stemsOf(it) },
            lexicalNegatedStems = excludedWords.flatMapTo(HashSet()) { reader.stemsOf(it) },
            seedArtists = seedArtists,
            seedSongIds = likeness?.songIds.orEmpty(),
            similarSeedGenreStems = if (seedArtists.isEmpty()) emptySet() else {
                index.songs.filter { song -> song.artistNames.any { it in seedArtists } }
                    .flatMapTo(HashSet()) { it.genreStems }
            },
            likenessKey = reader.likenessWords()?.joinToString(""),
            queryGenreFamilies = queryGenreFamilies,
            requiredArtists = requiredArtists,
            excludedArtists = artistsOf(unwanted) + excludedNames.values.flatten(),
            requiredGenres = requiredGenres,
            excludedGenres = genresOf(unwanted) + genreOfMoodPart.values,
            requiredGenreTags = requiredGenreTags,
            excludedGenreTags = genreTagsOf(unwanted),
            strictSelection = strictSelection,
            requiredTextStems = if (!strictSelection) emptySet() else {
                unknownWords.filter { it !in inferred }.flatMapTo(HashSet()) { reader.stemsOf(it) }
            },
            namedSongIds = namedSongs,
        )
    }

    /**
     * True when the request is a title to look up rather than a description. A title made only of
     * words the engine understands ("Happy", "Party") stays a description that the song leads.
     */
    private fun isTitle(parts: List<RequestPart>, namedSongs: Set<String>, key: String, index: LibraryIndex): Boolean {
        val excludes = parts.any {
            it.cue == RequestCue.EXCLUDE || it.cue == RequestCue.EXCLUDE_ONE || it.cue == RequestCue.EXCLUDE_BEFORE
        }
        if (namedSongs.isNotEmpty()) {
            return excludes || parts.any { it.meaning == Meaning.Word } || parts.all { it.cue != null }
        }
        // "Never gonna give" is the start of a title: it excludes nothing the engine knows.
        return excludes && parts.size > 1 && parts.none { it.excluded && it.meaning != Meaning.Word } &&
            index.quotesTitle(key)
    }

    private fun titleStems(reader: RequestReader): Set<String> {
        val words = reader.words.indices.filter { reader.words[it].length > 1 }
        val distinctive = words.filterNot { NlpLexicon.isFunctionWord(reader.keys[it]) }
        return distinctive.ifEmpty { words }.mapTo(HashSet()) { reader.stems[it] }
    }

    private fun artistsOf(parts: List<RequestPart>): Set<String> =
        parts.flatMapTo(HashSet()) { (it.meaning as? Meaning.Artist)?.names.orEmpty() }

    private fun genresOf(parts: List<RequestPart>): Set<GenreTaxonomy.Entry> =
        parts.flatMapTo(HashSet()) { (it.meaning as? Meaning.Genre)?.entries.orEmpty() }

    private fun genreTagsOf(parts: List<RequestPart>): Set<String> =
        parts.mapNotNullTo(HashSet()) { (it.meaning as? Meaning.GenreTag)?.tag }

    private fun yearsOf(parts: List<RequestPart>): List<IntRange> =
        parts.mapNotNull { (it.meaning as? Meaning.Years)?.range }

    /** "After 1980 and before 1990" is one stretch of years, while "80s and 90s" are alternatives. */
    private fun joinBounds(ranges: List<IntRange>): List<IntRange> {
        val from = ranges.filter { it.last == Int.MAX_VALUE }.maxOfOrNull { it.first } ?: return ranges
        val until = ranges.filter { it.first == 1 }.minOfOrNull { it.last } ?: return ranges
        if (from > until) return ranges
        return ranges.filter { it.last != Int.MAX_VALUE && it.first != 1 } + listOf(from..until)
    }

    /** Words to look for in titles, artists and albums. Listening habits are not such words. */
    private fun contentStemsOf(part: RequestPart, reader: RequestReader): List<String> {
        val meaning = part.meaning
        if (meaning is Meaning.Years || (meaning is Meaning.Mood && meaning.moods.none { it.kind == MoodKind.GENRE })) return emptyList()
        return (part.start until part.end)
            .filter { reader.words[it].length > 1 && !NlpLexicon.isFunctionWord(reader.keys[it]) }
            .map { reader.stems[it] }
    }

    /** Moods the user named, and the ones a named genre implies ("jazz" is calm). */
    private fun curatedMoods(wanted: List<RequestPart>, reader: RequestReader): MutableMap<MoodProfile, Double> {
        val strengths = EnumMap<MoodProfile, Double>(MoodProfile::class.java)
        val heard = HashSet<List<String>>()
        for (part in wanted) {
            if (part.meaning !is Meaning.Mood && part.meaning !is Meaning.Genre) continue
            var at = part.start
            while (at < part.end) {
                val (length, moods) = reader.moodAt(at, part.end) ?: (1 to emptySet<MoodProfile>())
                if (heard.add(reader.stems.subList(at, at + length))) {
                    val strength = if (length > 1) MOOD_PHRASE_STRENGTH else MOOD_WORD_STRENGTH
                    for (mood in moods) strengths[mood] = ((strengths[mood] ?: 0.0) + strength).coerceAtMost(1.0)
                }
                at += length
            }
        }
        return strengths
    }

    /** The songs of a mix in order, and the reading of the request that produced them. */
    class Composition(val songIds: List<String>, val parsed: ParsedQuery)

    /** What is known about the songs of a library besides their tags. */
    private class Library(
        val index: LibraryIndex,
        val engagements: Map<String, SongEngagementStats>,
        val bpm: Map<String, Float> = emptyMap(),
        val vibes: Map<String, SongVibe> = emptyMap(),
    )

    private class Selection(
        val parsed: ParsedQuery,
        val seedIds: Set<String>,
        val candidates: List<OfflineMixRanker.Candidate>,
    )

    /** [compose] for callers that only need the song ids. */
    fun generate(
        query: String,
        minLength: Int,
        maxLength: Int,
        index: LibraryIndex,
        engagements: Map<String, SongEngagementStats>,
        random: Random = Random.Default,
        bpmBySongId: Map<String, Float> = emptyMap(),
        vibeBySongId: Map<String, SongVibe> = emptyMap(),
        context: MixContext = MixContext(),
        weights: MixWeights = MixWeights(),
        concepts: ConceptTable = ConceptTable.EMPTY,
    ): List<String> = compose(
        query, minLength, maxLength, index, engagements, random, bpmBySongId, vibeBySongId, context, weights, concepts,
    ).songIds

    /**
     * Produces an ordered mix for [query]. A length written in the request replaces [minLength] and
     * [maxLength]. Fixed inputs, context and [random] seed reproduce both selection and sequencing;
     * ordinary calls vary within the relevant candidate pool.
     */
    fun compose(
        query: String,
        minLength: Int,
        maxLength: Int,
        index: LibraryIndex,
        engagements: Map<String, SongEngagementStats>,
        random: Random = Random.Default,
        bpmBySongId: Map<String, Float> = emptyMap(),
        vibeBySongId: Map<String, SongVibe> = emptyMap(),
        context: MixContext = MixContext(),
        weights: MixWeights = MixWeights(),
        concepts: ConceptTable = ConceptTable.EMPTY,
    ): Composition {
        val library = Library(index, engagements, bpmBySongId, vibeBySongId)
        val selection = select(query, library, context, weights, concepts)
        val length = selection.parsed.requestedLength
        val count = length?.songs ?: if (length?.minutes != null) MAX_TIMED_SONGS else {
            targetSize(selection.candidates.size, minLength, maxLength, random, weights.maxTracks)
        }
        val songIds = OfflineMixRanker.rank(
            selection.candidates, index, engagements, count, random,
            bpmBySongId, vibeBySongId, context.copy(seedIds = selection.seedIds), weights,
        )
        return Composition(
            songIds = length?.minutes?.let { fitDuration(songIds, it, index) } ?: songIds,
            parsed = selection.parsed,
        )
    }

    /** True when [compose] would find songs for [query]. Reads the request but ranks nothing. */
    fun canMix(
        query: String,
        index: LibraryIndex,
        engagements: Map<String, SongEngagementStats>,
        concepts: ConceptTable = ConceptTable.EMPTY,
    ): Boolean = select(query, Library(index, engagements), MixContext(), MixWeights(), concepts).candidates.isNotEmpty()

    /** The first songs of [ids] that last [minutes] together, the last one running over. */
    private fun fitDuration(ids: List<String>, minutes: Int, index: LibraryIndex): List<String> {
        val wanted = ids.toHashSet()
        val durations = HashMap<String, Long>(ids.size)
        for (indexed in index.songs) {
            if (indexed.song.id in wanted) durations[indexed.song.id] = indexed.song.duration
        }
        val target = minutes * 60_000L
        var total = 0L
        return ids.takeWhile { id ->
            val fits = total < target
            total += durations[id]?.takeIf { it > 0 } ?: TYPICAL_DURATION_MS
            fits
        }
    }

    /** The songs that fit [query], reading its unknown words as misspelled artists when none do. */
    private fun select(
        query: String, library: Library, context: MixContext, weights: MixWeights, concepts: ConceptTable,
    ): Selection {
        val parsed = parse(query, library.index, concepts)
        val selection = selectFor(parsed, library, context, weights)
        if (selection.candidates.isNotEmpty()) return selection
        val reread = parse(query, library.index, concepts, looseNames = true)
        return if (reread == parsed) selection else selectFor(reread, library, context, weights)
    }

    private fun selectFor(parsed: ParsedQuery, library: Library, context: MixContext, weights: MixWeights): Selection {
        // A genre tag says little about one song's mood, so "sad pop" is the saddest pop there is,
        // not pop whose tag is also a sad one.
        val selection = selectFor(parsed, library, context, weights, requiresMood = !parsed.namesGenre)
        if (selection.candidates.isNotEmpty() || parsed.requiredArtists.isEmpty() || parsed.namesGenre) return selection
        return selectFor(parsed, library, context, weights, requiresMood = false)
    }

    private fun selectFor(
        parsed: ParsedQuery, library: Library, context: MixContext, weights: MixWeights, requiresMood: Boolean,
    ): Selection {
        val songs = library.index.songs
        val seedIds = context.seedIds.ifEmpty {
            if (parsed.seedArtists.isEmpty()) parsed.seedSongIds
            else songs.filter { song -> song.artistNames.any { it in parsed.seedArtists } }.mapTo(HashSet()) { it.song.id }
        }
        val leftOut = parsed.excludedMoods.flatMapTo(HashSet()) { topIds(it.kind, library) }

        // Eligibility precedes ranking: all required slots need evidence. An incidental title
        // hit, favorite, playlist relationship or high mood score cannot replace another slot.
        val scored = ArrayList<OfflineMixRanker.Candidate>()
        for (indexed in songs) {
            if (indexed.song.id in seedIds) continue
            if (indexed.song.id in parsed.namedSongIds) {
                scored.add(OfflineMixRanker.Candidate(indexed, NAMED_SONG_RELEVANCE))
                continue
            }
            if (indexed.song.id in leftOut || !satisfies(indexed, parsed, library, requiresMood)) continue
            val score = scoreSong(indexed, parsed, library)
            if (!parsed.needsPositiveScore || seedIds.isNotEmpty() || score > 0.0) {
                scored.add(OfflineMixRanker.Candidate(indexed, score))
            }
        }

        val candidates = if (seedIds.isEmpty()) inListeningOrder(scored, parsed, library) else {
            val seedSongs = songs.filter { it.song.id in seedIds }.take(weights.maxSeeds)
            val neighbors = context.playlists.filter { playlist -> playlist.any { it in seedIds } }.flatten().toSet()
            scored.filter { candidate ->
                candidate.indexed.song.id in neighbors || seedSongs.any {
                    OfflineMixRanker.similarity(candidate.indexed, it, library.bpm, library.vibes, weights.similarity) >=
                        weights.minimumSeedSimilarity
                }
            }
        }
        return Selection(parsed, seedIds, candidates)
    }

    /**
     * For "most played", "recently played" and "recently added": [candidates] by that order alone.
     * Their other scores already decided which songs fit.
     */
    private fun inListeningOrder(
        candidates: List<OfflineMixRanker.Candidate>, parsed: ParsedQuery, library: Library,
    ): List<OfflineMixRanker.Candidate> {
        val kind = parsed.moods.firstOrNull { isOrder(it.kind) }?.kind ?: return candidates
        val places = candidates.mapTo(HashSet()) { orderOf(it.indexed.song, kind, library) }.sorted()
        return candidates.map { candidate ->
            if (candidate.relevance == NAMED_SONG_RELEVANCE) return@map candidate
            candidate.copy(relevance = places.binarySearch(orderOf(candidate.indexed.song, kind, library)) * ORDER_STEP)
        }
    }

    private fun isOrder(kind: MoodKind): Boolean =
        kind == MoodKind.MOST_PLAYED || kind == MoodKind.RECENTLY_PLAYED || kind == MoodKind.RECENT

    /** A song's place in a listening order: higher comes first, 0 means it has none. */
    private fun orderOf(song: Song, kind: MoodKind, library: Library): Long = when (kind) {
        MoodKind.MOST_PLAYED -> library.engagements[song.id]?.playCount?.toLong() ?: 0L
        MoodKind.RECENTLY_PLAYED -> library.engagements[song.id]?.lastPlayedTimestamp ?: 0L
        MoodKind.RECENT -> song.dateAdded
        else -> 0L
    }

    /** The songs "not my most played" and "not recently added" mean. */
    private fun topIds(kind: MoodKind, library: Library): List<String> {
        if (!isOrder(kind)) return emptyList()
        return library.index.songs.map { it.song }.filter { orderOf(it, kind, library) > 0 }
            .sortedByDescending { orderOf(it, kind, library) }.take(EXCLUDED_ORDER_POOL).map { it.id }
    }

    private fun satisfies(song: IndexedSong, query: ParsedQuery, library: Library, requiresMood: Boolean): Boolean {
        val year = song.song.year
        if (query.yearRanges.isNotEmpty() && query.yearRanges.none { year in it }) return false
        if (query.excludedYearRanges.isNotEmpty() && (year <= 0 || query.excludedYearRanges.any { year in it })) return false
        if (query.requiredArtists.isNotEmpty() && song.artistNames.none { it in query.requiredArtists }) return false
        if (query.excludedArtists.isNotEmpty() &&
            (song.artistNames.isEmpty() || song.artistNames.any { it in query.excludedArtists })) return false
        if (query.excludedGenres.isNotEmpty() &&
            (song.genreFamily == null || query.excludedGenres.any { GenreTaxonomy.matchesGenre(song.evidenceGenre, it) })) return false
        if (query.excludedGenreTags.isNotEmpty() &&
            (song.evidenceGenre.isEmpty() || query.excludedGenreTags.any { GenreTaxonomy.containsTag(song.evidenceGenre, it) })) return false
        if (query.lexicalNegatedStems.any { it in song.artistStems || it in song.titleStems ||
                it in song.albumStems || it in song.genreStems }) return false
        // "only rock" is a claim about the files themselves, so a strict request accepts just the
        // song's own tag; otherwise a genre inherited from its artist is evidence enough.
        val genreEvidence = if (query.strictSelection) song.normalizedGenre else song.evidenceGenre
        if (query.namesGenre && query.requiredGenres.none { GenreTaxonomy.matchesGenre(genreEvidence, it) } &&
            query.requiredGenreTags.none { GenreTaxonomy.containsTag(genreEvidence, it) }) return false
        if (query.requiredTextStems.any { it !in song.titleStems && it !in song.albumStems &&
                (song.artistNames.isEmpty() || it !in song.artistStems) }) return false
        // Even an inferred family needs actual genre evidence, rather than a coincidental title.
        if (query.queryGenreFamilies.isNotEmpty() && song.genreFamily !in query.queryGenreFamilies) return false
        val measuredBpm = library.bpm[song.song.id]?.takeIf { it.isFinite() && it in 20f..400f }
        if (query.targetBpm != null) {
            val tempo = measuredBpm?.toDouble() ?: if (!query.requiresMeasuredBpm) {
                song.genreEnergy?.let(::genreEnergyToBpm)
            } else null
            val tolerance = if (measuredBpm != null) BPM_MISMATCH_THRESHOLD else GENRE_ENERGY_MISMATCH_THRESHOLD
            if (tempo == null || kotlin.math.abs(tempo - query.targetBpm) > tolerance) return false
        }
        val stats = library.engagements[song.song.id]
        val playCount = stats?.playCount ?: 0
        val vibe = validVibe(library.vibes[song.song.id])
        return query.requiredMoods.all { mood ->
            when (mood.kind) {
                MoodKind.GENRE -> fitsMood(song, mood, vibe, measuredBpm, requiresMood)
                MoodKind.FAVORITES -> !query.strictSelection || song.song.isFavorite
                MoodKind.DISCOVERY -> !query.strictSelection || playCount == 0
                MoodKind.MOST_PLAYED -> playCount > 0
                MoodKind.RECENTLY_PLAYED -> (stats?.lastPlayedTimestamp ?: 0L) > 0L
                MoodKind.UNPLAYED -> playCount == 0
                MoodKind.RECENT -> true
            }
        } && query.excludedMoods.none { mood ->
            when (mood.kind) {
                MoodKind.GENRE -> showsMood(song, mood, vibe, requiresMood)
                MoodKind.FAVORITES -> song.song.isFavorite
                MoodKind.DISCOVERY, MoodKind.UNPLAYED -> playCount == 0
                // Left out by their place in that order.
                MoodKind.MOST_PLAYED, MoodKind.RECENTLY_PLAYED, MoodKind.RECENT -> false
            }
        }
    }

    /** Whether [song] may be in a [mood] mix. Without [requiresMood] only a measurement can rule it out. */
    private fun fitsMood(
        song: IndexedSong, mood: MoodProfile, vibe: SongVibe?, measuredBpm: Float?, requiresMood: Boolean,
    ): Boolean = when {
        vibe != null -> vibeDistance(vibe, mood)?.let { it <= VIBE_MISMATCH_THRESHOLD } == true
        !requiresMood -> true
        song.genreEnergy != null -> song.genreEnergy in mood.minEnergy..mood.maxEnergy
        mood in song.genreMoods -> true
        else -> measuredBpm != null && mood.preferredBpm?.let {
            kotlin.math.abs(measuredBpm - it) <= BPM_MISMATCH_THRESHOLD
        } == true
    }

    /** Whether [song] has the [mood] the user does not want, or nothing that says it has not. */
    private fun showsMood(song: IndexedSong, mood: MoodProfile, vibe: SongVibe?, requiresMood: Boolean): Boolean = when {
        vibe != null -> vibeDistance(vibe, mood)?.let { it <= VIBE_SIGMA } == true
        !requiresMood -> false
        else -> mood in song.genreMoods || (song.genreFamily == null && song.genreMoods.isEmpty())
    }

    private fun validVibe(vibe: SongVibe?): SongVibe? = vibe?.takeIf {
        it.energy in 0f..1f && it.brightness in 0f..1f && it.dynamics in 0f..1f && it.percussiveness in 0f..1f
    }

    private fun scoreSong(indexed: IndexedSong, parsed: ParsedQuery, library: Library): Double {
        val song = indexed.song
        val playCount = library.engagements[song.id]?.playCount ?: 0
        var score = 0.0

        // Decade.
        if (parsed.yearRanges.any { song.year in it }) score += DECADE_BONUS

        // Genre slot (stem intersection covers exact + fuzzy singular/plural matches).
        if (indexed.genreStems.any { it in parsed.matchedGenreStems }) score += GENRE_BONUS

        // Reward family similarity inside the admitted set (for example, grunge for rock).
        // The concrete genre slot has already rejected incompatible siblings such as metal.
        if (indexed.genreFamily in parsed.queryGenreFamilies) score += GENRE_FAMILY_BONUS

        // Free-text terms, weighted by rarity so distinctive words dominate common ones.
        for (stem in parsed.contentStems) {
            val weight = parsed.termWeights[stem] ?: 1.0
            if (stem in indexed.artistStems) score += ARTIST_BASE * weight
            if (stem in indexed.titleStems) score += TITLE_BASE * weight
            if (stem in indexed.albumStems) score += ALBUM_BASE * weight
        }

        if (indexed.genreStems.any { it in parsed.similarSeedGenreStems }) score += SIMILARITY_GENRE_BONUS
        if (indexed.artistNames.any { it in parsed.requiredArtists }) score += EXACT_ARTIST_BONUS

        // Mood / profile bonuses, weighted by trigger confidence and capped so a query naming
        // several moods can't out-score one specific, strongly-matched mood.
        var moodBonus = 0.0
        for (mood in parsed.moods) {
            val strength = parsed.moodStrengths[mood] ?: 1.0
            val kindBonus = when (mood.kind) {
                MoodKind.GENRE -> if (mood in indexed.genreMoods) mood.bonus else 0.0
                MoodKind.FAVORITES -> if (song.isFavorite) mood.bonus else 0.0
                MoodKind.DISCOVERY -> if (playCount == 0) mood.bonus else 0.0
                // Requirements and orders, not preferences.
                MoodKind.RECENT, MoodKind.MOST_PLAYED, MoodKind.RECENTLY_PLAYED, MoodKind.UNPLAYED -> 0.0
            }
            moodBonus += kindBonus * strength
            // Mood "extras" (a long track reads as chill; a familiar track as a workout staple)
            // are tie-breakers *among songs that already fit the mood* — gate them behind an
            // actual genre-family match. Otherwise a long metal track collects the CHILL bonus,
            // and a beloved ballad collects the WORKOUT one, which is exactly how heavy songs
            // used to leak into a "chillout" request when the library skews heavy.
            if (kindBonus > 0.0) {
                when (mood) {
                    MoodProfile.CHILL -> if (song.duration > CHILL_LONG_DURATION_MS) score += CHILL_DURATION_BONUS
                    MoodProfile.WORKOUT -> if (playCount > WORKOUT_FAMILIARITY_MIN_PLAYS) score += WORKOUT_FAMILIARITY_BONUS
                    else -> Unit
                }
            }
        }
        score += moodBonus.coerceAtMost(MAX_TOTAL_MOOD_BONUS)
        if (parsed.excludedMoods.any { it.kind == MoodKind.GENRE && it in indexed.genreMoods }) {
            score += MOOD_ENERGY_CONFLICT_PENALTY
        }

        return score + energyScore(indexed, parsed, library)
    }

    /**
     * Tempo/energy contribution: proximity to the target BPM (measured beats genre-derived),
     * plus a per-matched-GENRE-mood term that is either a measured-vibe proximity bonus (when
     * the song has real audio features) or the coarse genre-energy conflict penalty (the
     * original heuristic, used as a fallback). Genre energy — not measured tempo — drives the
     * fallback conflict check, because a slow metal track is still not "chill": timbre lives in
     * the genre, tempo in the BPM.
     */
    private fun energyScore(indexed: IndexedSong, parsed: ParsedQuery, library: Library): Double {
        var score = 0.0
        val measuredBpm = library.bpm[indexed.song.id]?.takeIf { it.isFinite() && it in 20f..400f }
        val genreEnergy = indexed.genreEnergy
        val vibe = validVibe(library.vibes[indexed.song.id])

        val targetBpm = parsed.effectiveTargetBpm
        if (targetBpm != null) {
            if (measuredBpm != null) {
                score += bpmAffinity(
                    measuredBpm.toDouble(), targetBpm.toDouble(),
                    BPM_MATCH_MAX, BPM_SIGMA, BPM_MISMATCH_THRESHOLD, BPM_MISMATCH_PENALTY,
                )
            } else if (genreEnergy != null && parsed.targetBpm != null) {
                // Only an *explicit* slider target justifies reading a genre tag as a tempo:
                // that control is labelled "Music Energy", so mapping genre energy onto its
                // scale compares like with like. A mood's implied [MoodProfile.preferredBpm] is
                // a real tempo hint and must not be used this way — WORKOUT's 150 back-maps to
                // energy 0.75, which put pop (0.70 -> 144) *closer to target than metal*
                // (0.92 -> 170) and ranked Taylor Swift above Linkin Park for a "heavy" prompt.
                // Moods score on the energy axis below instead.
                score += bpmAffinity(
                    genreEnergyToBpm(genreEnergy), parsed.targetBpm.toDouble(),
                    GENRE_ENERGY_MATCH_MAX, GENRE_ENERGY_SIGMA,
                    GENRE_ENERGY_MISMATCH_THRESHOLD, GENRE_ENERGY_MISMATCH_PENALTY,
                )
            }
        }

        for (mood in parsed.moods) {
            if (mood.kind != MoodKind.GENRE) continue
            if (vibe != null) {
                // Measured audio beats the coarse genre-string guess: a song can have a wrong
                // or empty genre tag and still be correctly identified as chill by its vibe.
                score += vibeAffinity(vibe, mood)
            } else if (genreEnergy != null) {
                if (genreEnergy < mood.minEnergy || genreEnergy > mood.maxEnergy) {
                    score += MOOD_ENERGY_CONFLICT_PENALTY
                } else {
                    score += genreEnergyAffinity(genreEnergy, mood)
                }
            }
        }

        return score
    }

    /**
     * Coarse counterpart to [vibeAffinity] for songs with no measured audio: how close a song's
     * genre energy sits to the mood's [MoodProfile.targetEnergy], on the energy axis the two
     * numbers actually share. Reward only — the out-of-band case is already a hard penalty in
     * [energyScore] and an outright exclusion in [fitsMood] for explicit moods.
     *
     * Without this, an in-band song got *nothing* from the mood's energy preference, so every
     * genre inside WORKOUT's wide 0.55..1.0 band scored identically and the mix was decided by
     * whatever tie-break came next. This is what makes a "heavy" request prefer metal to pop
     * rather than treating them as interchangeable.
     */
    private fun genreEnergyAffinity(genreEnergy: Double, mood: MoodProfile): Double {
        val target = mood.targetEnergy?.toDouble() ?: return 0.0
        val distance = kotlin.math.abs(genreEnergy - target)
        val ratio = distance / GENRE_ENERGY_AXIS_SIGMA
        return GENRE_ENERGY_MATCH_MAX * kotlin.math.exp(-ratio * ratio)
    }

    /**
     * Proximity bonus between a song's measured [vibe] and a matched GENRE [mood]'s target
     * vector: Euclidean distance over whichever features the mood defines, mapped through a
     * gaussian (mirrors [bpmAffinity]'s shape). Returns 0 for moods with no target vector
     * (behavioral profiles never reach here since they're not [MoodKind.GENRE]).
     */
    private fun vibeAffinity(vibe: SongVibe, mood: MoodProfile): Double {
        val distance = vibeDistance(vibe, mood) ?: return 0.0
        var affinity = VIBE_MATCH_MAX * kotlin.math.exp(-(distance / VIBE_SIGMA) * (distance / VIBE_SIGMA))
        if (distance > VIBE_MISMATCH_THRESHOLD) affinity += VIBE_MISMATCH_PENALTY
        return affinity
    }

    /** Euclidean distance between a measured [vibe] and a [mood]'s target vector, over whichever
     *  features the mood defines; null when the mood has no target vector (behavioral profiles). */
    private fun vibeDistance(vibe: SongVibe, mood: MoodProfile): Double? {
        var sumSquares = 0.0
        var dimensions = 0
        mood.targetEnergy?.let { sumSquares += diffSquared(vibe.energy, it); dimensions++ }
        mood.targetBrightness?.let { sumSquares += diffSquared(vibe.brightness, it); dimensions++ }
        mood.targetDynamics?.let { sumSquares += diffSquared(vibe.dynamics, it); dimensions++ }
        mood.targetPercussiveness?.let { sumSquares += diffSquared(vibe.percussiveness, it); dimensions++ }
        if (dimensions == 0) return null
        return kotlin.math.sqrt(sumSquares)
    }

    private fun diffSquared(actual: Float, target: Float): Double {
        val diff = (actual - target).toDouble()
        return diff * diff
    }

    /** Gaussian proximity bonus plus a hard penalty beyond [mismatchThreshold] BPM away. */
    private fun bpmAffinity(
        bpm: Double,
        target: Double,
        maxBonus: Double,
        sigma: Double,
        mismatchThreshold: Double,
        mismatchPenalty: Double,
    ): Double {
        val distance = kotlin.math.abs(bpm - target)
        var affinity = maxBonus * kotlin.math.exp(-(distance / sigma) * (distance / sigma))
        if (distance > mismatchThreshold) affinity += mismatchPenalty
        return affinity
    }

    /** Maps lexicon energy (0..1) onto the UI's 60–180 BPM slider scale. */
    private fun genreEnergyToBpm(energy: Double): Double = 60.0 + energy * BPM_PER_ENERGY_UNIT

    /** Chooses a final size within [minLength, maxLength], clamped to what is available. */
    private fun targetSize(available: Int, minLength: Int, maxLength: Int, random: Random, cap: Int): Int {
        val low = minOf(minLength, maxLength).coerceIn(0, cap)
        val high = maxOf(minLength, maxLength).coerceIn(low, cap)
        if (available <= low) return available
        val size = if (low == high) low else random.nextInt(low, high + 1)
        return size.coerceAtMost(available)
    }
}
