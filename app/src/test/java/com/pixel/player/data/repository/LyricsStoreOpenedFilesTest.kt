package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.LyricsOrigin
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Files opened from other apps have no row in the library, but their lyrics must last like the others. */
class LyricsStoreOpenedFilesTest {

    @TempDir
    lateinit var directory: File

    private val songId = "external:content://chat.provider/audio/5"

    /** A store as a new start of the app has it. */
    private fun startApp() = LyricsStore(FakeLyricsDao(), OpenedFileLyrics { File(directory, "lyrics") })

    @Test
    fun `imported lyrics are there after a restart`() = runTest {
        startApp().saveUserChoice(songId, "[00:01.00]Line", isSynced = true, LyricsOrigin.MANUAL)

        val saved = startApp().lyrics(songId)

        assertThat(saved?.content).isEqualTo("[00:01.00]Line")
        assertThat(saved?.isSynced).isTrue()
        assertThat(startApp().lyrics("external:content://chat.provider/audio/6")).isNull()
    }

    @Test
    fun `an automatic search neither replaces them after a restart nor brings back what was reset`() = runTest {
        startApp().saveUserChoice(songId, "Picked", isSynced = false, LyricsOrigin.PICKED)

        val kept = startApp().saveAutomatic(songId, "Found", isSynced = false, LyricsOrigin.REMOTE)
        assertThat(kept?.content).isEqualTo("Picked")

        startApp().reset(songId)
        assertThat(startApp().lyrics(songId)).isNull()
        assertThat(startApp().saveAutomatic(songId, "Picked", isSynced = false, LyricsOrigin.REMOTE)).isNull()
    }

    @Test
    fun `forgetting all lyrics includes them, and streams leave no file behind`() = runTest {
        startApp().saveUserChoice(songId, "Imported", isSynced = false, LyricsOrigin.MANUAL)
        startApp().clear()
        assertThat(startApp().lyrics(songId)).isNull()

        startApp().saveUserChoice("jellyfin_search_a1", "Picked", isSynced = false, LyricsOrigin.PICKED)
        assertThat(File(directory, "lyrics").exists()).isFalse()
    }

    @Test
    fun `a damaged file reads as no lyrics`() = runTest {
        startApp().saveUserChoice(songId, "Imported", isSynced = false, LyricsOrigin.MANUAL)
        File(directory, "lyrics").listFiles()!!.single().writeText("{\"content\":")

        assertThat(startApp().lyrics(songId)).isNull()
    }
}
