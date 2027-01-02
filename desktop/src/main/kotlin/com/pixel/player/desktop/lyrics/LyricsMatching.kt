package com.pixel.player.desktop.lyrics

import com.pixel.player.desktop.model.Track
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Whether an entry of LRCLIB is about a song: the rules of LyricsRepositoryImpl in the Android app,
 * which can't be shared because they are part of a class with Android in it. Left out is what needs
 * its dictionaries, the comparison of titles in different scripts.
 */
internal object LyricsMatching {

    /** One question to LRCLIB: a [query] for everything at once, or names. */
    data class Request(val query: String? = null, val title: String? = null, val artist: String? = null)

    /** What to ask for [track], the best question first. Later ones only make sense when those before found nothing. */
    fun requests(track: Track): List<Request> {
        val title = track.title.trim()
        val artist = track.artist.trim().takeUnless(::isUnknownArtist)
        val cleanTitle = title.replace(Bracketed, "").trim().ifBlank { title }
        val cleanArtist = artist?.replace(Bracketed, "")?.trim()?.ifBlank { artist }
        // "(Live)" or "(Radio Edit)" names a recording of its own, so that one is asked for first.
        val variantTitle = title.replace(Bracketed) { if (variants(it.groupValues[1]).isEmpty()) "" else it.value }.trim().ifBlank { title }
        val firstArtist = cleanArtist?.split(" feat.", " ft.", " featuring", " & ", ", ", ";")?.first()?.trim()
        val plainTitle = cleanTitle.split(" feat.", " ft.", " featuring").first().trim()
        return listOfNotNull(
            Request(title = variantTitle, artist = cleanArtist),
            Request(title = cleanTitle, artist = cleanArtist),
            Request(title = plainTitle, artist = firstArtist),
            Request(query = queryFor(plainTitle, firstArtist)),
        ).distinct()
    }

    /** What a person starts with who looks for [track]. */
    fun queryFor(track: Track): String = queryFor(track.title.trim(), track.artist.trim().takeUnless(::isUnknownArtist))

    private fun queryFor(title: String, artist: String?) = listOfNotNull(title, artist).joinToString(" ")

    /** The entries that are about [track], the best first. None when its length is unknown. */
    fun best(track: Track, records: List<LrcLibRecord>): List<LrcLibRecord> = ranked(track, records, isStrict = true).map { it.first }

    /** All of [records] with what fits [track] best first, for a person to choose from. */
    fun sorted(track: Track, records: List<LrcLibRecord>): List<LrcLibRecord> {
        val ranked = ranked(track, records, isStrict = false).map { it.first }
        val seconds = track.durationMs / 1000.0
        val others = (records - ranked.toSet()).filter { it.hasLyrics }
        return ranked + others.sortedWith(compareByDescending<LrcLibRecord> { it.isSynced }.thenBy { abs(it.duration - seconds) })
    }

    private fun ranked(track: Track, records: List<LrcLibRecord>, isStrict: Boolean): List<Pair<LrcLibRecord, Int>> {
        val seconds = track.durationMs / 1000.0
        if (seconds <= 0) return emptyList()
        return records.mapNotNull { record -> score(track, record, seconds, isStrict)?.let { record to it } }.sortedWith(
            compareByDescending<Pair<LrcLibRecord, Int>> { it.second }
                .thenByDescending { it.first.isSynced }
                .thenBy { abs(it.first.duration - seconds) },
        )
    }

    /** Null when it is another song, or another recording of this one. */
    private fun score(track: Track, record: LrcLibRecord, seconds: Double, isStrict: Boolean): Int? {
        if (!record.hasLyrics || record.duration <= 0) return null
        if (variants(record.title) != variants(track.title) + variantsInFileName(track)) return null
        val tolerance = when {
            !isStrict -> 15.0
            record.isSynced -> (seconds * 0.02).coerceIn(5.0, 8.0)
            else -> (seconds * 0.04).coerceIn(8.0, 15.0)
        }
        val difference = abs(record.duration - seconds)
        if (difference > tolerance) return null
        val title = titleScore(track.title, record.title, isStrict) ?: return null
        val artist = if (isUnknownArtist(track.artist)) 0 else artistScore(track.artist, record.artistName) ?: return null
        return title + artist + (tolerance - difference).toInt() + if (record.isSynced) 10 else 0
    }

    private fun titleScore(song: String, other: String, isStrict: Boolean): Int? {
        val a = normalized(baseTitle(song))
        val b = normalized(baseTitle(other))
        if (a.isEmpty() || b.isEmpty()) return null
        if (a == b) return 70
        val wordsA = words(a)
        val wordsB = words(b)
        // One word in common is not enough to go by.
        if (wordsA.size == 1 || wordsB.size == 1) return if (wordsA == wordsB) 60 else null
        if (isPhraseIn(a, b) || isPhraseIn(b, a)) return if (isStrict) 58 else 54
        val common = wordsA.count { it in wordsB }.toDouble()
        val isClose = common / wordsA.size >= (if (isStrict) 0.85 else 0.75) && common / wordsB.size >= (if (isStrict) 0.70 else 0.55)
        return if (isClose) 45 else null
    }

