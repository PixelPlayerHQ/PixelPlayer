package com.pixel.player.presentation.viewmodel

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class QueueMoveTest {
    private val queue = mutableListOf("a", "b", "c", "d")
    private var playing = 0

    private val player = mockk<Player> {
        every { mediaItemCount } answers { queue.size }
        every { currentMediaItemIndex } answers { playing }
        every { getMediaItemAt(any()) } answers { MediaItem.Builder().setMediaId(queue[firstArg<Int>()]).build() }
        every { moveMediaItem(any(), any()) } answers { queue.add(secondArg<Int>(), queue.removeAt(firstArg<Int>())) }
    }

    @Test
    fun `an entry still to come moves`() {
        assertThat(player.moveUpcomingItem(from = 1, movedId = "b", to = 3, targetId = "d")).isTrue()
        assertThat(queue).containsExactly("a", "c", "d", "b").inOrder()
    }

    @Test
    fun `a move that waited does not take the song that is there now`() {
        queue.add(queue.removeAt(1))

        assertThat(player.moveUpcomingItem(from = 2, movedId = "c", to = 1, targetId = "b")).isFalse()
        assertThat(queue).containsExactly("a", "c", "d", "b").inOrder()
    }

    @Test
    fun `an entry that started playing before its move stays`() {
        playing = 1

        assertThat(player.moveUpcomingItem(from = 1, movedId = "b", to = 3, targetId = "d")).isFalse()
        assertThat(player.moveUpcomingItem(from = 3, movedId = "d", to = 1, targetId = "b")).isFalse()
        assertThat(queue).containsExactly("a", "b", "c", "d").inOrder()
    }

    @Test
    fun `a place the queue no longer has is refused`() {
        queue.removeAt(3)

        assertThat(player.moveUpcomingItem(from = 1, movedId = "b", to = 3, targetId = "d")).isFalse()
        assertThat(queue).containsExactly("a", "b", "c").inOrder()
    }
}
