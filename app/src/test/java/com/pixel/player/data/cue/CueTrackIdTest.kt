package com.pixel.player.data.cue

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CueTrackIdTest {

    @Test
    fun `cue track ids are stable, positive and in the reserved range`() {
        val first = cueTrackId("/storage/emulated/0/Music/Album/album.cue|Album.flac|1")
        val again = cueTrackId("/storage/emulated/0/Music/Album/album.cue|Album.flac|1")
        val otherTrack = cueTrackId("/storage/emulated/0/Music/Album/album.cue|Album.flac|2")
        val otherAlbum = cueTrackId("/storage/emulated/0/Music/Album2/album.cue|Album2.flac|1")

        assertEquals(first, again)
        assertNotEquals(first, otherTrack)
        assertNotEquals(first, otherAlbum)

        for (id in listOf(first, otherTrack, otherAlbum)) {
            assertTrue(id >= CUE_SONG_ID_BASE, "id $id must be >= base")
            assertTrue(id < CUE_SONG_ID_BASE + CUE_SONG_ID_SPAN, "id $id must stay below the parked-id range")
            // Positive keeps the song a local library song (SongSource);
            // below Long.MAX_VALUE / 2 keeps it clear of LocalSongStore.parkedId().
            assertTrue(id > 0L)
            assertTrue(id < Long.MAX_VALUE / 2)
        }
    }
}
