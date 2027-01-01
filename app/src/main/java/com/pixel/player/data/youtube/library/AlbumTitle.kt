package com.pixel.player.data.youtube.library

import java.util.TreeSet

/**
 * What the titles of one album have in common, however a file or a store writes them. A remaster
 * is the same album. An edition with more songs on it, such as a deluxe one, is another.
 */
internal object AlbumTitle {
    /** How iTunes ends the titles of short releases. YouTube Music leaves it out. */
    private val STORE_SUFFIX = Regex("""\s+-\s+(?:ep|single)\s*$""", RegexOption.IGNORE_CASE)
    private val EDITIONS = setOf("deluxe", "super", "expanded", "anniversary", "bonus")
    private val ORDINAL = Regex("""\d+(?:st|nd|rd|th)""")
    private val NO_TITLE = setOf("", "unknown", "unknownalbum")

    /** The same for every title of one edition, or null for a title that names no album. */
    fun keyOf(title: String): String? {
        val album = albumKeyOf(title) ?: return null
        val edition = editionOf(title)
        return if (edition.isEmpty()) album else "$album#${edition.joinToString(" ")}"
    }

    /** [keyOf] without the edition. */
    fun albumKeyOf(title: String): String? =
        RecordingTitle.keyOf(title.replace(STORE_SUFFIX, "")).takeIf { it !in NO_TITLE }

    private fun editionOf(title: String): Set<String> {
        val words = RecordingTitle.wordsIn(title)
        val edition = words.filterTo(TreeSet()) { it in EDITIONS }
        // Those of the 40th and the 50th anniversary differ.
        if ("anniversary" in edition) words.filterTo(edition) { ORDINAL.matches(it) }
        return edition
    }
}
