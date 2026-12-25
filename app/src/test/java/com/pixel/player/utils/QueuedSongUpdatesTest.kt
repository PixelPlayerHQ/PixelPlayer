package com.pixel.player.utils

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class QueuedSongUpdatesTest {

    @BeforeEach
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { mockk(relaxed = true) }
    }

    @AfterEach
    fun tearDown() = unmockkStatic(Uri::class)

    private fun song(id: String, title: String) =
        Song.emptySong().copy(id = id, title = title, artist = "New artist", album = "New album")

    private fun playerWith(vararg ids: String): Pair<Player, MutableList<MediaItem>> {
        val items = ids.mapTo(mutableListOf()) { id ->
            MediaItem.Builder()
                .setMediaId(id)
                .setUri(mockk<Uri>(relaxed = true))
                .setMediaMetadata(MediaMetadata.Builder().setTitle("Old $id").build())
                .build()
        }
        val player = mockk<Player>(relaxed = true) {
            every { mediaItemCount } answers { items.size }
            every { getMediaItemAt(any()) } answers { items[firstArg()] }
            every { replaceMediaItems(any(), any(), any()) } answers {
                val from = firstArg<Int>()
                val replacements = thirdArg<List<MediaItem>>()
                repeat(secondArg<Int>() - from) { items.removeAt(from) }
                items.addAll(from, replacements)
            }
        }
        return player to items
    }

    @Test
    fun `every entry of an edited song gets its new tags in one edit and plays the same file`() = runTest {
        val (player, items) = playerWith("1", "2", "3", "2")
        val before = items.toList()

        val songs = mapOf("2" to song("2", "New 2"), "9" to song("9", "Not queued"))
        assertThat(updateQueuedSongs(songs, StandardTestDispatcher(testScheduler)) { player }).isTrue()

        assertThat(items.map { it.mediaMetadata.title.toString() })
            .containsExactly("Old 1", "New 2", "Old 3", "New 2").inOrder()
        assertThat(items.map { it.localConfiguration }).isEqualTo(before.map { it.localConfiguration })
        verify(exactly = 1) { player.replaceMediaItems(any(), any(), any()) }
    }

    @Test
    fun `a queue that changed while the entries were built is not overwritten`() = runTest {
        val (player, items) = playerWith("1", "2", "3")
        val update = async {
            updateQueuedSongs(mapOf("2" to song("2", "New 2")), StandardTestDispatcher(testScheduler)) { player }
        }
        // Runs after the queue was read and before the entries are built.
        launch { items.reverse() }

        assertThat(update.await()).isFalse()

        assertThat(items.map { it.mediaMetadata.title.toString() }).containsExactly("Old 3", "Old 2", "Old 1").inOrder()
    }

    @Test
    fun `a saved queue gets the new tags and keeps the rest`() {
        val saved = PlaybackQueueSnapshot(
            items = listOf(
                PlaybackQueueItemSnapshot(mediaId = "1", uri = "content://1", title = "Old 1"),
                PlaybackQueueItemSnapshot(
                    mediaId = "2", uri = "content://2", title = "Old 2", playlistId = "p", originalPosition = 4
                )
            ),
            currentIndex = 1,
            currentPositionMs = 5_000L
        )

        val updated = saved.withUpdatedSongs(mapOf("2" to song("2", "New 2")))

        assertThat(updated).isEqualTo(
            saved.copy(
                items = listOf(
                    saved.items[0],
                    saved.items[1].copy(title = "New 2", artist = "New artist", albumTitle = "New album")
                )
            )
        )
        assertThat(saved.withUpdatedSongs(mapOf("9" to song("9", "New")))).isSameInstanceAs(saved)
    }
}
