package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.chapters.ChapterController
import com.pixel.player.data.chapters.SongChapter
import com.pixel.player.data.chapters.SongChapters
import com.pixel.player.data.preferences.PreviousButtonBehavior
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test

/** What the notification, headset keys and the widget get when they skip on the session's player. */
class ChapterPlayerTest {

    private var positionMs = 0L
    private var behavior = PreviousButtonBehavior.RESTART_TRACK
    private val chapters = MutableStateFlow<SongChapters?>(null)

    private val inner = mockk<Player>(relaxed = true).also { player ->
        every { player.currentMediaItem } returns MediaItem.Builder().setMediaId("show").build()
        every { player.currentPosition } answers { positionMs }
        every { player.maxSeekToPreviousPosition } returns 3_000L
        every { player.mediaMetadata } returns
            MediaMetadata.Builder().setTitle("Show").setArtist("Host").build()
        every { player.isCommandAvailable(any()) } returns false
        every { player.availableCommands } returns Player.Commands.EMPTY
    }

    private val player = ChapterPlayer(
        innerPlayer = inner,
        chapterController = mockk<ChapterController> {
            every { chapters } returns this@ChapterPlayerTest.chapters
            every { chaptersOf(any()) } answers {
                this@ChapterPlayerTest.chapters.value?.takeIf { it.mediaId == firstArg<String?>() }
            }
        },
        previousBehaviorProvider = { behavior },
        untitledName = { index -> "Chapter ${index + 1}" }
    )

    private fun play(index: Int, areSkipped: Boolean = true, mediaId: String = "show") {
        val starts = listOf(0L, 60_000L, 120_000L)
        positionMs = starts[index] + 10_000L
        chapters.value = SongChapters(
            mediaId = mediaId,
            chapters = listOf(SongChapter(starts[0], "One"), SongChapter(starts[1], "Two"), SongChapter(starts[2], "")),
            currentIndex = index,
            areSkipped = areSkipped
        )
    }

    @Test
    fun `next moves on by a chapter, and by a song from the last one`() {
        play(index = 0)
        player.seekToNext()
        verify(exactly = 1) { inner.seekTo(60_000L) }
        verify(exactly = 0) { inner.seekToNext() }

        play(index = 2)
        player.seekToNext()
        verify(exactly = 1) { inner.seekToNext() }
    }

    @Test
    fun `previous follows the previous button setting inside a chapter`() {
        play(index = 1)
        player.seekToPrevious()
        verify(exactly = 1) { inner.seekTo(60_000L) }

        behavior = PreviousButtonBehavior.PREVIOUS_TRACK
        player.seekToPrevious()
        verify(exactly = 1) { inner.seekTo(0L) }

        play(index = 0)
        player.seekToPrevious()
        verify(exactly = 1) { inner.seekToPrevious() }
    }

    @Test
    fun `songs without chapters, or with skipping turned off, change as before`() {
        player.seekToNext()
        player.seekToPrevious()
        play(index = 1, areSkipped = false)
        player.seekToNext()
        player.seekToPrevious()
        play(index = 1, mediaId = "the song before")
        player.seekToNext()
        player.seekToPrevious()

        verify(exactly = 3) { inner.seekToNext() }
        verify(exactly = 3) { inner.seekToPrevious() }
        verify(exactly = 0) { inner.seekTo(any<Long>()) }
    }

    @Test
    fun `a skip of the whole song leaves its chapters`() {
        play(index = 0)
        player.seekToNextMediaItem()
        player.seekToPreviousMediaItem()

        verify(exactly = 1) { inner.seekToNextMediaItem() }
        verify(exactly = 1) { inner.seekToPreviousMediaItem() }
    }

    @Test
    fun `the last song of the queue offers next until its last chapter`() {
        play(index = 1)
        assertThat(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)).isTrue()
        assertThat(player.availableCommands).isNotSameInstanceAs(Player.Commands.EMPTY)

        play(index = 2)
        assertThat(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)).isFalse()
        assertThat(player.availableCommands).isSameInstanceAs(Player.Commands.EMPTY)
    }

    @Test
    fun `the chapter is the display title next to the song's own title and artist`() {
        assertThat(player.mediaMetadata).isSameInstanceAs(inner.mediaMetadata)

        play(index = 1)
        assertThat(player.mediaMetadata.displayTitle.toString()).isEqualTo("Two")
        assertThat(player.mediaMetadata.title.toString()).isEqualTo("Show")
        assertThat(player.mediaMetadata.artist.toString()).isEqualTo("Host")

        play(index = 2)
        assertThat(player.mediaMetadata.displayTitle.toString()).isEqualTo("Chapter 3")
    }

    @Test
    fun `listeners hear about a chapter once and nothing about songs without`() {
        val listener = mockk<Player.Listener>(relaxed = true)
        player.addListener(listener)
        player.onChaptersChanged()
        verify(exactly = 0) { listener.onMediaMetadataChanged(any()) }
        verify(exactly = 0) { listener.onAvailableCommandsChanged(any()) }

        play(index = 0)
        repeat(2) { player.onChaptersChanged() }
        play(index = 1)
        player.onChaptersChanged()
        verify(exactly = 1) { listener.onMediaMetadataChanged(match { it.displayTitle == "One" }) }
        verify(exactly = 1) { listener.onMediaMetadataChanged(match { it.displayTitle == "Two" }) }
        verify(exactly = 1) { listener.onAvailableCommandsChanged(any()) }

        chapters.value = null
        player.onChaptersChanged()
        verify(exactly = 1) { listener.onMediaMetadataChanged(match { it.displayTitle == null }) }
    }

    @Test
    fun `nothing stays registered on the inner player once the session let go of this one`() {
        val listeners = mutableListOf<Player.Listener>()
        every { inner.addListener(any()) } answers { listeners += firstArg<Player.Listener>() }
        every { inner.removeListener(any()) } answers { listeners -= firstArg<Player.Listener>() }
        val listener = mockk<Player.Listener>(relaxed = true)

        player.addListener(listener)
        assertThat(listeners).isNotEmpty()
        player.removeListener(listener)

        assertThat(listeners).isEmpty()
    }
}
