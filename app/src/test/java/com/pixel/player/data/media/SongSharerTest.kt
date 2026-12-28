package com.pixel.player.data.media

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SongSharerTest {

    @TempDir
    lateinit var cache: File

    @Test
    fun `a CUE track is never shared as the image of its whole album`() = runTest {
        val sharer = SongSharer(mockk<Context>(relaxed = true) { every { cacheDir } returns cache }, { mockk() })
        val track = Song.emptySong().copy(
            id = "42",
            path = "/storage/emulated/0/Music/album.flac",
            contentUriString = "content://media/external/audio/media/77",
            cueStartMs = 0L,
            cueEndMs = 1_000L
        )

        assertThat(sharer.shareable(track)).isEqualTo(ShareableSong.Missing)
        assertThat(sharer.archive(listOf(track))).isNull()
    }
}
