package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import org.junit.Test

class PlayerViewModelHydrationTest {

    @Test
    fun withRepositoryHydration_fillsMissingLookupFieldsAndLyrics() {
        val currentSong = testSong(
            path = "",
            contentUriString = "content://media/external/audio/media/42",
            albumArtUriString = "content://art/current",
            lyrics = null
        )
        val repositorySong = testSong(
            path = "/music/track.mp3",
            contentUriString = "content://media/external/audio/media/42",
            albumArtUriString = null,
            lyrics = "[00:01.00]Hello world"
        )

        val hydratedSong = currentSong.withRepositoryHydration(repositorySong)

        assertThat(hydratedSong.path).isEqualTo("/music/track.mp3")
        assertThat(hydratedSong.lyrics).isEqualTo("[00:01.00]Hello world")
        assertThat(hydratedSong.albumArtUriString).isEqualTo("content://art/current")
    }

    @Test
    fun improvesLyricsLookupComparedTo_startsOverWhenHydrationLocatesTheFile() {
        val partialSong = testSong(path = "", lyrics = null)
        val hydratedSong = testSong(path = "/music/track.mp3", lyrics = null)

        assertThat(hydratedSong.improvesLyricsLookupComparedTo(partialSong, isLookupRunning = true)).isTrue()
        assertThat(hydratedSong.improvesLyricsLookupComparedTo(partialSong, isLookupRunning = false)).isTrue()
        assertThat(partialSong.improvesLyricsLookupComparedTo(hydratedSong, isLookupRunning = false)).isFalse()
    }

    @Test
    fun improvesLyricsLookupComparedTo_leavesARunningLookupAloneWhenOnlySavedLyricsArrive() {
        // The running lookup follows the source priority; the saved text must not cut it short.
        val listSong = testSong(lyrics = null)
        val hydratedSong = testSong(lyrics = "Stored lyrics")

        assertThat(hydratedSong.improvesLyricsLookupComparedTo(listSong, isLookupRunning = true)).isFalse()
        assertThat(hydratedSong.improvesLyricsLookupComparedTo(listSong, isLookupRunning = false)).isTrue()
    }

    @Test
    fun improvesLyricsLookupComparedTo_noticesTheTagLyricsLeftAfterAReset() {
        val withImportedLyrics = testSong(lyrics = "Imported lyrics")
        val afterReset = testSong(lyrics = "Tag lyrics")

        assertThat(afterReset.improvesLyricsLookupComparedTo(withImportedLyrics, isLookupRunning = false)).isTrue()
        assertThat(testSong(lyrics = null).improvesLyricsLookupComparedTo(withImportedLyrics, isLookupRunning = false)).isFalse()
    }

    private fun testSong(
        path: String = "/music/original.mp3",
        contentUriString: String = "content://media/external/audio/media/42",
        albumArtUriString: String? = "content://art/original",
        lyrics: String? = null
    ): Song {
        return Song(
            id = "42",
            title = "Track",
            artist = "Artist",
            artistId = 7L,
            album = "Album",
            albumId = 11L,
            path = path,
            contentUriString = contentUriString,
            albumArtUriString = albumArtUriString,
            duration = 215_000L,
            lyrics = lyrics,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100
        )
    }
}