    private fun artistScore(song: String, other: String): Int? {
        val a = normalized(song)
        val b = normalized(other)
        if (a.isEmpty() || b.isEmpty()) return null
        if (a == b) return 30
        if (isPhraseIn(a, b) || isPhraseIn(b, a)) return 22
        val wordsA = words(a) - ArtistConnectors
        val wordsB = words(b) - ArtistConnectors
        if (wordsA.isEmpty() || wordsB.isEmpty()) return null
        val common = wordsA.count { it in wordsB }.toDouble()
        return if (common / minOf(wordsA.size, wordsB.size) >= 0.5) 12 else null
    }

    /** [title] without a track number and without what only says who is a guest or which release it is. */
    private fun baseTitle(title: String): String {
        val base = title.replace(TrackNumber, "").replace(Bracketed) { match ->
            val inside = match.groupValues[1]
            if (isOnlyQualifier(inside)) " " else " $inside "
        }
        return TitleSeparator.split(base).let { parts ->
            parts.take(1) + parts.drop(1).dropLastWhile(::isOnlyQualifier)
        }.joinToString(" ")
    }

    private fun isOnlyQualifier(text: String): Boolean {
        val plain = withoutRelease(normalized(text))
        return plain.isEmpty() || plain in DroppedQualifiers || Guests.containsMatchIn(text) || variants(text).isNotEmpty()
    }

    /** The words in [text] that name a recording with a timing of its own, such as "live" or "remix". */
    private fun variants(text: String): Set<String> {
        val words = withoutRelease(normalized(text)).split(' ')
        val found = words.filterIndexedTo(HashSet()) { index, word ->
            // "Acoustic Version" is "Acoustic". In "Taylor's Version" the word stands for itself.
            word in Variants && !(word == "version" && index > 0 && words[index - 1] in Variants)
        }
        if ("versus" in words || "vs" in words || words.zipWithNext().any { it == "mash" to "up" }) found += "mashup"
        return found
    }

    private fun variantsInFileName(track: Track): Set<String> {
        val name = track.path.substringAfterLast('/').substringBeforeLast('.')
        val found = Bracketed.findAll(name).flatMapTo(HashSet()) { variants(it.groupValues[1]) }
        val title = normalized(baseTitle(track.title))
        if (title.isEmpty()) return found
        for (part in TitleSeparator.split(name)) {
            val plain = normalized(part)
            if (plain.startsWith("$title ")) found += variants(plain.removePrefix(title))
        }
        return found
    }

    private fun withoutRelease(normalized: String) = normalized.replace(Release, " ").trim()
    private fun words(normalized: String): Set<String> = normalized.split(' ').filterTo(HashSet()) { it.isNotEmpty() }
    private fun isPhraseIn(phrase: String, text: String) = " $phrase " in " $text "
    private fun isUnknownArtist(artist: String) = normalized(artist) in UnknownArtists

    private fun normalized(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(CombiningMarks, "")
            .replace("&", " and ")
            .replace(Apostrophes, "")
            .replace(NoWord, " ")
            .trim()

    private val Bracketed = Regex("""[(\[{（［｛【『「〔〈《]([^)\]}）］｝】』」〕〉》]*)[)\]}）］｝】』」〕〉》]""")
    private val Guests = Regex("""\b(feat(?:uring)?|ft)\.?\b""", RegexOption.IGNORE_CASE)
    private val TitleSeparator = Regex("""\s*[-–—:－·・]\s*""")
    private val TrackNumber = Regex("""^\s*\d{1,3}\s*[._-]\s+""")
    private val CombiningMarks = Regex("""\p{Mn}+""")
    private val Apostrophes = Regex("""[’'`]""")
    private val NoWord = Regex("""[^\p{L}\p{N}]+""")

    /** Names only a release of the same recording. "Live" or "Radio Edit" must never be in here. */
    private val Release = Regex(
        """\b(?:(?:(?:19|20)\d{2} )?(?:digital(?:ly)? |mono |stereo )?remaster(?:ed)?(?: version| edition)?(?: (?:19|20)\d{2})?""" +
            """|deluxe(?: edition| version)?|bonus track(?: version)?|(?:album|single|original|lp|explicit) version""" +
            """|(?:official )?(?:music|lyrics?) video|official (?:video|audio))\b""",
    )
    private val Variants = setOf(
        "remix", "mix", "mashup", "bootleg", "edit", "extended", "radio", "club", "vip", "dub", "live", "acoustic", "unplugged", "sped",
        "slowed", "nightcore", "instrumental", "karaoke", "cover", "demo", "version", "rework", "flip", "refix",
    )
    private val DroppedQualifiers = setOf("explicit", "clean", "mono", "stereo")
    private val UnknownArtists = setOf("", "unknown", "unknown artist", "various artists", "various")
    private val ArtistConnectors = setOf("feat", "featuring", "ft", "and", "with", "x", "vs", "the")
}
