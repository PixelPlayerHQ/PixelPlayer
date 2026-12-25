package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class LyricsFileTest {

    @TempDir
    lateinit var musicDir: File

    private val file by lazy { LyricsFile.nextTo(File(musicDir, "Song.live.flac").path) }

    @Test
    fun `lyrics go into an lrc file with the name of the song`() {
        assertThat(LyricsFile.write(file, "[00:01.00]Sung ü", replaceExisting = false)).isTrue()

        assertThat(File(musicDir, "Song.live.lrc").readText()).isEqualTo("[00:01.00]Sung ü")
    }

    @Test
    fun `an existing file is only replaced with consent`() {
        // Written by someone else after the app last looked.
        file.writeText("[00:01.00]Hand-timed")

        assertThat(LyricsFile.write(file, "New", replaceExisting = false)).isFalse()
        assertThat(file.readText()).isEqualTo("[00:01.00]Hand-timed")

        assertThat(LyricsFile.write(file, "New", replaceExisting = true)).isTrue()
        assertThat(file.readText()).isEqualTo("New")
    }
}
