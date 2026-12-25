package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.navidrome.playqueue.capturePlayQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Runs the engine's crossfade over two scripted players. The MediaSession, and so every queue
 * edit, acts on whichever player the engine presents.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class DualPlayerEngineCrossfadeTest {

    @AfterEach
    fun tearDown() = CrossfadeTestRig.tearDown()

    private fun TestScope.rig(queue: List<MediaItem> = songs(10), currentIndex: Int = 3) =
        CrossfadeTestRig(this, queue, currentIndex, durationOf = { SONG_MS })

    @Test
    fun `the incoming player holds the whole queue before the session presents it`() = runTest {
        val queue = songs(1_748)
        val rig = rig(queue, currentIndex = 1_047)

        rig.prepareNext()
        // Already ahead of the fade, not in the frame that starts it.
        assertThat(rig.incoming.ids).isEqualTo(queue.map { it.mediaId })
        assertThat(rig.incoming.currentId).isEqualTo("song-1048")

        rig.startCrossfade(FADE_MS)
        assertThat(rig.presented).containsExactly(rig.incoming.player to queue.map { it.mediaId })
        rig.advance(FADE_MS + 100L)
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.ids).isEqualTo(queue.map { it.mediaId })
    }

    @Test
    fun `a reordered queue during the crossfade is kept and decides the next one`() = runTest {
        val queue = songs(548)
        val rig = rig(queue, currentIndex = 347)
        rig.startCrossfade(FADE_MS)

        // Same songs in another order, so only the snapshot's content tells the edit.
        val reordered = listOf(queue[348]) + (queue - queue[348]).reversed()
        rig.incoming.edit { clear(); addAll(reordered) }
        rig.advance(FADE_MS + 100L)

        assertThat(rig.incoming.ids).isEqualTo(reordered.map { it.mediaId })
        val next = rig.engine.getNextTransitionTarget(rig.incoming.currentItem!!, Player.REPEAT_MODE_OFF)
        assertThat(next?.mediaItem?.mediaId).isEqualTo("song-547")
    }

    @Test
    fun `cancelling during the fade ends it with the incoming song playing`() = runTest {
        val rig = rig()
        rig.startCrossfade(FADE_MS)
        rig.incoming.edit { removeAt(0) }

        rig.engine.cancelNext()

        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.engine.presentedPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.playing).isTrue()
        assertThat(rig.incoming.items).hasSize(9)
        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `a queue starting over crossfades into its first song`() = runTest {
        val rig = rig(songs(3), currentIndex = 2)
        rig.engine.circularQueuePlayback = true

        rig.startCrossfade(FADE_MS)

        assertThat(rig.presented.single().second).hasSize(3)
        assertThat(rig.incoming.currentId).isEqualTo("song-0")
    }

    @Test
    fun `repeat one crossfades into the same song`() = runTest {
        val rig = rig(songs(548), currentIndex = 347)
        rig.outgoing.repeatMode = Player.REPEAT_MODE_ONE

        rig.startCrossfade(FADE_MS)

        assertThat(rig.presented.single().second).hasSize(548)
        assertThat(rig.incoming.currentId).isEqualTo("song-347")
        assertThat(rig.incoming.repeatMode).isEqualTo(Player.REPEAT_MODE_ONE)
    }

    @Test
    fun `an incoming player that is not a slice of the queue is never presented`() = runTest {
        val rig = rig(songs(548), currentIndex = 347)
        rig.prepareNext()
        rig.incoming.items.removeAt(0)

        rig.engine.performTransition(TransitionSettings(durationMs = FADE_MS))
        rig.advance(FADE_MS + 100L)

        assertThat(rig.presented).isEmpty()
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.outgoing.player)
        assertThat(rig.outgoing.playing).isTrue()
        assertThat(rig.outgoing.pauseAtEnd).isFalse()
    }

    @Test
    fun `a song held at its end plays on when the crossfade fails, and the other player stops loading`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)

        rig.outgoing.pauseAtEndOfItem()
        assertThat(rig.outgoing.playing).isFalse()
        rig.advance(3_100)

        assertThat(rig.presented).isEmpty()
        assertThat(rig.outgoing.playing).isTrue()
        assertThat(rig.outgoing.pauseAtEnd).isFalse()
        assertThat(rig.incoming.items).isEmpty()
        assertThat(rig.incoming.state).isEqualTo(Player.STATE_IDLE)
    }

    @Test
    fun `a song held at its end plays on when a queue edit cancels the crossfade`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()

        rig.engine.cancelNext()

        assertThat(rig.outgoing.playing).isTrue()
    }

    @Test
    fun `a pause reported only after the crossfade was called off does not stick`() = runTest {
        val rig = rig()
        rig.engine.cancelNext()

        rig.outgoing.pauseAtEndOfItem()

        assertThat(rig.outgoing.playing).isTrue()
    }

    @Test
    fun `a user pause while the song is held at its end is kept`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()

        rig.engine.cancelTransitionOnPauseOrStop()
        rig.engine.setPauseAtEndOfMediaItems(false)

        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `a song reaching its end while a pause fades out stays paused`() = runTest {
        val rig = rig()
        rig.engine.setPauseAtEndOfMediaItems(true)
        rig.engine.onSessionFadeChanged(PlayPauseFade(toPause = true, settledVolume = 1f))

        rig.outgoing.pauseAtEndOfItem()
        rig.engine.setPauseAtEndOfMediaItems(false)

        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `the end-of-track sleep timer still stops playback`() = runTest {
        val rig = rig()
        rig.engine.setPauseAtEndOfMediaItems(true)
        rig.engine.setSleepTimerHold(DualPlayerEngine.SleepTimerHold(pauseAtEndOfCurrentItem = true))
        var stoppedByTimer = 0
        rig.engine.addPausedAtEndOfItemListener { stoppedByTimer++ }

        rig.outgoing.pauseAtEndOfItem()
        rig.engine.cancelNext()

        assertThat(stoppedByTimer).isEqualTo(1)
        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `an incoming song that loads only after the outgoing one ended starts at full volume`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()
        rig.advance(500)

        rig.incoming.loads = true
        rig.advance(60)

        assertThat(rig.presented).hasSize(1)
        assertThat(rig.incoming.playing).isTrue()
        assertThat(rig.incoming.volume).isEqualTo(1f)
        assertThat(rig.outgoing.playing).isFalse()
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
    }

    @Test
    fun `the server's copy of the queue is the one the user sees during the fade`() = runTest {
        val account = "0123456789abcdef"
        val queue = List(3) { MediaItem.Builder().setMediaId("navidrome_$account:s$it").build() }
        val rig = rig(queue, currentIndex = 0)
        rig.startCrossfade(FADE_MS)
        rig.incoming.edit { removeAt(0) }

        val saved = rig.engine.capturePlayQueue()?.toSnapshot { it.accountId }

        assertThat(saved?.songIds).containsExactly("s1", "s2").inOrder()
        assertThat(saved?.currentIndex).isEqualTo(0)
    }

    private fun numberedSongs() = List(10) { MediaItem.Builder().setMediaId("$it").build() }

    /** Counts how often a player was stopped and which songs it started from now on. */
    private class ReloadLog(player: ScriptedPlayer) : Player.Listener {
        var stops = 0
        val started = mutableListOf<String?>()

        init {
            player.player.addListener(this)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_IDLE) stops++
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            started += mediaItem?.mediaId
        }
    }

    @Test
    fun `a rewritten song is opened again where it was, without starting anew`() = runTest {
        val rig = rig(numberedSongs())
        rig.advance(5_000)
        val log = ReloadLog(rig.outgoing)

        rig.engine.reloadSong(5L)
        rig.advance(100)
        assertThat(log.stops).isEqualTo(0)

        rig.engine.reloadSong(3L)
        rig.advance(100)

        assertThat(log.stops).isEqualTo(1)
        assertThat(log.started).isEmpty()
        assertThat(rig.outgoing.currentId).isEqualTo("3")
        assertThat(rig.outgoing.isPlaying).isTrue()
        assertThat(rig.outgoing.position()).isIn(Range.closed(5_000L, 5_200L))
    }

    @Test
    fun `a song rewritten while it fades in is opened again after the fade`() = runTest {
        val rig = rig(numberedSongs())
        rig.startCrossfade(FADE_MS)
        val log = ReloadLog(rig.incoming)

        rig.engine.reloadSong(4L)
        rig.advance(FADE_MS / 2L)
        assertThat(log.stops).isEqualTo(0)
        rig.advance(FADE_MS.toLong())

        assertThat(log.stops).isEqualTo(1)
        assertThat(log.started).isEmpty()
        assertThat(rig.incoming.isPlaying).isTrue()
    }

    private companion object {
        const val FADE_MS = 2_000
        const val SONG_MS = 60_000L
    }
}
