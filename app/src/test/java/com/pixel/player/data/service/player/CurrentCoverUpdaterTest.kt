package com.pixel.player.data.service.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CurrentCoverUpdaterTest {

    private val library = mutableMapOf<String, MutableStateFlow<String?>>()
    private lateinit var playing: MediaItem
    private var isCrossfading = false

    private val player = mockk<Player>(relaxed = true) {
        every { currentMediaItem } answers { playing }
        every { currentMediaItemIndex } returns 4
        every { replaceMediaItem(4, any()) } answers { playing = secondArg() }
    }
    private val engine = mockk<DualPlayerEngine> {
        every { masterPlayer } returns player
        every { isTransitionRunning() } answers { isCrossfading }
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { uriOf(firstArg()) }
    }

    @AfterEach
    fun tearDown() = unmockkStatic(Uri::class)

    private fun uriOf(address: String): Uri = mockk { every { this@mockk.toString() } returns address }

    private fun coverInLibrary(songId: String, cover: String?) {
        library.getOrPut(songId) { MutableStateFlow(null) }.value = cover
    }

    private fun play(songId: String, cover: String) {
        playing = MediaItem.Builder()
            .setMediaId(songId)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song $songId").setArtworkUri(uriOf(cover)).build())
            .build()
    }

    private fun TestScope.updater() = CurrentCoverUpdater(engine, backgroundScope, PACKAGE) { songId ->
        library.getOrPut(songId) { MutableStateFlow(null) }
    }

    private val shownCover get() = playing.mediaMetadata.artworkUri.toString()

    @Test
    fun `the playing item gets the cover its song has in the library now`() = runTest {
        coverInLibrary("1", "$SONG_1?t=old")
        play("1", "$SONG_1?t=old")
        updater().onSongStarted("1")
        runCurrent()
        verify(exactly = 0) { player.replaceMediaItem(any(), any()) }

        coverInLibrary("1", "$SONG_1?t=new")
        runCurrent()

        assertThat(shownCover).isEqualTo("$SONG_1?t=new")
        assertThat(playing.mediaId).isEqualTo("1")
        assertThat(playing.mediaMetadata.title.toString()).isEqualTo("Song 1")
    }

    @Test
    fun `the queue is left alone during a crossfade and corrected after it`() = runTest {
        coverInLibrary("1", "$SONG_1?t=new")
        play("1", "$SONG_1?t=old")
        isCrossfading = true
        val updater = updater()
        updater.onSongStarted("1")
        runCurrent()
        verify(exactly = 0) { player.replaceMediaItem(any(), any()) }

        isCrossfading = false
        updater.onTransitionFinished()

        assertThat(shownCover).isEqualTo("$SONG_1?t=new")
    }

    @Test
    fun `a change to the song before does not reach the next one`() = runTest {
        coverInLibrary("1", "$SONG_1?t=1")
        play("1", "$SONG_1?t=1")
        val updater = updater()
        updater.onSongStarted("1")
        runCurrent()
        play("radio", "https://example.com/logo.png")
        updater.onSongStarted("radio")

        coverInLibrary("1", "$SONG_1?t=2")
        runCurrent()
        updater.onTransitionFinished()

        assertThat(shownCover).isEqualTo("https://example.com/logo.png")
    }

    private companion object {
        const val PACKAGE = "com.pixel.player"
        const val SONG_1 = "pixelplayer_local_art://song/1"
    }
}
