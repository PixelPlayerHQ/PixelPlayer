package com.pixel.player.data.service

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.media.ReplayGainManager
import com.pixel.player.data.media.ReplayGainManager.ReplayGainValues
import com.pixel.player.data.service.player.CrossfadeTestRig
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.service.player.FadingPlayer
import com.pixel.player.data.service.player.SongStartMonitor
import com.pixel.player.data.service.player.songs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Plays songs through the engine and a [FadingPlayer], with the processor wired up as in the service. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class ReplayGainProcessorTest {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** What the files hold; a song that is not in here has no gain, like a radio station. */
    private val gains = mutableMapOf(
        "song-0" to ReplayGainValues(trackGainDb = HALF_DB),
        "song-1" to ReplayGainValues(trackGainDb = QUARTER_DB),
    )
    private var readMs = 40L
    private val known = mutableSetOf<String>()

    private val manager = mockk<ReplayGainManager> {
        every { cachedReplayGain(any()) } answers {
            val id = firstArg<MediaItem>().mediaId
            if (id in known) gains[id] ?: ReplayGainValues() else null
        }
        coEvery { readReplayGain(any()) } coAnswers {
            val id = firstArg<MediaItem>().mediaId
            if (id !in known) delay(readMs)
            known += id
            gains[id] ?: ReplayGainValues()
        }
        every { getVolumeMultiplier(any(), any(), any()) } answers { callOriginal() }
        every { gainDbToVolume(any(), any()) } answers { callOriginal() }
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
        CrossfadeTestRig.tearDown()
    }

    private inner class Session(test: TestScope) {
        val rig = CrossfadeTestRig(test, songs(4), currentIndex = 0)
        lateinit var player: FadingPlayer
            private set
        val processor = ReplayGainProcessor(rig.engine, manager, scope, sessionPlayer = { player })

        init {
            present(rig.outgoing.player)
            rig.engine.addTransitionDisplayPlayerListener(::present)
            rig.engine.addPlayerSwapListener(::present)
            rig.engine.addTransitionFinishedListener(processor::onTransitionFinished)
            SongStartMonitor(rig.engine) { player, _, _ -> processor.apply(player.currentMediaItem) }.attach()
        }

        private fun present(enginePlayer: Player) {
            if (::player.isInitialized) {
                if (player.innerPlayer === enginePlayer) return
                player.abandonFade()
            }
            player = FadingPlayer(
                innerPlayer = enginePlayer,
                scope = scope,
                fadeDurationMsProvider = { RAMP_MS },
                onFadeChanged = rig.engine::onSessionFadeChanged,
            )
        }

        fun pauseAndPlay() {
            player.pause()
            rig.advance(RAMP_MS * 2L)
            player.play()
            rig.advance(RAMP_MS * 2L)
        }

        fun assertHeardAt(volume: Float) =
            assertThat(player.innerPlayer.volume).isWithin(0.001f).of(volume)
    }

    @Test
    fun `turned off, the music goes back to full volume and stays there`() = runTest {
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)
        session.assertHeardAt(0.5f)

        session.processor.setEnabled(false)
        session.assertHeardAt(1f)

        session.pauseAndPlay()
        session.assertHeardAt(1f)
        session.player.seekToNextMediaItem()
        session.rig.advance(100)
        session.assertHeardAt(1f)
    }

    @Test
    fun `the gain of a YouTube song is asked for once it is to play`() {
        val item = MediaItem.Builder()
            .setMediaId("song-0")
            .setUri(mockk<Uri> { every { this@mockk.toString() } returns "youtube://dQw4w9WgXcQ" })
            .build()
        var isToPlay = false
        val player = mockk<Player>(relaxed = true) {
            every { currentMediaItem } returns item
            every { playWhenReady } answers { isToPlay }
        }
        val engine = mockk<DualPlayerEngine> { every { isIncomingPresented } returns false }
        readMs = 0L
        val processor = ReplayGainProcessor(engine, manager, CoroutineScope(Dispatchers.Unconfined), sessionPlayer = { player })

        processor.setEnabled(true)
        processor.prefetch(item)
        coVerify(exactly = 0) { manager.readReplayGain(any()) }

        isToPlay = true
        processor.refresh()
        coVerify(exactly = 1) { manager.readReplayGain(item) }
        verify { player.volume = match { it in 0.499f..0.501f } }
    }

    @Test
    fun `a song without a gain, such as a radio station, plays at full volume`() = runTest {
        gains -= "song-1"
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)

        session.player.seekToNextMediaItem()
        session.rig.advance(100)
        session.assertHeardAt(1f)

        session.pauseAndPlay()
        session.assertHeardAt(1f)
    }

    @Test
    fun `a gain read while the song still ramps up is where the ramp ends`() = runTest {
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)
        session.player.pause()
        session.rig.advance(RAMP_MS * 2L)

        session.player.seekToNextMediaItem()
        session.player.play()
        session.rig.advance(RAMP_MS * 2L)

        session.assertHeardAt(0.25f)
    }

    @Test
    fun `resuming never sounds louder than the song's level`() = runTest {
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)
        session.player.pause()
        session.rig.advance(RAMP_MS * 2L)

        session.player.play()
        repeat(RAMP_MS * 2 / 20) {
            assertThat(session.player.innerPlayer.volume).isAtMost(0.501f)
            session.rig.advance(20)
        }
        session.assertHeardAt(0.5f)
    }

    @Test
    fun `a crossfade ends at the level of the next song`() = runTest {
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)

        session.rig.startCrossfade(fadeMs = 1_000)
        session.rig.advance(500)
        assertThat(session.rig.engine.isIncomingPresented).isTrue()
        assertThat(session.rig.outgoing.volume).isAtMost(0.5f)
        assertThat(session.rig.incoming.volume).isAtMost(0.251f)
        session.rig.advance(1_000)

        assertThat(session.player.innerPlayer).isSameInstanceAs(session.rig.incoming.player)
        session.assertHeardAt(0.25f)
        session.pauseAndPlay()
        session.assertHeardAt(0.25f)
    }

    @Test
    fun `a gain that takes longer to read than the crossfade is applied afterwards`() = runTest {
        val session = Session(this)
        session.processor.setEnabled(true)
        session.rig.advance(100)
        readMs = 3_000

        session.rig.startCrossfade(fadeMs = 1_000)
        session.rig.advance(1_500)
        // Not a jump to full volume: the last song's level is the better guess.
        session.assertHeardAt(0.5f)
        session.rig.advance(3_500)

        session.assertHeardAt(0.25f)
    }

    private companion object {
        const val RAMP_MS = 200
        const val HALF_DB = -6.0206f
        const val QUARTER_DB = -12.0412f
    }
}
