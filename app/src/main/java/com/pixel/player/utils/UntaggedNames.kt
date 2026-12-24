package com.pixel.player.utils

import java.util.Locale

private val MISSING_NAMES = setOf("", "<unknown>", "unknown", "unknown artist", "unknown album")
private val LEADING_TRACK_NUMBER = Regex("""^\d{1,3}\s*[._-]\s+""")
private val NAME_SEPARATOR = Regex("""\s+[-\u2013\u2014]\s+""")

/** Whether [name] only stands for a missing artist or album tag. MediaStore writes "<unknown>". */
fun isMissingName(name: String): Boolean = name.trim().lowercase(Locale.ROOT) in MISSING_NAMES

/**
 * [title] without the guests it credits: "Artist - Song (feat. Guest)" becomes "Artist - Song", and
 * "Artist feat. Guest - Song" too. Databases list the song by its name alone.
 */
fun untaggedTitleWithoutGuests(title: String): String =
    title.split(NAME_SEPARATOR)
        .map { part -> part.extractArtistsFromTitle().first.ifBlank { part } }
        .joinToString(" - ")

/**
 * The two halves of a title such as "Artist - Song", or null for any other title. A file without
 * tags is titled after its name, which usually has that form; some have the song first.
 */
fun splitUntaggedTitle(title: String): Pair<String, String>? {
    val name = title.trim().replace(LEADING_TRACK_NUMBER, "")
    val separator = NAME_SEPARATOR.find(name) ?: return null
    val first = name.substring(0, separator.range.first).trim()
    val second = name.substring(separator.range.last + 1).trim()
    return if (first.isEmpty() || second.isEmpty()) null else first to second
}
