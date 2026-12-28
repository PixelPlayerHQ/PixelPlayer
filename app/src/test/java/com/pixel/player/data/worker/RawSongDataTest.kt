package com.pixel.player.data.worker

import com.pixel.player.data.database.SongEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RawSongDataTest {

    private val raw = RawSongData(
        id = 42L,
        albumId = 7_345_298_110_233L,
        artistId = 5_120_998_331_874L,
        filePath = "/storage/emulated/0/Music/Album/01.flac",
        parentDir = "/storage/emulated/0/Music/Album",
        mimeType = "audio/flac",
        title = "01",
        artist = "Main Artist",
        album = "Album",
        albumArtist = null,
        duration = 180_000L,
        trackNumber = 0,
        discNumber = null,
        year = 0,
        dateAdded = 1_700_000_000L,
        dateModified = 1_690_000_000L,
        genre = null
    )

    /** What a full scan stores for [raw]: embedded tags over MediaStore's text, and the app's own ids. */
    private val stored = scanned(raw).copy(
        title = "Embedded Title",
        artistName = "Main Artist; Guest",
        albumName = "Album (Deluxe)",
        albumArtist = "Main Artist",
        trackNumber = 1,
        discNumber = 1,
        year = 2024,
        genre = "Pop",
        artistId = 3L,
        albumArtistId = 3L,
        albumId = 9L
    )

    private fun scanned(raw: RawSongData): SongEntity =
        raw.toSongEntity(contentUriString = "content://media/external/audio/media/${raw.id}", albumArtUriString = null)

    private fun isUnchanged(raw: RawSongData, stored: SongEntity?, repairPending: Boolean = false) =
        isSongUnchanged(raw, stored, metadataCharsetRepairPending = repairPending)

    @Test
    fun `a file indexed by a full scan is skipped although its tags and ids differ from MediaStore`() {
        assertTrue(isUnchanged(raw, stored))
    }

    @Test
    fun `text MediaStore reads differently does not make an untouched file changed`() {
        assertTrue(isUnchanged(raw.copy(title = "Other", artist = "Other", album = "Other", albumId = 1L), stored))
    }

    @Test
    fun `new, moved, replaced and edited files are processed again`() {
        // MediaStore gave the file a new id, so no row is stored under it.
        assertFalse(isUnchanged(raw.copy(id = 43L), stored = null))
        mapOf(
            "moved or renamed" to raw.copy(filePath = "/storage/emulated/0/Music/Album/01 - Title.flac"),
            "tags edited" to raw.copy(dateModified = raw.dateModified + 1),
            "replaced by an older file" to raw.copy(dateModified = raw.dateModified - 1),
            "replaced keeping its date" to raw.copy(duration = raw.duration + 1),
            "added again" to raw.copy(dateAdded = raw.dateAdded + 1)
        ).forEach { (case, changed) ->
            assertFalse(isUnchanged(changed, stored), case)
        }
    }

    @Test
    fun `user edits survive on an untouched file and are merged once the file changes`() {
        val edited = stored.copy(
            title = "My title",
            artistName = "My artist",
            albumName = "My album",
            titleUserEdited = true,
            artistUserEdited = true,
            albumUserEdited = true,
            genreUserEdited = true
        )

        assertTrue(isUnchanged(raw, edited))
        assertTrue(isUnchanged(raw, edited, repairPending = true))
        assertFalse(isUnchanged(raw.copy(dateModified = raw.dateModified + 1), edited))
    }

    @Test
    fun `a row without MediaStore dates is processed once`() {
        val legacy = stored.copy(mediaStoreDateAdded = 0L, mediaStoreDateModified = 0L)
        // Also when the date it was added is all that is known and matches MediaStore.
        val sameDates = raw.copy(dateModified = raw.dateAdded)

        assertFalse(isUnchanged(raw, legacy))
        assertFalse(isUnchanged(sameDates, legacy))
        assertTrue(isUnchanged(sameDates, scanned(sameDates)))
    }

    @Test
    fun `the charset repair revisits untouched files with damaged text only`() {
        val intact = scanned(raw.copy(title = "Forêt", album = "Château", albumArtist = "Céline", genre = "Variété"))
        val intactRaw = raw.copy(title = "Forêt", album = "Château")
        assertTrue(isUnchanged(intactRaw, intact, repairPending = true))

        mapOf(
            "title" to intact.copy(title = "For\uFFFDt"),
            "artist" to intact.copy(artistName = "C\uFFFDline"),
            "album" to intact.copy(albumName = "Ch\uFFFDteau"),
            "album artist" to intact.copy(albumArtist = "C\uFFFDline"),
            "genre" to intact.copy(genre = "Vari\uFFFDt\uFFFD"),
            "misread album artist" to intact.copy(albumArtist = "CÃ©line"),
            "misread genre" to intact.copy(genre = "VariÃ©tÃ©")
        ).forEach { (field, damaged) ->
            assertFalse(isUnchanged(intactRaw, damaged, repairPending = true), field)
            // The repair runs once; afterwards the row is only read again when its file changes.
            assertTrue(isUnchanged(intactRaw, damaged), field)
        }
    }

    @Test
    fun `scan batches keep albums whole up to twice the batch size`() {
        fun album(id: Long, songIds: LongRange) = songIds.map { raw.copy(id = it, albumId = id) }
        val songs = album(1L, 1L..3L) + album(2L, 4L..6L) + album(3L, 7L..16L) + album(4L, 17L..17L)

        val batches = scanBatches(songs, batchSize = 4)

        assertEquals(listOf(1L..6L, 7L..14L, 15L..17L), batches.map { it.first().id..it.last().id })
        assertEquals(songs, batches.flatten())
        assertTrue(scanBatches(emptyList(), batchSize = 4).isEmpty())
    }

    @Test
    fun `a date added that MediaStore has in milliseconds or microseconds is stored in milliseconds`() {
        assertEquals(1_600_000_000_000L, scanned(raw.copy(dateAdded = 1_600_000_000_000L)).dateAdded)
        assertEquals(1_600_000_000_000L, scanned(raw.copy(dateAdded = 1_600_000_000_000_000L)).dateAdded)
    }

    @Test
    fun `date added is stored in milliseconds next to MediaStore's own value`() {
        val entity = scanned(raw)

        assertEquals(1_700_000_000_000L, entity.dateAdded)
        assertEquals(1_700_000_000L, entity.mediaStoreDateAdded)
    }

    @Test
    fun `a CUE track is read again when its sheet says something else, whatever the dates`() {
        val track = raw.copy(
            title = "One", albumArtist = "Main Artist", trackNumber = 1, discNumber = 1, year = 1999, genre = "Rock",
            cueStartMs = 1_000L, cueEndMs = 181_000L, cueImageId = 7L
        )
        val storedTrack = scanned(track)

        assertTrue(isUnchanged(track, storedTrack))
        mapOf(
            "window" to track.copy(cueStartMs = 2_000L, cueEndMs = 182_000L),
            "title" to track.copy(title = "Two"),
            "artist" to track.copy(artist = "Guest"),
            "album" to track.copy(album = "Other"),
            "album artist" to track.copy(albumArtist = "Other"),
            "track number" to track.copy(trackNumber = 2),
            "disc number" to track.copy(discNumber = 2),
            "year" to track.copy(year = 2000),
            "genre" to track.copy(genre = null)
        ).forEach { (field, changed) -> assertFalse(isUnchanged(changed, storedTrack), field) }
    }

    @Test
    fun `what a match filled in for a CUE track does not make it changed on every sync`() {
        val track = raw.copy(artist = "<unknown>", cueStartMs = 0L, cueEndMs = 180_000L)
        val matched = scanned(track).copy(artistName = "Main Artist", year = 1999, mbRecordingId = "recording")

        assertTrue(isUnchanged(track, matched))
        assertFalse(isUnchanged(track.copy(title = "Corrected"), matched))
        assertFalse(isUnchanged(track, matched.copy(mbRecordingId = null)))
    }
}
