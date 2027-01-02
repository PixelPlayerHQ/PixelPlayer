package com.pixel.player.desktop.player

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayCounterTest {
    private val state = MutableStateFlow(PlayerState())
    private val jumps = MutableStateFlow(0)
    private var position = 0L
    private val played = ArrayList<Long>()

    private fun track(id: Long, seconds: Int) = Track(
        id = id, path = "/$id.flac", title = "", artist = "", album = "", albumArtist = "", albumId = 0, trackNumber = 0, discNumber = 0,
        year = 0, genre = "", durationMs = seconds * 1000L, format = AudioFormat("flac", 44_100, 16, 900, 2), replayGainTrackDb = null,
        replayGainAlbumDb = null, addedAtMs = 0, hasCover = false,
    )

    private fun test(vararg tracks: Track, body: suspend TestScope.() -> Unit) = runTest {
        state.value = PlayerState(queue = tracks.mapIndexed { key, track -> QueueItem(key.toLong(), track) }, index = 0, isPlaying = true)
        val job = launch { PlayCounter(state, jumps, { position }, testScheduler.timeSource) { played += it.id }.run() }
        runCurrent()
        body()
        job.cancel()
    }

    private fun TestScope.pass(time: kotlin.time.Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    private fun TestScope.change(change: (PlayerState) -> PlayerState) {
        state.update(change)
        runCurrent()
    }

    private fun TestScope.jumpTo(ms: Long) {
        position = ms
        jumps.value++
        runCurrent()
    }

    @Test
    fun `half of a song counts once, pauses and jumps don't`() = test(track(1, 100), track(2, 100)) {
        pass(30.seconds)
        change { it.copy(isPlaying = false) }
        pass(60.minutes)
        change { it.copy(isPlaying = true) }
        jumpTo(95_000)
        pass(19.seconds)
        assertThat(played).isEmpty()
        pass(1.seconds)
        assertThat(played).containsExactly(1L)
        change { it.copy(index = 1) }
        pass(49.seconds)
        change { it.copy(index = 0) }
        assertThat(played).containsExactly(1L)
    }

    @Test
    fun `waiting for a server is no listening`() = test(track(1, 100)) {
        change { it.copy(isLoading = true) }
        pass(60.minutes)
        assertThat(played).isEmpty()
        change { it.copy(isLoading = false) }
        pass(30.seconds)
        change { it.copy(isLoading = true) }
        pass(60.minutes)
        change { it.copy(isLoading = false) }
        pass(19.seconds)
        assertThat(played).isEmpty()
        pass(1.seconds)
        assertThat(played).containsExactly(1L)
    }

    @Test
    fun `four minutes are enough, and a repeated song counts again`() = test(track(1, 3600)) {
        position = 240_000
        pass(4.minutes)
        assertThat(played).containsExactly(1L)
        jumpTo(100_000)
        pass(10.minutes)
        assertThat(played).hasSize(1)
        jumpTo(0)
        pass(4.minutes)
        assertThat(played).hasSize(2)
    }

    @Test
    fun `nothing waits while paused or once the song is counted`() = test(track(1, 100)) {
        pass(50.seconds)
        val after = currentTime
        advanceUntilIdle()
        jumpTo(0)
        change { it.copy(isPlaying = false) }
        advanceUntilIdle()
        assertThat(currentTime).isEqualTo(after)
        assertThat(played).hasSize(1)
    }
}
