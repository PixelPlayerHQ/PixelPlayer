package com.pixel.player.data.playlist

import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import org.junit.jupiter.api.Test

class M3uManagerTest {

    @Test
    fun `parser preserves marker order and reports ambiguous basenames`() {
        val songs = listOf(
            song("1", "/Music/Album/one.flac"),
            song("2", "/Music/A/shared.flac"),
            song("3", "/Music/B/shared.flac"),
        )
        val content = """
            #EXTM3U
            #PIXELPLAYER-PLAYLIST-ID:playlist-42
            /Music/Album/one.flac
            shared.flac
            missing.flac
        """.trimIndent()

        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.playlistId).isEqualTo("playlist-42")
        assertThat(result.songIds).containsExactly("1")
        assertThat(result.ambiguousEntries).containsExactly("shared.flac")
        assertThat(result.unresolvedEntries).containsExactly("missing.flac")
    }

    @Test
    fun `generator emits stable identity and cloud uri fallback`() {
        val playlist = Playlist(
            id = "playlist-42",
            name = "Road Trip",
            songIds = listOf("1", "cloud"),
        )
        val songs = listOf(
            song("1", "/Music/one.flac"),
            song("cloud", "", contentUri = "navidrome://song-cloud"),
        )

        val content = M3uManager.generateContent(playlist, songs)

        assertThat(content).contains("#PIXELPLAYER-PLAYLIST-ID:playlist-42")
        assertThat(content).contains("/Music/one.flac")
        assertThat(content).contains("navidrome://song-cloud")
    }

    @Test
    fun `cue tracks sharing an image keep their identity through an M3U round trip`() {
        val playlist = Playlist(
            id = "playlist-42",
            name = "Album",
            songIds = listOf("cue-a", "cue-b", "plain"),
        )
        val songs = listOf(
            song("cue-a", "/Music/Album/Album.flac").copy(cueStartMs = 0L, cueEndMs = 30_000L),
            song("cue-b", "/Music/Album/Album.flac").copy(cueStartMs = 30_000L, cueEndMs = 55_000L),
            song("plain", "/Music/Album/Other.flac"),
        )

        val content = M3uManager.generateContent(playlist, songs)
        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.songIds).containsExactly("cue-a", "cue-b", "plain").inOrder()
        assertThat(result.unmatchedEntries).isEmpty()
        assertThat(content).doesNotContain("SONG-ID:plain")
    }

    @Test
    fun `a song id marker for a song that is gone falls back to the path`() {
        val songs = listOf(
            song("1", "/Music/duplicate.flac"),
            song("2", "/Music/duplicate.flac"),
        )
        val content = "#PIXELPLAYER-SONG-ID:missing\n/Music/duplicate.flac"

        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.songIds).isEmpty()
        assertThat(result.ambiguousEntries).containsExactly("/Music/duplicate.flac")
    }

    @Test
    fun `duplicate exact locations are ambiguous instead of picking an arbitrary song`() {
        val songs = listOf(
            song("1", "/Music/duplicate.flac"),
            song("2", "/Music/duplicate.flac"),
        )

        val result = M3uManager.parseContent("/Music/duplicate.flac", M3uSongIndex(songs))

        assertThat(result.songIds).isEmpty()
        assertThat(result.ambiguousEntries).containsExactly("/Music/duplicate.flac")
    }

    @Test
    fun `parser preserves repeated tracks in their original order`() {
        val songs = listOf(
            song("intro", "/Music/intro.flac"),
            song("chorus", "/Music/chorus.flac"),
            song("outro", "/Music/outro.flac"),
        )
        val content = """
            /Music/intro.flac
            /Music/chorus.flac
            /Music/chorus.flac
            /Music/outro.flac
        """.trimIndent()

        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.songIds)
            .containsExactly("intro", "chorus", "chorus", "outro")
            .inOrder()
        assertThat(result.unresolvedEntries).isEmpty()
        assertThat(result.ambiguousEntries).isEmpty()
    }

    @Test
    fun `percent-encoded entries and file addresses find their songs`() {
        val songs = listOf(
            song("1", "/storage/emulated/0/Music/My Song.mp3"),
            song("2", "/storage/emulated/0/Music/Canción + más.mp3"),
        )
        val content = """
            file:///storage/emulated/0/Music/My%20Song.mp3
            file://localhost/storage/emulated/0/Music/My%20Song.mp3
            Music/Canci%C3%B3n%20+%20m%C3%A1s.mp3
        """.trimIndent()

        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.songIds).containsExactly("1", "1", "2").inOrder()
        assertThat(result.unmatchedEntries).isEmpty()
    }

    @Test
    fun `a file name that really contains a percent code is matched as written`() {
        val songs = listOf(
            song("decoded", "/Music/My Song.mp3"),
            song("literal", "/Music/My%20Song.mp3"),
            song("plain", "/Music/100% Hits.mp3"),
        )

        val result = M3uManager.parseContent("Music/My%20Song.mp3\nMusic/100% Hits.mp3", M3uSongIndex(songs))

        assertThat(result.songIds).containsExactly("literal", "plain").inOrder()
    }

    @Test
    fun `the folders of a relative path pick between songs with the same file name`() {
        val songs = listOf(
            song("a", "/storage/emulated/0/Music/Artist A/Album/01 Intro.mp3"),
            song("b", "/storage/emulated/0/Music/Artist B/Album/01 Intro.mp3"),
            song("c", "/storage/emulated/0/Music/Artist B/Live/01 Intro.mp3"),
        )
        val content = """
            Artist A/Album/01 Intro.mp3
            ..\Live\01 Intro.mp3
            D:\music\artist b\album\01 Intro.mp3
            Album/01 Intro.mp3
        """.trimIndent()

        val result = M3uManager.parseContent(content, M3uSongIndex(songs))

        assertThat(result.songIds).containsExactly("a", "c", "b").inOrder()
        assertThat(result.ambiguousEntries).containsExactly("Album/01 Intro.mp3")
    }

    @Test
    fun `files in another encoding than UTF-8 keep their accents`() {
        val songs = listOf(song("1", "/Music/Señorita.mp3"), song("2", "/Music/Déjà vu.mp3"))
        val content = "#EXTM3U\r\nMusic/Señorita.mp3\r\nMusic/Déjà vu.mp3\r\n"
        val encoded = listOf(
            content.toByteArray(Charsets.UTF_8),
            content.toByteArray(Charset.forName("windows-1252")),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + content.toByteArray(Charsets.UTF_16LE),
            byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + content.toByteArray(Charsets.UTF_16BE),
        )

        for (bytes in encoded) {
            val text = checkNotNull(ByteArrayInputStream(bytes).readPlaylistText(maxBytes = 1_000))
            assertThat(M3uManager.parseContent(text, M3uSongIndex(songs)).songIds).containsExactly("1", "2").inOrder()
        }
    }

    @Test
    fun `a file is read up to the size limit and refused beyond it`() {
        assertThat(ByteArrayInputStream("1234".toByteArray()).readPlaylistText(maxBytes = 4)).isEqualTo("1234")
        assertThat(ByteArrayInputStream("12345".toByteArray()).readPlaylistText(maxBytes = 4)).isNull()
    }

    private fun song(id: String, path: String, contentUri: String = "content://media/$id") = Song(
        id = id,
        title = "Song $id",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = path,
        contentUriString = contentUri,
        albumArtUriString = null,
        duration = 60_000L,
        mimeType = "audio/flac",
        bitrate = null,
        sampleRate = null,
    )
}
