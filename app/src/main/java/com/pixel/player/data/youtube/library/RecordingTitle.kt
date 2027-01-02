package com.pixel.player.data.youtube.library

import com.pixel.player.utils.foldText
import java.util.TreeSet

/**
 * What two titles of one recording have in common, however a file, a label or an uploader writes
 * them. "Song (Official Video)", "Song [Remastered 2011]" and "Song (feat. Someone)" are all
 * "Song". Words for another recording, such as live, remix or sped up, stay in the key, so those
 * only equal each other.
 */
internal object RecordingTitle {

    /**
     * The key of [title]: the words of its name without spaces, and behind a `|` the sorted words
     * that tell this recording from the usual one. Never empty for a title that isn't.
     */
    fun keyOf(title: String): String {
        val folded = foldText(title).trim()
        val name = StringBuilder(folded.length)
        val version = TreeSet<String>()
        var hasName = false
        for (part in partsOf(folded)) {
            if (part.isBracketed || hasName) {
                addNote(part, name, version)
            } else {
                val credit = CREDIT_AFTER_NAME.find(part.text)
                val words = wordsOf(part.text.substring(0, credit?.range?.first ?: part.text.length).withoutVideoNote())
                if (words.isEmpty()) continue
                hasName = true
                words.forEach { name.append(it) }
                if (credit != null) version += marksAmong(wordsOf(credit.value))
            }
        }
        return when {
            name.isEmpty() -> wordsOf(folded).joinToString("").ifEmpty { folded }
            version.isEmpty() -> name.toString()
            else -> name.append('|').append(version.joinToString(" ")).toString()
        }
    }

    /** The words in [text], a title or an album name, that say its music isn't the usual recording. */
    fun marksIn(text: String): Set<String> = marksAmong(wordsOf(foldText(text)))

    /** The words of [text], spelled the same way however it is written. */
    fun wordsIn(text: String): List<String> = wordsOf(foldText(text))

    private fun marksAmong(words: List<String>): Set<String> = words.filterTo(HashSet()) { it in MARKS }

    private class Part(val text: String, val isBracketed: Boolean)

    /** The name and the notes behind or around it: what stands in brackets or after a dash. */
    private fun partsOf(title: String): List<Part> {
        if (title.none { it in PART_MARKS }) return listOf(Part(title, isBracketed = false))
        val parts = ArrayList<Part>(4)
        var start = 0
        var depth = 0
        fun close(end: Int, isBracketed: Boolean) {
            val text = title.substring(start, end)
            if (isBracketed) parts += Part(text, isBracketed = true)
            else text.split(SEPARATOR).mapTo(parts) { Part(it, isBracketed = false) }
        }
        title.forEachIndexed { index, char ->
            when (char) {
                '(', '[', '{', '【' -> {
                    if (depth++ == 0) {
                        close(index, isBracketed = false)
                        start = index + 1
                    }
                }
                ')', ']', '}', '】' -> if (depth > 0 && --depth == 0) {
                    close(index, isBracketed = true)
                    start = index + 1
                }
            }
        }
        // A bracket that was cut off with the end of the title still is one.
        close(title.length, isBracketed = depth > 0)
        return parts
    }

    /** Sorts a note into decoration, which is dropped, a [version], or more of the [name]. */
    private fun addNote(part: Part, name: StringBuilder, version: MutableSet<String>) {
        val credit = CREDIT.find(part.text)
        if (credit != null) version += marksAmong(wordsOf(credit.value))
        val words = wordsOf(part.text.substring(0, credit?.range?.first ?: part.text.length))
        if (words.isEmpty()) return
        if (part.isBracketed && words[0] == "with") {
            version += marksAmong(words)
            return
        }
        if (words.any { it in VERSIONS }) {
            // The year of a remaster says nothing about the recording, that of a concert does.
            val isRemaster = words.any { it in REMASTER }
            val telling = words.filter { word ->
                word !in FILLERS && word !in DECORATIONS && !(isRemaster && isYear(word))
            }
            val isOriginal = "original" in words && telling == listOf("mix")
            if (!isOriginal) version += telling
            return
        }
        val isDecoration = words[0] in ORIGINS || words.any { it in SOUNDTRACK } ||
            (words.any { it in DECORATIONS } &&
                words.all { it in DECORATIONS || it in FILLERS || isYear(it) || isOrdinal(it) })
        if (!isDecoration) words.forEach { name.append(it) }
    }

    /** "Song Official Video" has the note without anything around it. */
    private fun String.withoutVideoNote(): String =
        if (contains("official")) replace(VIDEO_NOTE, "") else this

    /** The words of [folded] text. An apostrophe doesn't end one, so "don't" equals "dont". */
    private fun wordsOf(folded: String): List<String> {
        val words = ArrayList<String>(8)
        val word = StringBuilder()
        fun close() {
            if (word.isEmpty()) return
            val text = word.toString()
            words += SAME_WORDS[text] ?: text
            word.setLength(0)
        }
        for (char in folded.replace("m/v", "mv")) {
            when {
                char.isLetterOrDigit() || isCombining(char) -> word.append(char)
                char == '\'' || char == '`' -> Unit
                else -> {
                    close()
                    if (char == '&') words += "and"
                }
            }
        }
        close()
        return words
    }

