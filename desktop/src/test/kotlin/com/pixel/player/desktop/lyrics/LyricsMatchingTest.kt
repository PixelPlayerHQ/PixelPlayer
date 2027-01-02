package com.pixel.player.desktop.lyrics

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import org.junit.jupiter.api.Test

internal fun song(title: String, artist: String = "Artist", seconds: Int = 200, id: Long = 7, file: String = "song.flac") = Track(
    id = id, path = "/Music/$file", title = title, artist = artist, album = "Album", albumArtist = artist, albumId = 0,
    trackNumber = 1, discNumber = 1, year = 2020, genre = "", durationMs = seconds * 1000L,
    format = AudioFormat("FLAC", 44_100, 16, 900, 2), replayGainTrackDb = null, replayGainAlbumDb = null, addedAtMs = 0, hasCover = false,
)

class LyricsMatchingTest {
    private var lastId = 0L
    private fun record(title: String, artist: String = "Artist", seconds: Double = 200.0, isSynced: Boolean = true) =
        LrcLibRecord(++lastId, title, artist, "", seconds, plainLyrics = "la", syncedLyrics = if (isSynced) "[00:01.00]la" else null)

    private fun fits(song: Track, record: LrcLibRecord) = LyricsMatching.best(song, listOf(record)).isNotEmpty()

    @Test
    fun `the same recording fits under another spelling`() {
        assertThat(fits(song("'Bout It"), record("Bout It"))).isTrue()
        assertThat(fits(song("03. Café (feat. Somebody)"), record("Cafe"))).isTrue()
        assertThat(fits(song("Song - Remastered 2011"), record("Song"))).isTrue()
        assertThat(fits(song("Song", "Simon & Garfunkel"), record("Song", "Simon and Garfunkel"))).isTrue()
        assertThat(fits(song("Song", "Don Toliver;SahBabii"), record("Song", "Don Toliver"))).isTrue()
    }

    @Test
    fun `another recording or another song does not`() {
        assertThat(fits(song("Song"), record("Song (Live)"))).isFalse()
        assertThat(fits(song("Song (Live)"), record("Song"))).isFalse()
        assertThat(fits(song("Song", file = "Song (Radio Edit).flac"), record("Song"))).isFalse()
        assertThat(fits(song("Love Song"), record("Love"))).isFalse()
        assertThat(fits(song("Song"), record("Song", "Somebody Else"))).isFalse()
        assertThat(fits(song("Song"), record("Song", seconds = 212.0))).isFalse()
        assertThat(fits(song("Song", seconds = 0), record("Song"))).isFalse()
    }

    @Test
    fun `the closest comes first, with times before without`() {
        val plain = record("Song", isSynced = false)
        val late = record("Song", seconds = 204.0)
        val exact = record("Song")
        assertThat(LyricsMatching.best(song("Song"), listOf(plain, late, exact)).first()).isEqualTo(exact)
        val unrelated = record("Something else")
        assertThat(LyricsMatching.sorted(song("Song"), listOf(unrelated, plain, exact))).containsExactly(exact, plain, unrelated).inOrder()
    }

    @Test
    fun `it asks for the recording first, then for simpler names, and never for a file`() {
        val requests = LyricsMatching.requests(song("Song (Live) [Deluxe]", "One & Two", file = "Secret.flac"))
        assertThat(requests.first()).isEqualTo(LyricsMatching.Request(title = "Song (Live)", artist = "One & Two"))
        assertThat(requests.last()).isEqualTo(LyricsMatching.Request(query = "Song One"))
        assertThat(requests.toString()).doesNotContain("Secret")
        assertThat(LyricsMatching.queryFor(song("Song", "Unknown artist"))).isEqualTo("Song")
    }
}
