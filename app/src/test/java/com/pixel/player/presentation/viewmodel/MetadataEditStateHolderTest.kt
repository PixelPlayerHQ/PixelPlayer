package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.CoverArtUpdate
import com.pixel.player.data.media.ImageCacheManager
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.SongMetadataEditResult
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test

class MetadataEditStateHolderTest {

    private val song = Song.emptySong().copy(
        id = "7", title = "Old", path = "/music/song.flac", albumArtUriString = "art://old", lyrics = "Stored"
    )
    private val editor = mockk<SongMetadataEditor>()
    private val repository = mockk<MusicRepository>(relaxed = true) {
        every { getSong("7") } returns flowOf(song.copy(title = "New", albumArtUriString = "art://library"))
    }
    private val imageCache = mockk<ImageCacheManager>(relaxed = true)
    private val theme = mockk<ThemeStateHolder>(relaxed = true)
    private val holder = MetadataEditStateHolder(
        songMetadataEditor = editor,
        musicRepository = repository,
        imageCacheManager = imageCache,
        themeStateHolder = theme,
        replayGainManager = mockk(relaxed = true),
        trackBpmRepository = mockk(relaxed = true),
        context = mockk(relaxed = true)
    )

    private fun editorReturns(result: SongMetadataEditResult) {
        coEvery { editor.editSongMetadata(any(), any(), any()) } returns result
    }

    @Test
    fun `an edit without lyrics or a cover touches neither`() = runTest {
        editorReturns(SongMetadataEditResult(success = true, updatedAlbumArtUri = null))
        val changes = SongTagChanges(title = "New")

        val result = holder.saveMetadata(song, changes)

        coVerify { editor.editSongMetadata(7L, "/music/song.flac", changes) }
        assertThat(result.updatedSong?.title).isEqualTo("New")
        assertThat(result.updatedSong?.albumArtUriString).isEqualTo("art://old")
        coVerify(exactly = 0) { repository.updateLyrics(any(), any(), any()) }
        coVerify(exactly = 0) { repository.resetLyrics(any()) }
        verify(exactly = 0) { imageCache.invalidateCoverArtCaches(*anyVararg()) }
        coVerify(exactly = 0) { theme.forceRegenerateColorScheme(any()) }
    }

    @Test
    fun `new lyrics are stored, blank ones removed`() = runTest {
        editorReturns(SongMetadataEditResult(success = true, updatedAlbumArtUri = null))
        val shownBefore = Lyrics(plain = listOf("Old words"))
        coEvery { repository.currentLyrics(song) } returns shownBefore

        val changed = holder.saveMetadata(song, SongTagChanges(lyrics = " Words "))
        val cleared = holder.saveMetadata(song, SongTagChanges(lyrics = " "))

        // The edit writes the new lyrics into the file, so the old ones are read first.
        coVerifyOrder {
            repository.currentLyrics(song)
            editor.editSongMetadata(any(), any(), any())
            repository.updateLyrics("7", "Words", shownBefore)
        }
        coVerify(exactly = 1) { repository.resetLyrics("7") }
        assertThat(changed.parsedLyrics?.plain).containsExactly("Words")
        assertThat(cleared.parsedLyrics).isNull()
    }

    @Test
    fun `new lyrics reach the library when the screen closes during the save`() = runTest {
        val isWriting = CompletableDeferred<Unit>()
        val finishWriting = CompletableDeferred<Unit>()
        coEvery { editor.editSongMetadata(any(), any(), any()) } coAnswers {
            withContext(NonCancellable) {
                isWriting.complete(Unit)
                finishWriting.await()
            }
            SongMetadataEditResult(success = true, updatedAlbumArtUri = null)
        }
        var stored: String? = null
        coEvery { repository.updateLyrics(any(), any(), any()) } coAnswers {
            yield()
            stored = secondArg()
        }

        val save = launch { holder.saveMetadata(song, SongTagChanges(lyrics = "Words")) }
        isWriting.await()
        save.cancel()
        finishWriting.complete(Unit)
        save.join()

        assertThat(stored).isEqualTo("Words")
    }

    @Test
    fun `a new cover replaces the cached one and its colors`() = runTest {
        editorReturns(SongMetadataEditResult(success = true, updatedAlbumArtUri = "art://new"))

        val result = holder.saveMetadata(song, SongTagChanges(coverArt = CoverArtUpdate(byteArrayOf(1))))

        assertThat(result.updatedSong?.albumArtUriString).isEqualTo("art://new")
        verify { imageCache.invalidateCoverArtCaches("art://old", "art://new") }
        coVerify { theme.forceRegenerateColorScheme("art://new") }
    }

    @Test
    fun `a failed edit leaves the library alone`() = runTest {
        editorReturns(
            SongMetadataEditResult(success = false, updatedAlbumArtUri = null, error = MetadataEditError.NO_SPACE)
        )

        val result = holder.saveMetadata(song, SongTagChanges(lyrics = "Words"))

        assertThat(result.success).isFalse()
        assertThat(result.error).isEqualTo(MetadataEditError.NO_SPACE)
        coVerify(exactly = 0) { repository.updateLyrics(any(), any(), any()) }
    }
}