    /** Vowel signs of scripts such as Thai and Devanagari are no letters, but part of the word. */
    private fun isCombining(char: Char): Boolean = char.code >= 0x300 &&
        (char.category == CharCategory.NON_SPACING_MARK || char.category == CharCategory.COMBINING_SPACING_MARK)

    private fun isYear(word: String): Boolean =
        word.length == 4 && (word.startsWith("19") || word.startsWith("20")) && word.all { it in '0'..'9' }

    /** "50th", as in an anniversary edition. */
    private fun isOrdinal(word: String): Boolean =
        word.length > 2 && word.dropLast(2).all { it in '0'..'9' } && word.takeLast(2) in ORDINAL_ENDINGS

    private const val PART_MARKS = "([{【-~|/"

    /** A dash needs a space on one side, or "Ob-La-Di" would be three parts. */
    private val SEPARATOR = Regex("""\s[-~/|]+\s|\s[-~]+(?=\S)|(?<=\S)[-~]+\s|\s*\|+\s*|\s*//+\s*""")
    private val CREDIT_AFTER_NAME = Regex("""\s(?:feat|ft|featuring)(?:\.|\s).*$""")
    private val CREDIT = Regex("""(?:^|\s)(?:feat|ft|featuring)(?:\.|\s).*$""")
    private val VIDEO_NOTE =
        Regex("""\s+official\s+(?:music\s+|lyrics?\s+|hd\s+)?(?:video|audio|visuali[sz]er)\s*$""")

    /** Spellings and translations of one word. */
    private val SAME_WORDS = mapOf(
        "pt" to "part",
        "vivo" to "live", "directo" to "live", "concert" to "live", "concierto" to "live",
        "концерт" to "live", "концерта" to "live", "концерте" to "live", "ライブ" to "live",
        "現場" to "live", "现场" to "live",
        "remixed" to "remix", "remixes" to "remix", "rmx" to "remix", "ремикс" to "remix", "リミックス" to "remix",
        "acustico" to "acoustic", "acustica" to "acoustic", "akustik" to "acoustic", "acoustique" to "acoustic",
        "акустика" to "acoustic", "акустическая" to "acoustic",
        "instrumentals" to "instrumental", "инструментал" to "instrumental", "минус" to "instrumental",
        "伴奏" to "instrumental",
        "караоке" to "karaoke", "カラオケ" to "karaoke",
        "orchestral" to "orchestra", "symphonic" to "orchestra",
        "demos" to "demo", "демо" to "demo", "кавер" to "cover",
        "sessions" to "session", "cappella" to "acapella", "capella" to "acapella",
    )

    /** Makes a recording of its own wherever it stands, also in the name of an album. */
    private val MARKS = setOf(
        "live", "unplugged", "acoustic", "instrumental", "karaoke", "remix", "nightcore", "sped",
        "slowed", "orchestra", "demo",
    )

    /** Makes a note in a title one about the recording. */
    private val VERSIONS = MARKS + setOf(
        "mix", "edit", "extended", "radio", "cover", "session", "acapella", "speed", "reverb",
        "daycore", "boosted", "8d", "clean", "remake", "rework", "reworked", "bootleg", "mashup",
        "vip", "dub", "club", "tour", "stripped", "rehearsal", "outtake", "alternate",
        "alternative", "take", "reprise", "medley", "mono", "stereo", "single", "short", "tv",
        "piano", "recorded", "rerecorded",
    )

    private val REMASTER = setOf(
        "remaster", "remastered", "remasters", "remastering", "remasterizado", "remasterise", "ремастер",
    )

    private val DECORATIONS = REMASTER + setOf(
        "official", "oficial", "officiel", "officielle", "offizielles", "ufficiale", "公式",
        "официальное", "официальный", "официальная",
        "video", "videoclip", "musikvideo", "clip", "clipe", "mv", "видео", "клип", "клипа", "видеоклип",
        "audio", "аудио", "music", "visualizer", "visualiser", "visual",
        "lyric", "lyrics", "letra", "letras", "paroles", "текст", "премьера", "premiere",
        "hd", "hq", "uhd", "4k", "8k", "1080p", "720p", "480p", "60fps",
        "digital", "digitally", "explicit", "uncensored", "original", "album", "full",
        "bonus", "track", "deluxe", "super", "expanded", "anniversary",
    )

    /** Words a note is made of that say nothing on their own. */
    private val FILLERS = setOf(
        "version", "versions", "ver", "versao", "версия", "edition", "the", "a", "an", "at", "in",
        "on", "of", "for", "by", "from", "with", "and", "en", "ao", "el", "la", "de", "du", "im", "am",
    )

    /** Starts a note about who made the song or what it was made for. */
    private val ORIGINS = setOf("from", "prod", "produced")
    private val SOUNDTRACK = setOf("soundtrack", "ost")
    private val ORDINAL_ENDINGS = setOf("st", "nd", "rd", "th")
}
