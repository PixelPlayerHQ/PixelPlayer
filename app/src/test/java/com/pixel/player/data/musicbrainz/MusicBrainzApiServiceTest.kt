package com.pixel.player.data.musicbrainz

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.jupiter.api.Test

class MusicBrainzApiServiceTest {
    @Test
    fun `recording query escapes lucene syntax`() {
        val query = MusicBrainzApiService.buildRecordingQuery(
            title = "Love (Live): Part II",
            artist = "AC/DC",
            album = "Hits + More",
            durationMs = null
        )

        assertThat(query).contains("recording:\"Love \\(Live\\)\\: Part II\"")
        assertThat(query).contains("artist:\"AC\\/DC\"")
        assertThat(query).contains("release:\"Hits \\+ More\"")
    }

    @Test
    fun `the album ranks results but is not required`() {
        val query = MusicBrainzApiService.buildRecordingQuery("Numb", "Linkin Park", "Download", 187_000L)

        // MediaStore reports the folder as the album of a file without an album tag.
        assertThat(query).isEqualTo("+recording:\"Numb\" +artist:\"Linkin Park\" release:\"Download\"")
    }

    @Test
    fun `a file without an artist tag is searched by both readings of its name and by length`() {
        val query = MusicBrainzApiService.buildRecordingQuery("Linkin Park - Numb", null, "Download", 187_000L)

        assertThat(query).isEqualTo(
            "+(recording:\"Linkin Park \\- Numb\"" +
                " (+recording:\"Numb\" +artist:\"Linkin Park\")" +
                " (+recording:\"Linkin Park\" +artist:\"Numb\"))" +
                " +dur:[177000 TO 197000]"
        )
        assertThat(MusicBrainzApiService.buildRecordingQuery("Numb", null, null, null))
            .isEqualTo("+(recording:\"Numb\")")
    }

    @Test
    fun `parser returns canonical ids and prioritizes matching official release`() {
        val response = JSONObject(
            """
            {
              "recordings": [{
                "id": "recording-id",
                "score": 82,
                "title": "Track Name",
                "length": 201000,
                "first-release-date": "2020-04-03",
                "artist-credit": [{
                  "name": "Main Artist",
                  "artist": {"id": "artist-id", "name": "Main Artist"}
                }],
                "releases": [
                  {"id": "bootleg-id", "title": "Other Album", "status": "Bootleg"},
                  {"id": "release-id", "title": "Target Album", "status": "Official", "date": "2020-04-03"}
                ]
              }]
            }
            """.trimIndent()
        )

        val result = MusicBrainzApiService.parseSearchResponse(
            json = response,
            expectedTitle = "Track Name",
            expectedArtist = "Main Artist",
            expectedAlbum = "Target Album",
            expectedDurationMs = 200500
        ).single()

        assertThat(result.recordingId).isEqualTo("recording-id")
        assertThat(result.releaseId).isEqualTo("release-id")
        assertThat(result.artistId).isEqualTo("artist-id")
        assertThat(result.year).isEqualTo(2020)
        assertThat(result.score).isEqualTo(100)
    }

    @Test
    fun `a live version of the wrong length ranks below the studio version and is no perfect match`() {
        fun recording(id: String, lengthMs: Int) = """
            {"id": "$id", "score": 100, "title": "Comfortably Numb", "length": $lengthMs,
             "artist-credit": [{"name": "Pink Floyd", "artist": {"id": "artist-id"}}]}
        """
        val response = JSONObject(
            """{"recordings": [${recording("live", 550_000)}, ${recording("close", 387_000)}, ${recording("studio", 382_500)}]}"""
        )

        val matches = MusicBrainzApiService.parseSearchResponse(
            json = response,
            expectedTitle = "Comfortably Numb",
            expectedArtist = "Pink Floyd",
            expectedAlbum = null,
            expectedDurationMs = 382_000
        )

        assertThat(matches.map { it.recordingId to it.score })
            .containsExactly("studio" to 100, "close" to 100, "live" to 88)
            .inOrder()
    }

    @Test
    fun `duration mismatch lowers otherwise similar result`() {
        val response = JSONObject(
            """
            {"recordings": [{
              "id": "recording-id",
              "score": 75,
              "title": "Track",
              "length": 280000,
              "artist-credit": [{"name": "Artist", "artist": {"id": "artist-id"}}]
            }]}
            """.trimIndent()
        )

        val result = MusicBrainzApiService.parseSearchResponse(
            json = response,
            expectedTitle = "Track",
            expectedArtist = "Artist",
            expectedAlbum = null,
            expectedDurationMs = 180000
        ).single()

        assertThat(result.score).isEqualTo(79)
    }
}
