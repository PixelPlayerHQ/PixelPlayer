package com.pixel.player.data.database

/**
 * What a song has after an automatic source [found] lyrics for it: those, or [saved] when the user
 * chose them. Null when [found] comes from an online search and the user has reset that text.
 */
internal fun lyricsToKeep(
    found: LyricsEntity,
    saved: LyricsEntity?,
    lookup: LyricsLookupEntity?
): LyricsEntity? = when {
    saved != null && LyricsOrigin.isUserChoice(saved.source) -> saved
    found.source == LyricsOrigin.REMOTE && lookup.rejects(found.content) -> null
    else -> found
}

/**
 * What lookups remember once the user reset [saved]. Lyrics from LRCLIB join the rejected ones;
 * null when there are none, because a reset also makes a song without lyrics worth another search.
 */
internal fun lookupAfterReset(
    songId: Long,
    lookup: LyricsLookupEntity?,
    saved: LyricsEntity?
): LyricsLookupEntity? {
    val rejected = lookup?.rejectedContent.orEmpty().split(',').filterTo(LinkedHashSet()) { it.isNotEmpty() }
    if (saved?.source == LyricsOrigin.REMOTE || saved?.source == LyricsOrigin.PICKED) {
        rejected += contentKey(saved.content)
    }
    return if (rejected.isEmpty()) null else LyricsLookupEntity(songId, rejectedContent = rejected.joinToString(","))
}

/** This lookup, also remembering what the user reset according to [other]. */
internal fun LyricsLookupEntity.withRejectionsOf(other: LyricsLookupEntity): LyricsLookupEntity {
    val rejected = (rejectedContent.split(',') + other.rejectedContent.split(',')).filter { it.isNotEmpty() }
    return copy(rejectedContent = rejected.distinct().joinToString(","))
}

/** Whether the user has reset lyrics with this text. */
internal fun LyricsLookupEntity?.rejects(content: String): Boolean =
    this != null && rejectedContent.isNotEmpty() && contentKey(content) in rejectedContent.split(',')

/** Identifies lyrics by their text, whatever line ends and blank lines a file tag gave them. */
private fun contentKey(content: String): String =
    content.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString("\n").hashCode().toString()
