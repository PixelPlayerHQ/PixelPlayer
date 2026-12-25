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
    fun withRepositoryHydration_takesTheNewRevisionOfAChangedCover() {
        val currentSong = testSong(albumArtUriString = "pixelplayer_local_art://song/42?t=1")
        val repositorySong = testSong(albumArtUriString = "pixelplayer_local_art://song/42?t=2")

        assertThat(currentSong.withRepositoryHydration(repositorySong).albumArtUriString)
            .isEqualTo("pixelplayer_local_art://song/42?t=2")
    }

    @Test
    fun withQueueItemArtwork_keepsTheLibraryRevisionOfTheSameCover() {
        val librarySong = testSong(albumArtUriString = "pixelplayer_local_art://song/42?t=2")

        assertThat(librarySong.withQueueItemArtwork("pixelplayer_local_art://song/42?t=1"))
            .isSameInstanceAs(librarySong)
    }

    @Test
    fun improvesLyricsLookupComparedTo_startsOverWhenHydrationLocatesTheFile() {
        val partialSong = testSong(path = "", lyrics = null)
        val hydratedSong = testSong(path = "/music/track.mp3", lyrics = null)

        // Also with lyrics on screen: the first lookup could not see the tag or the file next to it.
        for (hasLyrics in listOf(true, false)) {
            for (isLookupRunning in listOf(true, false)) {
                assertThat(hydratedSong.improvesLyricsLookupComparedTo(partialSong, hasLyrics, isLookupRunning)).isTrue()
                assertThat(partialSong.improvesLyricsLookupComparedTo(hydratedSong, hasLyrics, isLookupRunning)).isFalse()
            }
        }
    }

    @Test
    fun improvesLyricsLookupComparedTo_leavesARunningLookupAloneWhenOnlySavedLyricsArrive() {
        // The running lookup follows the source priority; the saved text must not cut it short.
        val listSong = testSong(lyrics = null)
        val hydratedSong = testSong(lyrics = "Stored lyrics")

        fun shouldReload(hasLyrics: Boolean, isLookupRunning: Boolean) =
            hydratedSong.improvesLyricsLookupComparedTo(listSong, hasLyrics, isLookupRunning)

        assertThat(shouldReload(hasLyrics = false, isLookupRunning = true)).isFalse()
        assertThat(shouldReload(hasLyrics = true, isLookupRunning = false)).isFalse()
        assertThat(shouldReload(hasLyrics = false, isLookupRunning = false)).isTrue()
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
