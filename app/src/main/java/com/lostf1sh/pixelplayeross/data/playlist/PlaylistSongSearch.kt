package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.playlist.nlp.NlpText

/**
 * Filters the songs of one playlist by a free-text query. A song matches when every word of
 * the query appears somewhere in its title, artists or album, in any order. Matching ignores
 * case and accents, so "beyonce" finds "Beyoncé".
 */
internal object PlaylistSongSearch {

    private val Whitespace = "\\s+".toRegex()

    /** The normalized text a song is matched against; cache it per song while the list is stable. */
    fun haystackOf(song: Song): String =
        NlpText.normalize("${song.title} ${song.displayArtist} ${song.album}")

    /** The normalized words of [query]; empty when it holds no words. */
    fun tokensOf(query: String): List<String> =
        NlpText.normalize(query).split(Whitespace).filter { it.isNotEmpty() }

    /**
     * The [items] whose haystack contains every word of [query], in their original order.
     * A query without words keeps every item.
     */
    fun <T> filter(items: List<T>, query: String, haystackOf: (T) -> String): List<T> {
        val tokens = tokensOf(query)
        if (tokens.isEmpty()) return items
        return items.filter { item ->
            val haystack = haystackOf(item)
            tokens.all { haystack.contains(it) }
        }
    }
}
