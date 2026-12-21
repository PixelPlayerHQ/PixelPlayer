package com.lostf1sh.pixelplayeross.data.service.player

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test

class CircularQueuePolicyTest {

    @Test
    fun `crossfade past the last song goes back to the first with circular queue on`() {
        assertThat(nextTransitionIndex(2, 3, Player.REPEAT_MODE_OFF, circularQueuePlayback = true)).isEqualTo(0)
    }

    @Test
    fun `crossfade past the last song has no target with circular queue off`() {
        assertThat(nextTransitionIndex(2, 3, Player.REPEAT_MODE_OFF, circularQueuePlayback = false)).isNull()
    }

    @Test
    fun `crossfade past the last song goes back to the first under repeat all`() {
        assertThat(nextTransitionIndex(2, 3, Player.REPEAT_MODE_ALL, circularQueuePlayback = false)).isEqualTo(0)
    }

    @Test
    fun `crossfade inside the queue and under repeat one is unchanged`() {
        assertThat(nextTransitionIndex(0, 3, Player.REPEAT_MODE_OFF, circularQueuePlayback = true)).isEqualTo(1)
        assertThat(nextTransitionIndex(2, 3, Player.REPEAT_MODE_ONE, circularQueuePlayback = true)).isEqualTo(2)
    }

    @Test
    fun `ended queue starts over only when circular playback is on and repeat is off`() {
        assertThat(restarts()).isTrue()
        assertThat(restarts(circular = false)).isFalse()
        assertThat(restarts(repeatMode = Player.REPEAT_MODE_ALL)).isFalse()
    }

    @Test
    fun `ended queue stays ended when playback was meant to stop`() {
        assertThat(restarts(playWhenReady = false)).isFalse()
        assertThat(restarts(mediaItemCount = 0)).isFalse()
        assertThat(restarts(sleepTimerPausesAtEnd = true)).isFalse()
        assertThat(restarts(transitionRunning = true)).isFalse()
        assertThat(restarts(usesWindowedQueue = true)).isFalse()
    }

    @Test
    fun `session player wraps seekToNext and advertises next command on last track when enabled`() {
        val timeline = mockk<Timeline> {
            every { isEmpty } returns false
            every { getFirstWindowIndex(false) } returns 0
            every { getFirstWindowIndex(true) } returns 2
        }
        val baseCommands = Player.Commands.Builder().add(Player.COMMAND_PLAY_PAUSE).build()
        val inner = mockk<Player>(relaxed = true) {
            every { repeatMode } returns Player.REPEAT_MODE_OFF
            every { hasNextMediaItem() } returns false
            every { mediaItemCount } returns 3
            every { currentTimeline } returns timeline
            every { shuffleModeEnabled } returns false
            every { availableCommands } returns baseCommands
            every { isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT) } returns false
            every { isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) } returns false
        }

        var circularEnabled = true
        val wrapper = CircularQueuePlayer(inner) { circularEnabled }

        assertThat(wrapper.hasNextMediaItem()).isTrue()
        assertThat(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)).isTrue()
        assertThat(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)).isTrue()
        assertThat(wrapper.availableCommands).isNotSameInstanceAs(baseCommands)

        wrapper.seekToNext()
        verify(exactly = 1) { inner.seekTo(0, 0L) }

        every { inner.shuffleModeEnabled } returns true
        wrapper.seekToNextMediaItem()
        verify(exactly = 1) { inner.seekTo(2, 0L) }

        circularEnabled = false
        assertThat(wrapper.hasNextMediaItem()).isFalse()
        assertThat(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)).isFalse()
        assertThat(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)).isFalse()
        assertThat(wrapper.availableCommands).isSameInstanceAs(baseCommands)
        wrapper.seekToNext()
        verify(exactly = 1) { inner.seekToNext() }
    }

    private fun restarts(
        circular: Boolean = true,
        repeatMode: Int = Player.REPEAT_MODE_OFF,
        playWhenReady: Boolean = true,
        mediaItemCount: Int = 3,
        sleepTimerPausesAtEnd: Boolean = false,
        transitionRunning: Boolean = false,
        usesWindowedQueue: Boolean = false
    ) = shouldRestartEndedQueue(
        circularQueuePlayback = circular,
        repeatMode = repeatMode,
        playWhenReady = playWhenReady,
        mediaItemCount = mediaItemCount,
        sleepTimerPausesAtEnd = sleepTimerPausesAtEnd,
        transitionRunning = transitionRunning,
        usesWindowedQueue = usesWindowedQueue
    )
}
