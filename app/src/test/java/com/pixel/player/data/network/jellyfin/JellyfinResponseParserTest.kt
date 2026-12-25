package com.pixel.player.data.network.jellyfin

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JellyfinResponseParserTest {

    private fun playlist(mediaType: String?) = JSONObject().apply {
        put("Id", "playlist-1")
        put("Name", "Roadtrip")
        if (mediaType != null) put("MediaType", mediaType)
    }

    @Test
    fun `audio playlists are kept`() {
        assertTrue(JellyfinResponseParser.isAudioPlaylist(playlist("Audio")))
        assertTrue(JellyfinResponseParser.isAudioPlaylist(playlist("audio")))
    }

    @Test
    fun `mixed content playlists on Jellyfin 10 10 and newer are kept`() {
        assertTrue(JellyfinResponseParser.isAudioPlaylist(playlist(null)))
        assertTrue(JellyfinResponseParser.isAudioPlaylist(playlist("")))
        assertTrue(JellyfinResponseParser.isAudioPlaylist(playlist("Unknown")))
    }

    @Test
    fun `playlists of another media type are rejected`() {
        assertFalse(JellyfinResponseParser.isAudioPlaylist(playlist("Video")))
        assertFalse(JellyfinResponseParser.isAudioPlaylist(playlist("Photo")))
        assertFalse(JellyfinResponseParser.isAudioPlaylist(playlist("Book")))
    }

    private fun item(type: String?, mediaType: String?) = JSONObject().apply {
        put("Id", "item-1")
        put("Name", "Track")
        if (type != null) put("Type", type)
        if (mediaType != null) put("MediaType", mediaType)
    }

    @Test
    fun `tracks are kept as playlist items`() {
        assertTrue(JellyfinResponseParser.isAudioItem(item("Audio", "Audio")))
        assertTrue(JellyfinResponseParser.isAudioItem(item(null, "Audio")))
        assertTrue(JellyfinResponseParser.isAudioItem(item("Audio", null)))
    }

    @Test
    fun `non-audio children of a mixed playlist are skipped`() {
        assertFalse(JellyfinResponseParser.isAudioItem(item("Episode", "Video")))
        assertFalse(JellyfinResponseParser.isAudioItem(item("Movie", "Video")))
        assertFalse(JellyfinResponseParser.isAudioItem(item("Photo", "Photo")))
        assertFalse(JellyfinResponseParser.isAudioItem(item(null, null)))
    }

    @Test
    fun `parseSong maps ParentIndexNumber to the disc and IndexNumber to the track`() {
        val song = JellyfinResponseParser.parseSong(
            JSONObject(
                """{"Id": "song-1", "Name": "What'd I Miss", "Album": "Hamilton", "IndexNumber": 1, "ParentIndexNumber": 2}"""
            )
        )

        assertThat(song.discNumber).isEqualTo(2)
        assertThat(song.trackNumber).isEqualTo(1)
    }

    @Test
    fun `parseSong reports disc zero when ParentIndexNumber is missing`() {
        val song = JellyfinResponseParser.parseSong(
            JSONObject("""{"Id": "song-1", "Name": "Single", "IndexNumber": 4}""")
        )

        assertThat(song.discNumber).isEqualTo(0)
        assertThat(song.trackNumber).isEqualTo(4)
    }

    private fun withGenres(vararg genres: String) = JSONObject().apply {
        put("Id", "item-1")
        put("Name", "Track")
        put("Genres", JSONArray(genres.toList()))
    }

    @Test
    fun `songs and albums keep every genre Jellyfin lists`() {
        val json = withGenres("House", "Electronic", "house")

        assertEquals("House; Electronic", JellyfinResponseParser.parseSong(json).genre)
        assertEquals("House; Electronic", JellyfinResponseParser.parseAlbum(json).genre)
    }

    @Test
    fun `a single genre is kept as written and no genre stays null`() {
        assertEquals("Rap/Hip-Hop", JellyfinResponseParser.parseSong(withGenres("Rap/Hip-Hop")).genre)
        assertNull(JellyfinResponseParser.parseSong(withGenres()).genre)
    }

    @Test
    fun `parseSong extracts UserData IsFavorite and DateCreated`() {
        val song = JellyfinResponseParser.parseSong(
            JSONObject(
                """
                {
                  "Id": "song-fav",
                  "Name": "Liked Track",
                  "DateCreated": "2026-11-19T12:00:00Z",
                  "UserData": { "PlayCount": 7, "IsFavorite": true }
                }
                """.trimIndent()
            )
        )

        assertTrue(song.isFavorite)
        assertEquals(7, song.playCount)
        assertThat(song.dateAdded).isGreaterThan(0L)

        val plainSong = JellyfinResponseParser.parseSong(
            JSONObject("""{"Id": "song-plain", "Name": "Plain Track"}""")
        )
        assertFalse(plainSong.isFavorite)
        assertEquals(0L, plainSong.dateAdded)
    }

    @Test
    fun `the server's normalization gains are read, and stay unknown when it sends none`() {
        val song = JellyfinResponseParser.parseSong(
            item("Audio", "Audio").put("NormalizationGain", -7.5).put("AlbumNormalizationGain", JSONObject.NULL)
        )

        assertEquals(-7.5f, song.replayGainTrackDb)
        assertNull(song.replayGainAlbumDb)
        assertNull(JellyfinResponseParser.parseSong(item("Audio", "Audio")).replayGainTrackDb)
    }
}
