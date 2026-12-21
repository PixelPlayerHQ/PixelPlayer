package com.lostf1sh.pixelplayeross.data.service.player

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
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
