package com.pixel.player.data.media

import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SongTagFormTest {

    private val song = Song.emptySong().copy(
        id = "1",
        title = "track01",
        artist = "Unknown Artist",
        album = "Download",
        trackNumber = 0,
        lyrics = "Picked lyrics"
    )

    private fun tags(
        title: String? = null,
        artists: List<String> = emptyList(),
        album: String? = null,
        composer: String? = null,
        lyrics: String? = null,
        trackNumber: Int? = null,
        replayGainTrackGainDb: Float? = null
    ) = AudioMetadata(
        title = title, artist = artists.firstOrNull(), artists = artists, albumArtist = null, album = album,
        genre = null, composer = composer, lyrics = lyrics, durationMs = null, trackNumber = trackNumber,
        discNumber = null, year = null, bitrate = null, sampleRate = null, artwork = null,
        replayGainTrackGainDb = replayGainTrackGainDb
    )

    @Test
    fun `names the library made up for a file without tags are not offered as values`() {
        val form = SongTagForm.of(song, tags())

        assertEquals(SongTagForm(title = "track01", lyrics = "Picked lyrics"), form)
        assertEquals(SongTagChanges(title = "New"), form.copy(title = "New").changesFrom(form))
    }

    @Test
    fun `only the fields that differ are changes`() {
        val original = SongTagForm.of(
            song,
            tags(title = "Title", artists = listOf("One", "Two"), composer = "Composer", trackNumber = 3, replayGainTrackGainDb = -6.54f)
        )

        assertEquals(SongTagChanges(), original.changesFrom(original))
        assertEquals(SongTagChanges(), original.copy(title = " Title ").changesFrom(original))
        assertEquals(
            SongTagChanges(composer = "", trackNumber = 0, discNumber = 2, replayGainTrackGainDb = ""),
            original.copy(composer = "", trackNumber = " ", discNumber = "2/3", replayGainTrackGainDb = "").changesFrom(original)
        )
        // Not a number.
        assertEquals(SongTagChanges(), original.copy(trackNumber = "three").changesFrom(original))
    }

    @Test
    fun `tags read later fill only the fields the user has not touched`() {
        val fromLibrary = SongTagForm.of(song, file = null)
        val typed = fromLibrary.copy(title = "Typed")
        val fromFile = SongTagForm.of(song, tags(title = "Title", album = "Album", composer = "Composer"))

        val form = typed.rebased(fromLibrary, fromFile)

        assertEquals(fromFile.copy(title = "Typed"), form)
        assertEquals(SongTagChanges(title = "Typed"), form.changesFrom(fromFile))
    }

    @Test
    fun `the lyrics of the library win over those of the file`() {
        assertEquals("Picked lyrics", SongTagForm.of(song, tags(lyrics = "File lyrics")).lyrics)
        assertEquals("File lyrics", SongTagForm.of(song.copy(lyrics = null), tags(lyrics = "File lyrics")).lyrics)
    }
}
