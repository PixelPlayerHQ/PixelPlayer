package com.pixel.player.data.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/** How well a name answers a search, the best first. */
internal enum class NameMatch {
    /** The name is the search. */
    EXACT,

    /** The name starts with it. */
    START,

    /** One of the other words starts with it. */
    WORD_START,

    /** It is inside a word, or its words are spread over the name. */
    ANYWHERE
}

/**
 * How the library search compares names, the same for every kind of result: a name matches when each
 * word of the search starts one of its words, in any order, or when it has the whole search in it.
 * Songs get the first part from `songs_fts`. All texts and names here are folded.
 */
internal object SearchQueryBuilder {

    private val WORD_REGEX = Regex("""[\p{L}\p{N}]+""")
    private const val MAX_WORDS = 6

    /**
     * GLOB pattern for the character before a word: none of the letters and digits, given as the
     * ranges folded text has them in, from Greek to the scripts of Asia.
     */
    private const val WORD_BOUNDARY = "[^0-9a-z\u0370-\u1FFF\u3040-\uD7FF]"

    private fun wordsOf(text: String): List<String> =
        WORD_REGEX.findAll(text).take(MAX_WORDS).map { it.value }.toList()

    /**
     * The songs_fts query for songs with every word of [text]. Words are separated by a space, which
     * means "and" in every build of SQLite; the one in Android takes AND for a word to look for. The
     * `*` after each word also keeps OR, NOT and NEAR plain words. Empty, which matches nothing, when
     * [text] has no words.
     */
    fun songMatchQuery(text: String): String = wordsOf(text).joinToString(separator = " ") { "$it*" }

    /** [songMatchQuery] for songs that have every word in their title. */
    fun songTitleMatchQuery(text: String): String = wordsOf(text).joinToString(separator = " ") { "title:$it*" }

    /** GLOB pattern for names with [text] at the start of a word that is not their first. */
    fun wordStartPattern(text: String): String = buildString {
        append('*').append(WORD_BOUNDARY)
        for (char in text) {
            if (char == '*' || char == '?' || char == '[') append('[').append(char).append(']') else append(char)
        }
        append('*')
    }

    /** Compares names with [text], for results that are not compared in the database. */
    class NameMatcher(private val text: String) {
        // A word holds letters and digits only, so there is nothing to escape in it.
        private val wordStarts = wordsOf(text).map { Regex("""(?<![\p{L}\p{N}])$it""") }

        /** Null when the name doesn't match. */
        fun match(foldedName: String): NameMatch? = when {
            foldedName == text -> NameMatch.EXACT
            foldedName.startsWith(text) -> NameMatch.START
            text in foldedName ->
                if (startsLaterWord(foldedName)) NameMatch.WORD_START else NameMatch.ANYWHERE
            wordStarts.isNotEmpty() && wordStarts.all { it.containsMatchIn(foldedName) } -> NameMatch.ANYWHERE
            else -> null
        }

        private fun startsLaterWord(name: String): Boolean {
            var index = name.indexOf(text, startIndex = 1)
            while (index > 0) {
                if (!name[index - 1].isLetterOrDigit()) return true
                index = name.indexOf(text, startIndex = index + 1)
            }
            return false
        }
    }

    /**
     * The [items] whose names match [text], the best matches first and otherwise in their order. For
     * lists that are not searched in the database.
     */
    fun <T> filter(items: List<T>, text: String, foldedNameOf: (T) -> String): List<T> {
        val matcher = NameMatcher(text)
        return items
            .mapNotNull { item -> matcher.match(foldedNameOf(item))?.let { item to it } }
            .sortedBy { (_, match) -> match }
            .map { (item, _) -> item }
    }

    fun buildAlbumsQuery(text: String, minTracks: Int, filterMode: Int): SupportSQLiteQuery {
        val nameMatch = nameMatch(text, "albums.title_folded", "albums.artist_name_folded")
        val order = bestMatchFirst(text, "albums.title_folded")
        val sql = """
            SELECT
                albums.id AS id,
                albums.title AS title,
                albums.artist_name AS artist_name,
                albums.artist_id AS artist_id,
                albums.album_artist AS album_artist,
                albums.album_art_uri_string AS album_art_uri_string,
                COUNT(songs.id) AS song_count,
                albums.date_added AS date_added,
                albums.year AS year
            FROM songs
            INNER JOIN albums ON albums.id = songs.album_id
            WHERE ${LibraryQueryBuilder.songFilters(filterMode)}
            AND ${nameMatch.sql}
            GROUP BY albums.id
            HAVING COUNT(songs.id) >= ?
            ORDER BY ${order.sql}, albums.id
        """.trimIndent()
        return SimpleSQLiteQuery(sql, arrayOf(*nameMatch.args, minTracks, *order.args))
    }

    fun buildArtistsQuery(
        text: String,
        minTracks: Int,
        groupByAlbumArtist: Boolean,
        filterMode: Int
    ): SupportSQLiteQuery {
        val nameMatch = nameMatch(text, "name_folded")
        val order = bestMatchFirst(text, "artists.name_folded")
        val matchingArtists = "SELECT id FROM artists WHERE ${nameMatch.sql}"
        val albumArtistCredits = if (groupByAlbumArtist) {
            "UNION SELECT album_artist_id, id FROM songs WHERE album_artist_id IN ($matchingArtists)"
        } else {
            ""
        }
        val sql = """
            SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
                   COUNT(songs.id) AS track_count
            FROM (
                SELECT artist_id, song_id FROM song_artist_cross_ref WHERE artist_id IN ($matchingArtists)
                $albumArtistCredits
            ) AS credits
            INNER JOIN songs ON songs.id = credits.song_id
            INNER JOIN artists ON artists.id = credits.artist_id
            WHERE ${LibraryQueryBuilder.songFilters(filterMode)}
            GROUP BY artists.id
            HAVING COUNT(songs.id) >= ?
            ORDER BY ${order.sql}, artists.id
        """.trimIndent()
        val albumArtistArgs = if (groupByAlbumArtist) nameMatch.args else emptyArray()
        return SimpleSQLiteQuery(sql, arrayOf(*nameMatch.args, *albumArtistArgs, minTracks, *order.args))
    }

    private class Condition(val sql: String, val args: Array<Any>)

    /** The words may be spread over [columns]; the whole [text] has to be in one of them. */
    private fun nameMatch(text: String, vararg columns: String): Condition {
        val words = wordsOf(text)
        val wholeText = columns.joinToString(" OR ") { "instr($it, ?) > 0" }
        // The space gives the first word of a name a character before it, too.
        val names = columns.joinToString(" || ") { "' ' || $it" }
        val everyWord = words.joinToString(" AND ") { "($names) GLOB ?" }
        val args = columns.map { text } + words.map { "*$WORD_BOUNDARY$it*" }
        return Condition(
            sql = if (words.isEmpty()) "($wholeText)" else "($wholeText OR ($everyWord))",
            args = args.toTypedArray()
        )
    }

    /** The order of [NameMatch], then the rows whose [column] doesn't match, each sorted by [column]. */
    private fun bestMatchFirst(text: String, column: String): Condition {
        val anywhere = nameMatch(text, column)
        return Condition(
            sql = "CASE WHEN $column = ? THEN 0 WHEN instr($column, ?) = 1 THEN 1 WHEN $column GLOB ? THEN 2 " +
                "WHEN ${anywhere.sql} THEN 3 ELSE 4 END, $column",
            args = arrayOf(text, text, wordStartPattern(text), *anywhere.args)
        )
    }
}
