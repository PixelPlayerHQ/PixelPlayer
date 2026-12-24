package com.pixel.player.data.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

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

    /** The [items] whose names match [text], for lists that are not searched in the database. */
    fun <T> filter(items: List<T>, text: String, foldedNameOf: (T) -> String): List<T> {
        // A word holds letters and digits only, so there is nothing to escape in it.
        val wordStarts = wordsOf(text).map { Regex("""(?<![\p{L}\p{N}])$it""") }
        return items.filter { item ->
            val name = foldedNameOf(item)
            text in name || (wordStarts.isNotEmpty() && wordStarts.all { it.containsMatchIn(name) })
        }
    }

    fun buildAlbumsQuery(text: String, minTracks: Int, filterMode: Int): SupportSQLiteQuery {
        val nameMatch = nameMatch(text, "albums.title_folded", "albums.artist_name_folded")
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
            ORDER BY ${bestMatchFirst("albums.title_folded")}, albums.id
        """.trimIndent()
        return SimpleSQLiteQuery(sql, arrayOf(*nameMatch.args, minTracks, text, text))
    }

    fun buildArtistsQuery(
        text: String,
        minTracks: Int,
        groupByAlbumArtist: Boolean,
        filterMode: Int
    ): SupportSQLiteQuery {
        val nameMatch = nameMatch(text, "name_folded")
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
            ORDER BY ${bestMatchFirst("artists.name_folded")}, artists.id
        """.trimIndent()
        val albumArtistArgs = if (groupByAlbumArtist) nameMatch.args else emptyArray()
        return SimpleSQLiteQuery(sql, arrayOf(*nameMatch.args, *albumArtistArgs, minTracks, text, text))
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

    /** The name that is the search, then the ones that start with it, then the rest. Takes the text twice. */
    private fun bestMatchFirst(column: String): String =
        "CASE WHEN $column = ? THEN 0 WHEN instr($column, ?) = 1 THEN 1 ELSE 2 END, $column"
}
