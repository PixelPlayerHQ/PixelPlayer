package com.pixel.player.data.chapters

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.ChapterTocFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.util.Locale

/**
 * Chapters in the tags Media3 has already read to play the file: ID3 `CHAP` frames of MP3 files,
 * and `CHAPTER000` comments of Ogg, Opus and FLAC files.
 */
@OptIn(UnstableApi::class)
internal object MetadataChapters {
    private const val COMMENT_PREFIX = "CHAPTER"
    private const val COMMENT_NAME_SUFFIX = "NAME"
    private const val MAX_NUMBER_DIGITS = 6
    private const val TITLE_FRAME = "TIT2"

    /** Quick enough for the main thread; [read] is for songs that have some. */
    fun mayHaveChapters(metadata: Metadata): Boolean = entriesOf(metadata).any { entry ->
        entry is ChapterFrame || (entry is VorbisComment && entry.key.startsWith(COMMENT_PREFIX, ignoreCase = true))
    }

    /** The chapters as the file lists them; see [usableChapters]. */
    fun read(metadata: Metadata): List<SongChapter> {
        val entries = entriesOf(metadata).toList()
        return id3Chapters(entries).ifEmpty { commentChapters(entries.filterIsInstance<VorbisComment>()) }
    }

    private fun entriesOf(metadata: Metadata): Sequence<Metadata.Entry> =
        (0 until metadata.length()).asSequence().map(metadata::get)

    private fun id3Chapters(entries: List<Metadata.Entry>): List<SongChapter> {
        val frames = entries.filterIsInstance<ChapterFrame>()
        if (frames.isEmpty()) return emptyList()
        // Chapters that no table of contents lists are meant to stay hidden, such as those that
        // only change the picture. Files without a usable table show all of them.
        val listed = entries.filterIsInstance<ChapterTocFrame>().flatMapTo(HashSet()) { it.children.asList() }
        val shown = frames.filter { it.chapterId in listed }.ifEmpty { frames }
        return shown.map { SongChapter(it.startTimeMs.toLong(), it.title()) }
    }

    private fun ChapterFrame.title(): String =
        (0 until subFrameCount).asSequence()
            .map { getSubFrame(it) }
            .filterIsInstance<TextInformationFrame>()
            .firstOrNull { it.id == TITLE_FRAME }
            ?.values?.firstOrNull().orEmpty()

    /** `CHAPTER001=00:01:02.500` with the optional `CHAPTER001NAME=Title`. */
    private fun commentChapters(comments: List<VorbisComment>): List<SongChapter> {
        val starts = HashMap<Int, Long>()
        val names = HashMap<Int, String>()
        for (comment in comments) {
            val key = comment.key.uppercase(Locale.ROOT)
            if (!key.startsWith(COMMENT_PREFIX)) continue
            val digits = key.substring(COMMENT_PREFIX.length).takeWhile { it in '0'..'9' }
            if (digits.isEmpty() || digits.length > MAX_NUMBER_DIGITS) continue
            val number = digits.toInt()
            when (key.substring(COMMENT_PREFIX.length + digits.length)) {
                "" -> parseTime(comment.value)?.let { starts.putIfAbsent(number, it) }
                COMMENT_NAME_SUFFIX -> names.putIfAbsent(number, comment.value)
            }
        }
        return starts.map { (number, startMs) -> SongChapter(startMs, names[number].orEmpty()) }
    }

    /** `hh:mm:ss.mmm`, whose fraction can have any number of digits or be missing. Null otherwise. */
    internal fun parseTime(value: String): Long? {
        val match = TIME.matchEntire(value.trim()) ?: return null
        val (hours, minutes, seconds, fraction) = match.destructured
        val millis = fraction.padEnd(3, '0').take(3).toLong()
        return ((hours.toLong() * 60 + minutes.toLong()) * 60 + seconds.toLong()) * 1_000 + millis
    }

    private val TIME = Regex("""(\d{1,4}):(\d{1,2}):(\d{1,2})(?:[.,](\d*))?""")
}
