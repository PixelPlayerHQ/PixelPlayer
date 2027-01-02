package com.pixel.player.desktop.library

import com.pixel.player.data.media.ReplayGainTags
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.foldText
import com.pixel.player.utils.formatArtistCredit
import com.pixel.player.utils.normalizeMetadataText
import com.pixel.player.utils.splitArtistsByDelimiters
import java.nio.file.Path

internal const val UNKNOWN_ARTIST = "Unknown artist"

/** What the index keeps of a song's tags, with the file and folder names in place of missing ones. */
internal class TrackTags(
    val title: String,
    /** The credit as the song shows it, [artists] the names in it. */
    val artist: String,
    val artists: List<String>,
    val album: String,
    /** As tagged, else the first of [artists]. */
    val albumArtist: String,
    val albumId: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val genre: String,
    val gainTrackDb: Float?,
    val gainAlbumDb: Float?,
)

/** Reads [tags] with the key names of FFmpeg, which translates some of each format and passes on the rest. */
internal fun readTrackTags(path: Path, tags: Map<String, String>): TrackTags {
    fun first(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> tags[key].normalizeMetadataText()?.takeIf { it.isNotEmpty() } }

    val fileName = FileName.parse(path.fileName.toString().substringBeforeLast('.'))
    val credit = first("artist", "artists", "tpe1", "author", "performer") ?: fileName.artist
    val artists = credit?.splitArtistsByDelimiters(ARTIST_DELIMITERS).orEmpty().ifEmpty { listOf(UNKNOWN_ARTIST) }
    val album = first("album", "talb", "\u00A9alb") ?: albumFolder(path)?.fileName?.toString().orEmpty()
    val taggedAlbumArtist = first("album_artist", "albumartist", "album artist", "band", "tpe2", "aart")
        ?.let(::joinedCredit)

    val upperCaseTags by lazy { tags.entries.associate { (key, value) -> key.uppercase() to arrayOf(value) } }
    val hasGain = tags.keys.any { it.startsWith("replaygain_") || it.startsWith("r128_") }
    return TrackTags(
        title = first("title", "tit2", "\u00A9nam") ?: fileName.title,
        artist = credit?.let(::joinedCredit) ?: UNKNOWN_ARTIST,
        artists = artists,
        album = album,
        albumArtist = taggedAlbumArtist ?: artists.first(),
        albumId = albumId(album, taggedAlbumArtist, path),
        trackNumber = firstNumber(first("track", "tracknumber", "trck", "trkn")) ?: fileName.track,
        discNumber = firstNumber(first("disc", "discnumber", "disk", "tpos")) ?: fileName.disc,
        year = YEAR_TAGS.firstNotNullOfOrNull { first(it)?.let(::yearOf) } ?: 0,
        genre = GenreParser.split(first("genre", "tcon", "\u00A9gen")).joinToString(", "),
        gainTrackDb = if (hasGain) ReplayGainTags.gainDb(upperCaseTags, ReplayGainTags.TRACK) else null,
        gainAlbumDb = if (hasGain) ReplayGainTags.gainDb(upperCaseTags, ReplayGainTags.ALBUM) else null,
    )
}

/**
 * The year in a date of any usual form: `2019`, `2019-05-01`, `20190501`, `01.05.2019`,
 * `May 1, 2019`. Null when no number in it can be one.
 */
internal fun yearOf(date: String): Int? {
    for (number in NUMBER.findAll(date)) {
        val digits = number.value
        val candidates = when (digits.length) {
            4 -> listOf(digits)
            // yyyymmdd before ddmmyyyy, with an optional time behind it.
            8, 12, 14 -> listOf(digits.take(4), digits.substring(4, 8))
            6 -> listOf(digits.take(4))
            else -> continue
        }
        candidates.firstNotNullOfOrNull { it.toInt().takeIf(PLAUSIBLE_YEARS::contains) }?.let { return it }
    }
    return null
}

/**
 * Songs of one title and one album artist are one album wherever they are. Without an album
 * artist the folder takes its place: a compilation stays together, and another artist's album of
 * the same title stays apart.
 */
private fun albumId(album: String, albumArtist: String?, path: Path): Long {
    val owner = if (albumArtist != null) "artist\n${foldText(albumArtist)}" else "folder\n${albumFolder(path)}"
    return stableHash("${foldText(album)}\n$owner")
}

/** The song's folder, or the one above it for the discs of a set. */
private fun albumFolder(path: Path): Path? {
    val folder = path.parent ?: return null
    val isDisc = folder.fileName != null && DISC_FOLDER.matches(folder.fileName.toString())
    return if (isDisc) folder.parent ?: folder else folder
}

/** FFmpeg joins repeated artist fields with a semicolon. */
private fun joinedCredit(credit: String): String =
    formatArtistCredit(credit.replace(REPEATED_FIELD, ", "), emptyList())

/** The 3 of `3`, `03`, `3/12` and `3 of 12`. */
private fun firstNumber(text: String?): Int? = text?.let(NUMBER::find)?.value?.toIntOrNull()

/** FNV-1a. Album ids are stored and compared across runs, so the function may not change. */
internal fun stableHash(text: String): Long {
    var hash = -0x340d631b7bdddcdbL
    for (char in text) {
        hash = (hash xor char.code.toLong()) * 0x100000001b3L
    }
    return hash and Long.MAX_VALUE
}

/** What a file is called where it has no tags: `1-03 Artist - Title`, `03. Title`. */
private class FileName(val title: String, val artist: String?, val track: Int, val disc: Int) {
    companion object {
        fun parse(name: String): FileName {
            val numbered = NUMBERED_NAME.matchEntire(name)
            val rest = (numbered?.groupValues?.get(3) ?: name).trim()
            val dash = rest.indexOf(" - ")
            val title = if (dash > 0) rest.substring(dash + 3).trim() else rest
            return FileName(
                title = title.ifEmpty { name },
                artist = if (dash > 0) rest.substring(0, dash).trim() else null,
                track = numbered?.groupValues?.get(2)?.toInt() ?: 0,
                disc = numbered?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            )
        }

        // A bare number only counts with a zero in front: "24 Songs" is a title.
        private val NUMBERED_NAME = Regex("""(?:(\d)-)?(\d{1,3}(?=\s*[-._)]\s)|0\d(?=[\s._-]))\s*[-._)]?\s*(\S.*)""")
    }
}

/** As the Android app splits by default. */
internal val ARTIST_DELIMITERS = listOf(";", ",", "&")
private val YEAR_TAGS = listOf("date", "year", "tdrc", "tyer", "\u00A9day", "tdrl", "originaldate", "originalyear", "tdor")
private val PLAUSIBLE_YEARS = 1000..2999
private val NUMBER = Regex("""\d+""")
private val REPEATED_FIELD = Regex("""\s*;\s*""")
private val DISC_FOLDER = Regex("""(?:cd|dis[ck])\s*[-_.]?\s*\d{1,2}(?:\D.*)?""", RegexOption.IGNORE_CASE)
