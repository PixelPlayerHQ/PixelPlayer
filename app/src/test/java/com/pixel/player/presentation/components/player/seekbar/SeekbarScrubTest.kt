package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeekbarScrubTest {

    private val playback = mutableFloatStateOf(0f)
    private val scrub = SeekbarScrub { playback.floatValue }.apply { onSongChanged("a") }

    @Test
    fun `a drag does not seek in the song that started under the finger`() {
        scrub.drag(0.95f)

        scrub.onSongChanged("b")

        assertThat(shownAt(0f)).isEqualTo(0f)
        assertThat(scrub.drag(0.96f)).isFalse()
        assertThat(shownAt(0f)).isEqualTo(0f)
        assertThat(scrub.release(0.96f)).isFalse()
        assertThat(shownAt(0.01f)).isEqualTo(0.01f)
    }

    @Test
    fun `the next drag after a song change seeks again`() {
        scrub.drag(0.95f)
        scrub.onSongChanged("b")
        scrub.release(0.95f)

        assertThat(scrub.drag(0.3f)).isTrue()
        assertThat(scrub.release(0.3f)).isTrue()
    }

    @Test
    fun `a new song does not start at the place the last one was sent to`() {
        scrub.drag(0.8f)
        scrub.release(0.8f)

        scrub.onSongChanged("b")

        assertThat(shownAt(0f)).isEqualTo(0f)
    }

    @Test
    fun `the bar waits where it was let go until playback arrives there`() = runTest {
        followPlaybackFrom(0.1f)
        seek(0.8f)
        assertThat(scrub.shown()).isEqualTo(0.8f)

        playback.floatValue = 0.79f
        applySnapshots()
        // Whatever comes next is shown, such as a restart of the song.
        assertThat(shownAt(0f)).isEqualTo(0f)
    }

    @Test
    fun `after a short seek the bar does not go back to the place playback was at`() = runTest {
        followPlaybackFrom(0.5f)

        seek(0.52f)
        assertThat(scrub.shown()).isEqualTo(0.52f)
        // A second press of an arrow key counts from there.
        seek(scrub.shown() + 0.02f)
        assertThat(scrub.shown()).isWithin(0.001f).of(0.54f)

        playback.floatValue = 0.541f
        applySnapshots()
        assertThat(scrub.shown()).isEqualTo(0.541f)
    }

    @Test
    fun `the bar gives up on a seek that never arrives`() = runTest {
        followPlaybackFrom(0.1f)
        seek(0.8f)

        advanceTimeBy(5_001)

        assertThat(scrub.shown()).isEqualTo(0.1f)
    }

    private fun shownAt(playbackFraction: Float): Float {
        playback.floatValue = playbackFraction
        return scrub.shown()
    }

    private fun TestScope.seek(fraction: Float) {
        scrub.drag(fraction)
        scrub.release(fraction)
        applySnapshots()
    }

    private fun TestScope.followPlaybackFrom(start: Float) {
        playback.floatValue = start
        backgroundScope.launch { scrub.followPlayback() }
        applySnapshots()
    }

    private fun TestScope.applySnapshots() {
        Snapshot.sendApplyNotifications()
        runCurrent()
    }
}
