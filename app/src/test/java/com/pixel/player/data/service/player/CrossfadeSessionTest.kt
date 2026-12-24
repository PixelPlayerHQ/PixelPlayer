package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.TransitionRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Plays a queue with a crossfade the way the service does: TransitionController schedules it,
 * the engine runs it, and the user acts on the FadingPlayer around whichever player the engine
 * presents. Songs are 30 s long and fade over their last 6 s unless a test says otherwise.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class CrossfadeSessionTest {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var controller: TransitionController? = null

    @AfterEach
    fun tearDown() {
        controller?.release()
        scope.cancel()
        CrossfadeTestRig.tearDown()
    }

    private inner class Session(
        test: TestScope,
        queue: List<MediaItem>,
        fadeMs: Int = FADE_MS,
        durationOf: (String) -> Long = { SONG_MS },
    ) {
        val rig = CrossfadeTestRig(test, queue, currentIndex = 0, durationOf)
        val engine = rig.engine
        val settings = MutableStateFlow(TransitionSettings(mode = TransitionMode.OVERLAP, durationMs = fadeMs))

        /** Every song the service would count a play for, in order. */
        val started = mutableListOf<String?>()

        /** What the user sees and controls. */
        lateinit var player: FadingPlayer
            private set

        init {
            present(rig.outgoing.player)
            engine.addTransitionDisplayPlayerListener(::present)
            engine.addPlayerSwapListener(::present)
            SongStartMonitor(engine) { _, item, _ -> started += item?.mediaId }.attach()

            val transitions = mockk<TransitionRepository>(relaxed = true) {
                every { getGlobalSettings() } returns settings
            }
            val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
                every { isCrossfadeEnabledFlow } returns flowOf(true)
                every { smartCrossfadeEnabledFlow } returns flowOf(false)
            }
            controller = TransitionController(engine, transitions, preferences, mockk(relaxed = true)).also {
                it.initialize()
            }
            // The song begins to play now, which is what schedules its crossfade.
            rig.outgoing.setPlaying(false)
            rig.outgoing.setPlaying(true)
        }

        private fun present(enginePlayer: Player) {
            if (::player.isInitialized) {
                if (player.innerPlayer === enginePlayer) return
                player.abandonFade()
            }
            player = FadingPlayer(
                innerPlayer = enginePlayer,
                scope = scope,
                fadeDurationMsProvider = { PAUSE_FADE_MS },
                onFadeChanged = engine::onSessionFadeChanged,
                onPauseOrStopRequested = { engine.cancelTransitionOnPauseOrStop() },
                onPlayRequested = engine::finishSettlingTransition,
            )
        }

        val currentId get() = player.currentMediaItem?.mediaId

        /** The players that can be heard. */
        val audible
            get() = listOf(rig.outgoing, rig.incoming).filter { it.isPlaying && it.volume > 0f }.map { it.currentId }

        fun buffersNextSong(scripted: ScriptedPlayer) = !engine.leavesNextSongToOtherPlayer(scripted.player)

        fun advance(ms: Long) = rig.advance(ms)

        /** Plays on to [ms] into the song that plays now, counted from its start. */
        fun advanceTo(ms: Long) = advance(ms - player.currentPosition)
    }

    private fun assertOnlyPlays(session: Session, songId: String) {
        assertThat(session.currentId).isEqualTo(songId)
        assertThat(session.player.isPlaying).isTrue()
        assertThat(session.audible).containsExactly(songId)
        assertThat(session.player.innerPlayer.volume).isEqualTo(1f)
    }

    // ── one play per song ────────────────────────────────────────────────────────

    @Test
    fun `every song that fades in counts as one play`() = runTest {
        val session = Session(this, songs(4))

        session.advance(24_500)
        assertThat(session.started).containsExactly("song-1")
        assertThat(session.audible).containsExactly("song-0", "song-1")
        session.advance(24_000 * 2L)

        assertThat(session.started).containsExactly("song-1", "song-2", "song-3").inOrder()
    }

    @Test
    fun `without a crossfade every song counts as one play too`() = runTest {
        val session = Session(this, songs(4), fadeMs = 0)

        session.advance(61_000)

        assertThat(session.rig.presented).isEmpty()
        assertThat(session.started).containsExactly("song-1", "song-2").inOrder()
    }

    @Test
    fun `every round of repeat one counts as a play`() = runTest {
        val session = Session(this, songs(3))
        session.player.repeatMode = Player.REPEAT_MODE_ONE

        session.advance(24_000 * 2L + 5_000)

        assertThat(session.started).containsExactly("song-0", "song-0").inOrder()
    }

    @Test
    fun `playing the last song again after the queue ended is one more play`() = runTest {
        val session = Session(this, songs(1), fadeMs = 0)
        session.advance(SONG_MS + 5_000)
        assertThat(session.rig.outgoing.state).isEqualTo(Player.STATE_ENDED)
        assertThat(session.started).isEmpty()

        session.player.seekTo(0L)
        session.advance(1_000)
        assertThat(session.started).containsExactly("song-0")

        // Neither a pause nor a seek within the song starts it again.
        session.player.pause()
        session.advance(1_000)
        session.player.play()
        session.player.seekTo(10_000L)
        session.advance(1_000)
        assertThat(session.started).containsExactly("song-0")
    }

    // ── pause ────────────────────────────────────────────────────────────────────

    @Test
    fun `a pause that fades out across the crossfade point pauses`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(23_800)

        session.player.pause()
        session.advance(5_000)

        assertThat(session.started).isEmpty()
        assertThat(session.currentId).isEqualTo("song-0")
        assertThat(session.audible).isEmpty()
        assertThat(session.rig.outgoing.playing).isFalse()
        assertThat(session.rig.outgoing.volume).isEqualTo(1f)

        session.player.play()
        session.advance(10_000)
        assertThat(session.started).containsExactly("song-1")
        assertOnlyPlays(session, "song-1")
    }

    @Test
    fun `playing again while the pause still fades out keeps the crossfade`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(23_800)

        session.player.pause()
        session.advance(300)
        session.player.play()
        session.advance(1_000)

        assertThat(session.started).containsExactly("song-1")
        session.advance(6_000)
        assertOnlyPlays(session, "song-1")
    }

    @Test
    fun `a pause while the next song loads calls the crossfade off`() = runTest {
        val session = Session(this, songs(3))
        session.rig.incoming.loads = false
        session.advanceTo(24_500)
        assertThat(session.engine.isTransitionRunning()).isTrue()

        session.player.pause()
        session.rig.incoming.loads = true
        session.advance(5_000)

        assertThat(session.engine.isTransitionRunning()).isFalse()
        assertThat(session.currentId).isEqualTo("song-0")
        assertThat(session.audible).isEmpty()
        assertThat(session.started).isEmpty()
    }

    @Test
    fun `headphones unplugged while the next song loads keep playback paused`() = runTest {
        val session = Session(this, songs(3))
        session.rig.incoming.loads = false
        session.advanceTo(24_500)

        session.rig.outgoing.setPlaying(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        session.rig.incoming.loads = true
        session.advance(5_000)

        assertThat(session.audible).isEmpty()
        assertThat(session.rig.incoming.playing).isFalse()
        assertThat(session.started).isEmpty()

        // Resuming gives the song its crossfade back.
        session.player.play()
        session.advance(8_000)
        assertThat(session.started).containsExactly("song-1")
    }

    @Test
    fun `a pause during the fade stays on the new song and resumes it at full volume`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(25_000)
        assertThat(session.currentId).isEqualTo("song-1")

        session.player.pause()
        assertThat(session.audible).isEmpty()
        session.advance(10_000)
        assertThat(session.currentId).isEqualTo("song-1")
        assertThat(session.player.isPlaying).isFalse()

        session.player.play()
        session.advance(1_000)
        assertOnlyPlays(session, "song-1")
        assertThat(session.started).containsExactly("song-1")

        // The next crossfade is due at the end of this song as usual.
        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-1", "song-2").inOrder()
    }

    @Test
    fun `playing again right after losing audio during the fade reaches full volume`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(25_000)

        // Every ExoPlayer pauses itself when the headphones go.
        session.rig.outgoing.setPlaying(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        session.rig.incoming.setPlaying(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        session.advance(40)
        session.player.play()
        session.advance(1_000)

        assertOnlyPlays(session, "song-1")
        assertThat(session.started).containsExactly("song-1")
    }

    @Test
    fun `nothing starts a paused song that is past its crossfade point`() = runTest {
        val session = Session(this, songs(4))
        session.player.pause()
        session.advance(1_000)
        session.player.seekTo(0, SONG_MS - 3_000)
        session.advance(100)

        session.player.repeatMode = Player.REPEAT_MODE_ALL
        session.advance(4_000)
        session.rig.outgoing.edit { add(MediaItem.Builder().setMediaId("queued").build()) }
        session.advance(4_000)
        session.settings.value = session.settings.value.copy(durationMs = 4_000)
        session.advance(4_000)

        assertThat(session.audible).isEmpty()
        assertThat(session.started).isEmpty()
        assertThat(session.rig.outgoing.pauseAtEnd).isFalse()
    }

    @Test
    fun `a queue edited while paused still crossfades once it plays`() = runTest {
        val session = Session(this, songs(3))
        session.player.pause()
        session.advance(1_000)
        session.rig.outgoing.edit { removeAt(1) }
        session.advance(4_000)

        session.player.play()
        session.advanceTo(24_500)

        assertThat(session.started).containsExactly("song-2")
        assertThat(session.audible).containsExactly("song-0", "song-2")
    }

    // ── next and previous ────────────────────────────────────────────────────────

    @Test
    fun `next before the fade plays the next song from the same player`() = runTest {
        val session = Session(this, songs(4))
        session.advanceTo(20_000)

        session.player.seekToNextMediaItem()
        session.advance(10_000)

        assertOnlyPlays(session, "song-1")
        assertThat(session.started).containsExactly("song-1")
        assertThat(session.rig.presented).isEmpty()
    }

    @Test
    fun `going back to the start while the next song loads calls the crossfade off`() = runTest {
        val session = Session(this, songs(4))
        session.rig.incoming.loads = false
        session.advanceTo(24_500)

        session.player.seekTo(0L)
        session.rig.incoming.loads = true
        session.advance(5_000)

        assertOnlyPlays(session, "song-0")
        assertThat(session.started).isEmpty()
        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-1")
    }

    @Test
    fun `next during the fade silences the old song and plays the chosen one at full volume`() = runTest {
        val session = Session(this, songs(4))
        session.advanceTo(25_000)

        session.player.seekToNextMediaItem()
        session.advance(300)

        assertOnlyPlays(session, "song-2")
        assertThat(session.started).containsExactly("song-1", "song-2").inOrder()

        // Neither a pause nor the time the fade would have taken brings an earlier song back.
        session.player.pause()
        session.advance(8_000)
        assertThat(session.currentId).isEqualTo("song-2")
        assertThat(session.audible).isEmpty()
    }

    @Test
    fun `previous during the fade plays the old song once, from its start`() = runTest {
        val session = Session(this, songs(4))
        session.advanceTo(25_000)

        session.player.seekToPreviousMediaItem()
        session.advance(300)

        assertOnlyPlays(session, "song-0")
        assertThat(session.player.currentPosition).isLessThan(400L)
        assertThat(session.started).containsExactly("song-1", "song-0").inOrder()
    }

    @Test
    fun `a new queue that starts with the song fading in silences the old one too`() = runTest {
        val session = Session(this, songs(4))
        session.advanceTo(25_000)
        assertThat(session.currentId).isEqualTo("song-1")

        session.player.setMediaItems(songs(4).drop(1), 0, 0L)
        session.advance(300)

        assertOnlyPlays(session, "song-1")
        assertThat(session.player.currentPosition).isLessThan(400L)
        assertThat(session.started).containsExactly("song-1", "song-1").inOrder()
    }

    // ── shuffle, repeat and the queue ────────────────────────────────────────────

    @Test
    fun `shuffle turned on during the song decides what fades in`() = runTest {
        val session = Session(this, songs(5))
        session.advanceTo(10_000)

        session.player.setShuffleModeEnabled(true)
        session.rig.outgoing.player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(4, 0, 3, 1, 2), 0L))
        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-3")
        assertThat(session.player.shuffleModeEnabled).isTrue()

        // The incoming player follows the same shuffled order.
        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-3", "song-1").inOrder()
    }

    @Test
    fun `shuffle turned on during the fade decides the next one`() = runTest {
        val session = Session(this, songs(5))
        session.advanceTo(25_000)

        session.player.setShuffleModeEnabled(true)
        session.rig.incoming.player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 1, 4, 3, 2), 0L))
        session.advance(FADE_MS.toLong())
        assertOnlyPlays(session, "song-1")

        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-1", "song-4").inOrder()
    }

    @Test
    fun `shuffle turned on right after the fade decides the next one`() = runTest {
        val session = Session(this, songs(5))
        session.advanceTo(24_000)
        session.advance(FADE_MS + 100L)

        session.player.setShuffleModeEnabled(true)
        session.rig.incoming.player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 1, 3, 2, 4), 0L))
        session.advanceTo(24_500)

        assertThat(session.started).containsExactly("song-1", "song-3").inOrder()
    }

    @Test
    fun `repeat changed during the fade survives a pause`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(25_000)

        session.player.repeatMode = Player.REPEAT_MODE_ALL
        session.player.pause()
        session.advance(1_000)

        assertThat(session.player.repeatMode).isEqualTo(Player.REPEAT_MODE_ALL)
    }

    @Test
    fun `a song queued during the fade plays next`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(25_000)

        session.rig.incoming.edit { add(2, MediaItem.Builder().setMediaId("queued").build()) }
        session.advance(FADE_MS.toLong())
        assertOnlyPlays(session, "song-1")

        session.advanceTo(24_500)
        assertThat(session.started).containsExactly("song-1", "queued").inOrder()
    }

    // ── settings, speed and song length ──────────────────────────────────────────

    @Test
    fun `changing the crossfade during the fade leaves it alone`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(25_000)
        val positionBefore = session.player.currentPosition

        for (seconds in 1..5) {
            session.settings.value = session.settings.value.copy(durationMs = seconds * 1_000)
            session.advance(100)
        }
        session.settings.value = session.settings.value.copy(mode = TransitionMode.NONE)
        session.advance(FADE_MS.toLong())

        assertThat(session.player.currentPosition).isGreaterThan(positionBefore + FADE_MS)
        assertOnlyPlays(session, "song-1")
        assertThat(session.started).containsExactly("song-1")
    }

    @Test
    fun `at double speed the old song fades until its very end`() = runTest {
        val session = Session(this, songs(3), fadeMs = 4_000)
        session.rig.outgoing.speed = 2f
        session.rig.outgoing.setPlaying(false)
        session.rig.outgoing.setPlaying(true)

        // 4 s of fade take the last 8 s of the song.
        session.advance(10_800)
        assertThat(session.started).isEmpty()
        session.advance(400)
        assertThat(session.started).containsExactly("song-1")
        session.advance(3_600)
        assertThat(session.rig.outgoing.isPlaying).isTrue()
        assertThat(session.rig.outgoing.position()).isAtLeast(29_000L)
        session.advance(500)
        assertOnlyPlays(session, "song-1")
    }

    @Test
    fun `a fade covers at most a third of a short song`() = runTest {
        val session = Session(this, songs(3), fadeMs = 12_000) { 12_000L }

        session.advance(7_500)
        assertOnlyPlays(session, "song-0")
        assertThat(session.started).isEmpty()

        session.advance(1_000)
        assertThat(session.started).containsExactly("song-1")
    }

    // ── loading ──────────────────────────────────────────────────────────────────

    @Test
    fun `only the player that fades a song in buffers it ahead`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(5_000)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isFalse()

        // Pausing or seeking does not call the crossfade off for good.
        session.player.pause()
        session.advance(2_000)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isFalse()
        session.player.play()
        session.player.seekTo(10_000L)
        session.advance(500)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isFalse()

        // Nor does the player that fades in load ahead before its own crossfade is decided.
        session.advanceTo(22_000)
        assertThat(session.buffersNextSong(session.rig.incoming)).isFalse()
        session.advance(9_000)
        assertOnlyPlays(session, "song-1")
        assertThat(session.buffersNextSong(session.rig.incoming)).isFalse()
    }

    @Test
    fun `a song that ends without a crossfade has the next one buffered`() = runTest {
        val session = Session(this, songs(3))
        session.advanceTo(5_000)

        session.settings.value = session.settings.value.copy(mode = TransitionMode.NONE)
        session.advance(100)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isTrue()

        session.settings.value = session.settings.value.copy(mode = TransitionMode.OVERLAP)
        session.advance(100)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isFalse()
        // Too close to the end for a crossfade.
        session.player.seekTo(SONG_MS - 1_500)
        assertThat(session.buffersNextSong(session.rig.outgoing)).isTrue()
    }

    private companion object {
        const val SONG_MS = 30_000L
        const val FADE_MS = 6_000
        const val PAUSE_FADE_MS = 500
    }
}
