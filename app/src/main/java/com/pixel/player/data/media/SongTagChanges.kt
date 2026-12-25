package com.pixel.player.data.media

import androidx.annotation.StringRes
import com.pixel.player.R
import com.pixel.player.data.media.InvalidTagsException.FieldName
import com.pixel.player.utils.EmbeddedLyricsInspector

/**
 * What an edit changes in a song's tags. A null field stays exactly as the file has it. A blank
 * text, or a number of 0, removes the field from the file. Every tag writer follows this, so a
 * caller only names what the user changed, never what the library happens to know about a song.
 */
data class SongTagChanges(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val composer: String? = null,
    val genre: String? = null,
    val lyrics: String? = null,
    /** Keeps the total of a "3/12" field. */
    val trackNumber: Int? = null,
    /** Keeps the total of a "1/2" field. */
    val discNumber: Int? = null,
    /** In dB, such as "-6.54". */
    val replayGainTrackGainDb: String? = null,
    /** In dB, such as "-6.54". */
    val replayGainAlbumGainDb: String? = null,
    val coverArt: CoverArtUpdate? = null,
    val customMetadata: CustomMetadataChanges = CustomMetadataChanges(),
) {
    val isEmpty: Boolean get() = this == SongTagChanges()

    /** These changes trimmed and in the form the tags store them, or an [InvalidTagsException]. */
    internal fun validated(): Result<SongTagChanges> = runCatching {
        fun text(value: String?, @StringRes field: Int, maxLength: Int): String? = value?.trim()?.also {
            if (it.length > maxLength) {
                throw InvalidTagsException(R.string.tag_error_too_long, FieldName(field), maxLength)
            }
        }

        fun gain(value: String?, @StringRes field: Int): String? = value?.trim()?.let { text ->
            if (text.isEmpty()) {
                text
            } else {
                ReplayGainTags.formatDb(
                    ReplayGainTags.parseDb(text)
                        ?: throw InvalidTagsException(R.string.tag_error_gain, FieldName(field))
                )
            }
        }

        if (title != null && title.isBlank()) throw InvalidTagsException(R.string.tag_error_no_title)
        copy(
            title = text(title, R.string.song_field_title, MAX_NAME_LENGTH),
            artist = text(artist, R.string.song_field_artist, MAX_NAME_LENGTH),
            album = text(album, R.string.song_field_album, MAX_NAME_LENGTH),
            albumArtist = text(albumArtist, R.string.song_field_album_artist, MAX_NAME_LENGTH),
            composer = text(composer, R.string.song_field_composer, MAX_NAME_LENGTH),
            genre = text(genre, R.string.song_field_genre, MAX_GENRE_LENGTH),
            lyrics = text(lyrics, R.string.lyrics, MAX_LYRICS_LENGTH),
            replayGainTrackGainDb = gain(replayGainTrackGainDb, R.string.song_field_replaygain_track_db),
            replayGainAlbumGainDb = gain(replayGainAlbumGainDb, R.string.song_field_replaygain_album_db),
            customMetadata = validateCustomMetadataChanges(customMetadata).getOrThrow(),
        )
    }

    private companion object {
        const val MAX_NAME_LENGTH = 500
        const val MAX_GENRE_LENGTH = 100
        const val MAX_LYRICS_LENGTH = 50_000
    }
}

/**
 * The named text fields of a tag, such as TagLib's property map or a list of Vorbis comments.
 * Names match in any letter case.
 */
internal interface TagFields {
    val names: Collection<String>

    operator fun get(name: String): List<String>

    /** Replaces every field called [name]; an empty list removes them. */
    operator fun set(name: String, values: List<String>)
}

/**
 * Applies the text fields of [changes], which must be [SongTagChanges.validated]. A field some
 * taggers store under another name loses that one too, or the old value would come back: the
 * reader falls back to the same names.
 */
internal fun TagFields.applyText(changes: SongTagChanges) {
    replace(changes.title, "TITLE")
    replace(changes.artist, "ARTIST")
    replace(changes.album, "ALBUM")
    replace(changes.albumArtist, "ALBUMARTIST", "ALBUM ARTIST", "BAND")
    replace(changes.composer, "COMPOSER", "TCOM")
    replace(changes.genre, "GENRE")
    changes.lyrics?.let { lyrics ->
        names.filter(EmbeddedLyricsInspector::isLyricsKey).forEach { this[it] = emptyList() }
        replace(lyrics, "LYRICS")
    }
    replaceNumber(changes.trackNumber, "TRACKNUMBER", "TRACK")
    replaceNumber(changes.discNumber, "DISCNUMBER", "DISC")
    replaceGain(changes.replayGainTrackGainDb, ReplayGainTags.TRACK)
    replaceGain(changes.replayGainAlbumGainDb, ReplayGainTags.ALBUM)
    changes.customMetadata.fields.forEach { replace(it.value.orEmpty(), it.key) }
}

private fun TagFields.replace(value: String?, name: String, vararg otherNames: String) {
    if (value == null) return
    otherNames.forEach { this[it] = emptyList() }
    this[name] = if (value.isBlank()) emptyList() else listOf(value)
}

private fun TagFields.replaceNumber(number: Int?, name: String, otherName: String) {
    if (number == null) return
    val current = (this[name] + this[otherName]).firstOrNull { it.isNotBlank() }
    replace(numberWithTotal(number, current?.substringAfter('/', "")), name, otherName)
}

/** "3/12", "3" without a [total], or "" for no number. */
internal fun numberWithTotal(number: Int, total: String?): String = when {
    number <= 0 -> ""
    total.isNullOrBlank() || total.trim() == "0" -> number.toString()
    else -> "$number/${total.trim()}"
}

private fun TagFields.replaceGain(gain: String?, names: ReplayGainTags.Names) {
    if (gain == null) return
    val hasR128 = this[names.r128].isNotEmpty()
    replace(gain, names.replayGain, names.replayGainDb, names.r128)
    val gainDb = ReplayGainTags.parseDb(gain)
    // Opus players read the R128 tag, so it has to agree with the new gain.
    if (hasR128 && gainDb != null) this[names.r128] = listOf(ReplayGainTags.formatR128(gainDb))
}

/**
 * [pictures] with [cover] as the front cover: it comes first, in place of the old front cover or,
 * without one, of a picture whose type says nothing. All other pictures stay.
 */
internal fun <T> withFrontCover(pictures: List<T>, cover: T, typeOf: (T) -> Int?): List<T> {
    val replaced = pictures.indexOfFirst { typeOf(it) == PICTURE_TYPE_FRONT_COVER }.takeIf { it >= 0 }
        ?: pictures.indexOfFirst { typeOf(it).let { type -> type == null || type == PICTURE_TYPE_OTHER } }
    return listOf(cover) + pictures.filterIndexed { index, _ -> index != replaced }
}

internal const val PICTURE_TYPE_OTHER = 0
internal const val PICTURE_TYPE_FRONT_COVER = 3
