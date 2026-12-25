package com.pixel.player.data.media

import com.pixel.player.data.model.Song
import java.util.Locale

/** The text fields of the song editor as they are typed. */
data class SongTagForm(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val genre: String = "",
    val lyrics: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val replayGainTrackGainDb: String = "",
    val replayGainAlbumGainDb: String = ""
) {
    /** This form with every field that still holds its [old] value replaced by the [new] one. */
    fun rebased(old: SongTagForm, new: SongTagForm): SongTagForm {
        fun pick(field: (SongTagForm) -> String) = if (field(this) == field(old)) field(new) else field(this)
        return SongTagForm(
            title = pick(SongTagForm::title),
            artist = pick(SongTagForm::artist),
            album = pick(SongTagForm::album),
            albumArtist = pick(SongTagForm::albumArtist),
            composer = pick(SongTagForm::composer),
            genre = pick(SongTagForm::genre),
            lyrics = pick(SongTagForm::lyrics),
            trackNumber = pick(SongTagForm::trackNumber),
            discNumber = pick(SongTagForm::discNumber),
            replayGainTrackGainDb = pick(SongTagForm::replayGainTrackGainDb),
            replayGainAlbumGainDb = pick(SongTagForm::replayGainAlbumGainDb)
        )
    }

    /** What differs from [original], so that saving leaves every other field of the file alone. */
    fun changesFrom(original: SongTagForm): SongTagChanges {
        fun text(field: (SongTagForm) -> String): String? =
            field(this).trim().takeIf { it != field(original).trim() }

        fun number(field: (SongTagForm) -> String): Int? {
            val text = text(field) ?: return null
            return if (text.isEmpty()) 0 else text.substringBefore('/').trim().toIntOrNull()
        }

        return SongTagChanges(
            title = text(SongTagForm::title),
            artist = text(SongTagForm::artist),
            album = text(SongTagForm::album),
            albumArtist = text(SongTagForm::albumArtist),
            composer = text(SongTagForm::composer),
            genre = text(SongTagForm::genre),
            lyrics = text(SongTagForm::lyrics),
            trackNumber = number(SongTagForm::trackNumber),
            discNumber = number(SongTagForm::discNumber),
            replayGainTrackGainDb = text(SongTagForm::replayGainTrackGainDb),
            replayGainAlbumGainDb = text(SongTagForm::replayGainAlbumGainDb)
        )
    }

    companion object {
        /**
         * The fields of [song] as its [file] has them, or as the library does when the file could
         * not be read. The library gives a song without tags its folder as the album and a name
         * for the unknown artist, which are not values to edit. Lyrics come from the library
         * first: the user may have picked better ones than the file holds.
         */
        fun of(song: Song, file: AudioMetadata?): SongTagForm = SongTagForm(
            title = file?.title ?: song.title,
            artist = if (file == null) song.displayArtist else file.artists.joinToString(", "),
            album = if (file == null) song.album else file.album.orEmpty(),
            albumArtist = (if (file == null) song.albumArtist else file.albumArtist).orEmpty(),
            composer = file?.composer.orEmpty(),
            genre = (if (file == null) song.genre else file.genre).orEmpty(),
            lyrics = song.lyrics?.takeIf { it.isNotBlank() } ?: file?.lyrics.orEmpty(),
            trackNumber = numberText(if (file == null) song.trackNumber else file.trackNumber),
            discNumber = numberText(if (file == null) song.discNumber else file.discNumber),
            replayGainTrackGainDb = gainText(file?.replayGainTrackGainDb),
            replayGainAlbumGainDb = gainText(file?.replayGainAlbumGainDb)
        )

        private fun numberText(number: Int?): String = number?.takeIf { it > 0 }?.toString().orEmpty()

        private fun gainText(gainDb: Float?): String = gainDb?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
    }
}
