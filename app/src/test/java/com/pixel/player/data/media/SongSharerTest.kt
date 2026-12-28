package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Test

class SongSharerTest {

    @Test
    fun `a CUE track is shared as its album image under the image name`() {
        val track = Song.emptySong().copy(
            id = "42",
            path = "/storage/emulated/0/Music/album.flac",
            contentUriString = "content://media/external/audio/media/77",
            cueStartMs = 0L,
            cueEndMs = 1_000L
        )
        val ordinary = Song.emptySong().copy(
            id = "43",
            title = "Song",
            path = "/storage/emulated/0/Music/song.mp3"
        )

        assertThat(sharedAudioFileName(track, "flac")).isEqualTo("album.flac")
        assertThat(sharedAudioFileName(ordinary, "mp3")).isEqualTo("Song.mp3")
        assertThat(archiveKey(track)).isEqualTo("cue:content://media/external/audio/media/77")
        assertThat(archiveKey(track.copy(id = "44", cueStartMs = 1_000L, cueEndMs = 2_000L)))
            .isEqualTo(archiveKey(track))
        assertThat(archiveKey(ordinary)).isEqualTo("song:43")
    }
}
