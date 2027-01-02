package com.pixel.player.data.keepplaying

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.presentation.viewmodel.QueueStateHolder
import com.pixel.player.utils.MediaItemBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeepPlayingControllerTest {

    private class Queue(var ids: List<String> = emptyList(), var currentIndex: Int = 0)

    private class QueueTimeline(private val size: Int) : Timeline() {
        override fun getWindowCount() = size
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long) = window
        override fun getPeriodCount() = size
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean) = period
        override fun getIndexOfPeriod(uid: Any) = uid as Int
        override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
    }

    private var isPaused = false

    private fun playerOf(queue: Queue) = mockk<Player>(relaxed = true) {
        every { mediaItemCount } answers { queue.ids.size }
        every { getMediaItemAt(any()) } answers { mediaItem(queue.ids[firstArg()]) }
        every { currentTimeline } answers { QueueTimeline(queue.ids.size) }
        every { currentMediaItemIndex } answers { queue.currentIndex }
        every { repeatMode } returns Player.REPEAT_MODE_OFF
        every { shuffleModeEnabled } returns false
        every { playWhenReady } answers { !isPaused }
        every { addMediaItems(any<List<MediaItem>>()) } answers {
            queue.ids = queue.ids + firstArg<List<MediaItem>>().map { it.mediaId }
        }
        every { removeMediaItems(any(), any()) } answers {
            queue.ids = queue.ids.filterIndexed { index, _ -> index !in firstArg<Int>() until secondArg<Int>() }
        }
    }

    private fun mediaItem(id: String): MediaItem = MediaItem.Builder().setMediaId(id).build()

    private val queue = Queue()
    private var master = playerOf(queue)

    /** The player fading in, while a crossfade runs. */
    private var incoming: Player? = null
    private val engine = mockk<DualPlayerEngine>(relaxed = true) {
        every { masterPlayer } answers { master }
        every { presentedPlayer } answers { incoming ?: master }
        every { isTransitionRunning() } answers { incoming != null }
        every { circularQueuePlayback } returns false
    }
    private val songSource = mockk<KeepPlayingEngine> {
        coEvery { continuationFor(any(), any(), any()) } returns emptyList()
    }
    private val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))

    @BeforeEach
    fun setUp() {
        mockkObject(MediaItemBuilder)
        every { MediaItemBuilder.build(any()) } answers { mediaItem(firstArg<Song>().id) }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MediaItemBuilder)
    }

    private fun picks(vararg ids: String) =
        ids.map { KeepPlayingPick(Song.emptySong().copy(id = it), emptyList()) }

    private fun TestScope.controller(keepPlaying: Boolean): KeepPlayingController {
        val preferences = mockk<UserPreferencesRepository> {
            every { keepPlayingSimilarSongsFlow } returns flowOf(keepPlaying)
        }
        return KeepPlayingController(songSource, preferences, queueStateHolder).also { it.attach(engine, this) }
    }

    /** A radio started from "seed", with Keep playing off. */
    private fun TestScope.radio(): KeepPlayingController =
        controller(keepPlaying = false).also { controller ->
            controller.beginRadio("seed")
            play(controller, listOf("seed"), 0)
            coVerify(exactly = 1) { songSource.continuationFor(listOf("seed"), any(), any()) }
        }

    private fun TestScope.play(controller: KeepPlayingController, ids: List<String>, index: Int) {
        queue.ids = ids
        queue.currentIndex = index
        controller.onPlaybackChanged()
        advanceUntilIdle()
    }

    @Test
    fun `a radio keeps getting songs after shuffle moves its seed away from the front`() = runTest {
        val controller = radio()

        play(controller, listOf("third", "seed", "second"), index = 2)

        coVerify(exactly = 1) { songSource.continuationFor(listOf("third", "seed", "second"), any(), any()) }
    }

    @Test
    fun `a queue that ends with a YouTube song continues from there`() = runTest {
        coEvery { songSource.youTubeContinuationFor(any(), any(), any()) } returns picks("more-1", "more-2")

        play(controller(keepPlaying = true), listOf("local", YOUTUBE_SONG), index = 1)

        coVerify(exactly = 1) {
            songSource.youTubeContinuationFor(match { it.id == YOUTUBE_SONG }, setOf("local", YOUTUBE_SONG), any())
        }
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }
        assertThat(queue.ids).containsExactly("local", YOUTUBE_SONG, "more-1", "more-2").inOrder()
    }

    @Test
    fun `a station goes on after a file of the user's own that it brought`() = runTest {
        coEvery { songSource.youTubeContinuationFor(any(), any(), any()) } returns emptyList()
        every { songSource.isFromYouTubeStation("own file") } returns true
        val controller = controller(keepPlaying = false)
        controller.beginRadio(YOUTUBE_SONG)

        play(controller, listOf(YOUTUBE_SONG, "own file"), index = 1)

        coVerify(exactly = 1) { songSource.youTubeContinuationFor(match { it.id == "own file" }, any(), any()) }
    }

    @Test
    fun `a restored station goes on with Keep playing off, also from a file of the user's own`() = runTest {
        coEvery { songSource.youTubeContinuationFor(any(), any(), any()) } returns emptyList()
        every { songSource.isFromYouTubeStation(any()) } returns false
        val controller = controller(keepPlaying = false)
        val restore = Job()
        queueStateHolder.trackQueueRestore(restore)

        // The first songs of a long queue come back without the one the station started with.
        controller.restoreRadio(YOUTUBE_SONG)
        play(controller, listOf("own file"), index = 0)
        assertThat(controller.radioSeedOf(master)).isEqualTo(YOUTUBE_SONG)

        queue.ids = listOf(YOUTUBE_SONG, "own file")
        queue.currentIndex = 1
        restore.complete()
        advanceUntilIdle()

        coVerify(exactly = 1) { songSource.youTubeContinuationFor(match { it.id == "own file" }, any(), any()) }
    }

    @Test
    fun `a saved seed does not make a station of a queue without it`() = runTest {
        val controller = controller(keepPlaying = false)
        controller.restoreRadio("seed")

        play(controller, listOf("album-1", "album-2"), index = 1)

        assertThat(controller.radioSeedOf(master)).isNull()
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }
    }

    @Test
    fun `a queue that ends with a local song never goes on from YouTube by itself`() = runTest {
        play(controller(keepPlaying = true), listOf(YOUTUBE_SONG, "local"), index = 1)

        coVerify(exactly = 1) { songSource.continuationFor(listOf(YOUTUBE_SONG, "local"), any(), any()) }
        coVerify(exactly = 0) { songSource.youTubeContinuationFor(any(), any(), any()) }
    }

    @Test
    fun `a station that could not be reached is asked again`() = runTest {
        coEvery { songSource.youTubeContinuationFor(any(), any(), any()) } throws
            YouTubeException(YouTubeProblem.OFFLINE, "offline") andThen picks("more")
        val controller = controller(keepPlaying = true)
        play(controller, listOf("first", YOUTUBE_SONG), index = 0)
        assertThat(queue.ids).doesNotContain("more")

        play(controller, queue.ids, index = 1)

        assertThat(queue.ids).contains("more")
    }

    @Test
    fun `a new queue ends the radio even when a later queue holds its seed again`() = runTest {
        val controller = radio()

        play(controller, listOf("album-1", "album-2"), index = 1)
        play(controller, listOf("seed", "album-3"), index = 1)

        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }

    @Test
    fun `the queue playing before the radio does not count as the radio`() = runTest {
        val controller = controller(keepPlaying = false)
        controller.beginRadio("seed")

        play(controller, listOf("album-1", "seed"), index = 1)
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }

        play(controller, listOf("seed"), index = 0)
        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }

    @Test
    fun `a queue restored paused at its end gets songs only once it plays`() = runTest {
        isPaused = true
        val controller = controller(keepPlaying = true)
        play(controller, listOf("first", "last"), index = 1)
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }

        isPaused = false
        controller.onPlaybackChanged()
        advanceUntilIdle()

        coVerify(exactly = 1) { songSource.continuationFor(listOf("first", "last"), any(), any()) }
    }

    @Test
    fun `songs that arrive while paused are added once playback goes on`() = runTest {
        val answer = CompletableDeferred<List<KeepPlayingPick>>()
        coEvery { songSource.continuationFor(any(), any(), any()) } coAnswers { answer.await() }
        val controller = controller(keepPlaying = true)
        play(controller, listOf("own"), index = 0)

        isPaused = true
        controller.onPlaybackChanged()
        answer.complete(picks("added-1", "added-2"))
        advanceUntilIdle()
        assertThat(queue.ids).containsExactly("own")

        isPaused = false
        controller.onPlaybackChanged()
        advanceUntilIdle()
        assertThat(queue.ids).containsExactly("own", "added-1", "added-2").inOrder()
        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }

    @Test
    fun `a queue still being attached is looked at only once it is whole`() = runTest {
        val controller = controller(keepPlaying = true)
        val attachment = Job()
        queueStateHolder.trackQueueAttach(attachment)
        play(controller, listOf("anchor"), index = 0)
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }

        queue.ids = listOf("first", "anchor", "last")
        queue.currentIndex = 1
        attachment.complete()
        advanceUntilIdle()

        coVerify(exactly = 1) { songSource.continuationFor(listOf("first", "anchor", "last"), any(), any()) }
    }

    @Test
    fun `songs chosen for a one-song queue stay out of a new queue that starts with the same song`() = runTest {
        val answer = CompletableDeferred<List<KeepPlayingPick>>()
        coEvery { songSource.continuationFor(any(), any(), any()) } coAnswers { answer.await() }
        val controller = controller(keepPlaying = true)
        play(controller, listOf("song"), index = 0)

        // The library queue around the same song is started, and its rest is still loading.
        val attachment = Job()
        queueStateHolder.trackQueueAttach(attachment)
        controller.onPlaybackChanged()
        answer.complete(picks("library-2", "library-3"))
        advanceUntilIdle()
        assertThat(queue.ids).containsExactly("song")

        queue.ids = listOf("song", "library-2", "library-3")
        attachment.complete()
        advanceUntilIdle()
        assertThat(queue.ids).containsExactly("song", "library-2", "library-3").inOrder()
        assertThat(controller.addedMediaIds.value).isEmpty()
    }

    @Test
    fun `clearing the added songs during a crossfade empties the queue the user sees`() = runTest {
        coEvery { songSource.continuationFor(any(), any(), any()) } returns picks("added-1", "added-2", "added-3")
        val controller = controller(keepPlaying = true)
        play(controller, listOf("own"), index = 0)
        assertThat(queue.ids).containsExactly("own", "added-1", "added-2", "added-3").inOrder()

        val incomingQueue = Queue(queue.ids, currentIndex = 1)
        val incomingPlayer = playerOf(incomingQueue)
        incoming = incomingPlayer
        controller.clearAddedSongs()

        // The first added song is already fading in.
        assertThat(incomingQueue.ids).containsExactly("own", "added-1").inOrder()
        assertThat(controller.addedMediaIds.value).containsExactly("added-1")

        master = incomingPlayer
        incoming = null
        controller.onPlaybackChanged()
        advanceUntilIdle()

        assertThat(incomingQueue.ids).containsExactly("own", "added-1").inOrder()
        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }

    private companion object {
        val YOUTUBE_SONG = YouTubeIds.songId("dQw4w9WgXcQ").toString()
    }
}
