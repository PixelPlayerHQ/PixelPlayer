package com.pixel.player.data.resume

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.abloop.AbLoopController
import com.pixel.player.data.abloop.AbLoopMarkers
import com.pixel.player.data.preferences.LongAudioResumeMode
import com.pixel.player.data.preferences.LongAudioResumePreferences
import com.pixel.player.data.preferences.LongAudioResumeSettings
import com.pixel.player.data.service.player.DualPlayerEngine
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class LongAudioResumeControllerTest {

    /** A playing player whose songs are all an hour long. */
    private class HourPlayer(var mediaId: String) {
        var positionMs = 0L
        var index = 0
        val seeks = mutableListOf<Long>()
        private val listener = slot<Player.Listener>()
        val player = mockk<Player>(relaxed = true).also { player ->
            every { player.addListener(capture(listener)) } just runs
            every { player.currentMediaItem } answers { item(mediaId) }
            every { player.currentPosition } answers { positionMs }
            every { player.duration } returns HOUR
            every { player.isPlaying } returns true
            every { player.playbackState } returns Player.STATE_READY
            every { player.isCurrentMediaItemSeekable } returns true
            every { player.isCurrentMediaItemLive } returns false
            every { player.seekTo(any<Long>()) } answers {
                seeks += firstArg<Long>()
                seekTo(firstArg())
            }
        }

        fun seekTo(targetMs: Long) {
            val from = info()
            positionMs = targetMs
            listener.captured.onPositionDiscontinuity(from, info(), Player.DISCONTINUITY_REASON_SEEK)
        }

        fun start(
            nextId: String,
            reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_SEEK,
            atMs: Long = 0L
        ) {
            val from = info()
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) index++
            mediaId = nextId
            positionMs = atMs
            val isAutomatic = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            listener.captured.onPositionDiscontinuity(
                from,
                info(),
                if (isAutomatic) Player.DISCONTINUITY_REASON_AUTO_TRANSITION else Player.DISCONTINUITY_REASON_SEEK
            )
            listener.captured.onMediaItemTransition(item(nextId), reason)
        }

        private fun info() =
            Player.PositionInfo(null, index, item(mediaId), null, index, positionMs, positionMs, -1, -1)

        private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()
    }

    private class Rig(testScope: TestScope, mode: LongAudioResumeMode) {
        val stored = mutableMapOf<String, LongAudioPosition>()
        val markers = MutableStateFlow<AbLoopMarkers?>(null)
        val first = HourPlayer("first")
        val present = slot<(Player) -> Unit>()
        var ownPosition: String? = null

        val controller = LongAudioResumeController(
            engine = mockk<DualPlayerEngine>(relaxed = true).also { engine ->
                every { engine.presentedPlayer } returns first.player
                every { engine.addTransitionDisplayPlayerListener(capture(present)) } just runs
                every { engine.songWithOwnPosition } answers { ownPosition }
                every { engine.songWithOwnPosition = any() } answers { ownPosition = firstArg() }
            },
            abLoopController = mockk<AbLoopController> {
                every { markers } returns this@Rig.markers
                every { isRestarting } returns false
            },
            preferences = mockk<LongAudioResumePreferences> {
                every { settings } returns flowOf(LongAudioResumeSettings(mode = mode))
            },
            store = mockk<LongAudioPositionStore> {
                coEvery { this@mockk.get(any()) } answers { stored[firstArg()] }
                coEvery { put(any()) } answers { firstArg<LongAudioPosition>().let { stored[it.songId] = it } }
                coEvery { remove(any()) } answers { stored.remove(firstArg<String>()) }
            },
            appScope = testScope.backgroundScope
        )

        init {
            stored["talk"] = LongAudioPosition("talk", 1_000_000L, HOUR)
            controller.attach(testScope.backgroundScope)
            testScope.runCurrent()
        }
    }

    @Test
    fun `automatic mode continues a chosen song and one that follows by itself`() = runTest {
        for (reason in listOf(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)) {
            val rig = Rig(this, LongAudioResumeMode.AUTOMATIC)
            rig.first.start("talk", reason)
            runCurrent()

            assertThat(rig.first.seeks).containsExactly(995_000L)
            assertThat(rig.controller.prompt.value).isNull()
        }
    }

    @Test
    fun `a start with its own position is left alone, once`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.AUTOMATIC)
        rig.ownPosition = "talk"
        rig.first.start("talk")
        runCurrent()
        assertThat(rig.first.seeks).isEmpty()

        rig.first.start("other")
        rig.first.start("talk", atMs = 70_000L)
        runCurrent()
        assertThat(rig.first.seeks).isEmpty()

        rig.first.start("other")
        rig.first.start("talk")
        runCurrent()
        assertThat(rig.first.seeks).hasSize(1)
    }

    @Test
    fun `repeats, seeks right after the start and A-B loops win over the stored position`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.AUTOMATIC)
        rig.first.start("talk")
        rig.first.seekTo(120_000L)
        runCurrent()
        assertThat(rig.first.seeks).isEmpty()

        rig.first.start("other")
        rig.first.start("talk")
        rig.markers.value = AbLoopMarkers("talk", 0L, 10_000L)
        runCurrent()
        assertThat(rig.first.seeks).isEmpty()

        rig.markers.value = null
        rig.stored["talk"] = LongAudioPosition("talk", 1_000_000L, HOUR)
        rig.first.start("talk", Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        rig.stored["talk"] = LongAudioPosition("talk", 1_000_000L, HOUR)
        runCurrent()
        assertThat(rig.first.seeks).isEmpty()
    }

    @Test
    fun `ask mode offers to continue and seeks only when accepted`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.ASK)
        rig.first.start("talk")
        runCurrent()
        assertThat(rig.controller.prompt.value).isEqualTo(LongAudioPrompt("talk", 995_000L))
        assertThat(rig.first.seeks).isEmpty()

        rig.controller.continueFromPrompt()

        assertThat(rig.first.seeks).containsExactly(995_000L)
        assertThat(rig.controller.prompt.value).isNull()
    }

    @Test
    fun `the offer goes away by itself, with the song, and for good when declined`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.ASK)
        rig.first.start("talk")
        advanceTimeBy(13_000L)
        assertThat(rig.controller.prompt.value).isNull()

        rig.first.start("other")
        rig.first.start("talk")
        runCurrent()
        assertThat(rig.controller.prompt.value).isNotNull()
        rig.first.start("other")
        assertThat(rig.controller.prompt.value).isNull()

        rig.first.start("talk")
        runCurrent()
        rig.controller.startOver()
        runCurrent()
        assertThat(rig.stored).doesNotContainKey("talk")
        assertThat(rig.first.seeks).isEmpty()
    }

    @Test
    fun `the place is kept while playing and when leaving, and forgotten at the end`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.AUTOMATIC)
        rig.first.positionMs = 600_000L
        advanceTimeBy(21_000L)
        assertThat(rig.stored["first"]?.positionMs).isEqualTo(600_000L)

        rig.first.positionMs = 700_000L
        rig.first.start("other")
        runCurrent()
        assertThat(rig.stored["first"]?.positionMs).isEqualTo(700_000L)

        rig.stored["other"] = LongAudioPosition("other", 900_000L, HOUR)
        rig.first.positionMs = HOUR
        rig.first.start("third", Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        runCurrent()
        assertThat(rig.stored).doesNotContainKey("other")

        rig.first.positionMs = 800_000L
        rig.controller.detach()
        runCurrent()
        assertThat(rig.stored["third"]?.positionMs).isEqualTo(800_000L)
    }

    @Test
    fun `during a crossfade the incoming song continues and the outgoing one is finished`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.AUTOMATIC)
        rig.stored["first"] = LongAudioPosition("first", 900_000L, HOUR)
        rig.first.positionMs = HOUR - 6_000L
        val incoming = HourPlayer("talk")
        rig.present.captured(incoming.player)
        runCurrent()

        assertThat(incoming.seeks).containsExactly(995_000L)
        assertThat(rig.first.seeks).isEmpty()
        assertThat(rig.stored).doesNotContainKey("first")
    }

    @Test
    fun `off neither seeks nor stores`() = runTest {
        val rig = Rig(this, LongAudioResumeMode.OFF)
        rig.first.positionMs = 600_000L
        rig.first.start("talk")
        advanceTimeBy(60_000L)

        assertThat(rig.first.seeks).isEmpty()
        assertThat(rig.stored.keys).containsExactly("talk")
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
