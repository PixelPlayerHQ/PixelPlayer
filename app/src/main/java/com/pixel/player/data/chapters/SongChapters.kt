package com.pixel.player.data.chapters

import androidx.compose.runtime.Immutable

/** One chapter of a song. [title] is empty when the file gives it no name. */
@Immutable
data class SongChapter(val startMs: Long, val title: String)

/**
 * The chapters of the song [mediaId], ordered by start, and the one at the playback position.
 *
 * @property currentIndex -1 before the first chapter, which may start later than the song.
 * @property areSkipped whether next and previous move between the chapters.
 */
@Immutable
data class SongChapters(
    val mediaId: String,
    val chapters: List<SongChapter>,
    val currentIndex: Int,
    val areSkipped: Boolean,
) {
    val current: SongChapter? get() = chapters.getOrNull(currentIndex)

    /** Whether next would stay in this song. */
    val hasNext: Boolean get() = areSkipped && currentIndex < chapters.lastIndex

    fun chapterAt(positionMs: Long): SongChapter? = chapters.getOrNull(chapterIndexAt(chapters, positionMs))

    /** Where next goes from [positionMs]; null in the last chapter, from which it leaves the song. */
    fun nextStartMs(positionMs: Long): Long? =
        if (areSkipped) chapters.getOrNull(chapterIndexAt(chapters, positionMs) + 1)?.startMs else null

    /**
     * Where previous goes from [positionMs]: back to the start of the chapter when [restarts] says
     * so for the time played in it, otherwise to the chapter before. Null when it leaves the song
     * or is up to the rule for whole songs.
     */
    fun previousStartMs(positionMs: Long, restarts: (playedMs: Long) -> Boolean): Long? {
        if (!areSkipped) return null
        val index = chapterIndexAt(chapters, positionMs)
        val chapter = chapters.getOrNull(index) ?: return null
        if (restarts(positionMs - chapter.startMs)) return chapter.startMs
        return chapters.getOrNull(index - 1)?.startMs
    }
}

/** A position this close before a chapter counts as in it, since players round theirs. */
private const val START_TOLERANCE_MS = 50L

/** More chapters than any real file has. */
internal const val MAX_CHAPTERS = 1_000
private const val MAX_TITLE_LENGTH = 200

/** Index of the chapter at [positionMs] among [chapters], which are ordered; -1 before the first. */
internal fun chapterIndexAt(chapters: List<SongChapter>, positionMs: Long): Int {
    val found = chapters.binarySearchBy(positionMs + START_TOLERANCE_MS) { it.startMs }
    return if (found >= 0) found else -found - 2
}

/**
 * The chapters a file really has, from what was [found] in it in any order: those that start inside
 * the song, one for each start. Fewer than two divide nothing and count as none. [durationMs] is
 * the length of the song, or 0 while that is unknown.
 */
internal fun usableChapters(found: List<SongChapter>, durationMs: Long): List<SongChapter> {
    val chapters = found
        .filter { it.startMs >= 0L && (durationMs <= 0L || it.startMs < durationMs) }
        .map { it.copy(title = shortTitle(it.title)) }
        // Of two that start together, the one with a name.
        .sortedWith(compareBy({ it.startMs }, { it.title.isEmpty() }))
        .distinctBy { it.startMs }
        .take(MAX_CHAPTERS)
    return if (chapters.size < 2) emptyList() else chapters
}

private fun shortTitle(title: String): String =
    title.substringBefore('\u0000').trim().replace(LINE_BREAKS, " ").let { line ->
        if (line.length <= MAX_TITLE_LENGTH) line else line.take(MAX_TITLE_LENGTH).dropLastWhile(Char::isHighSurrogate)
    }

private val LINE_BREAKS = Regex("[\\r\\n]+")
