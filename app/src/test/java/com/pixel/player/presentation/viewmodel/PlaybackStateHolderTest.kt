package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.chapters.ChapterController
import com.pixel.player.data.chapters.SongChapter
import com.pixel.player.data.chapters.SongChapters
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.utils.HandQueueMarks
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.QueuePlacement
import com.pixel.player.utils.insertionIndexFor
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import io.mockk.every
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import java.util.IdentityHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import androidx.media3.session.MediaController

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class PlaybackStateHolderTest {

    private val dualPlayerEngine: DualPlayerEngine = mockk(relaxed = true)
    private val userPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val queueStateHolder: QueueStateHolder = mockk(relaxed = true)
    private var playingChapters: SongChapters? = null
    private val chapterController: ChapterController = mockk {
        every { chaptersOf(any()) } answers { playingChapters }
    }
    private val appContext: Context = mockk(relaxed = true)
    private val powerManager: PowerManager = mockk(relaxed = true)

    private fun createHolder(
        queueStateHolder: QueueStateHolder = this.queueStateHolder
    ) = PlaybackStateHolder(
        dualPlayerEngine = dualPlayerEngine,
        userPreferencesRepository = userPreferencesRepository,
        queueStateHolder = queueStateHolder,
        chapterController = chapterController,
        appContext = appContext
    )

    private fun snapshot(
        mediaId: String = "duplicate-song",
        positionMs: Long = 48_000L
    ) = PlaybackQueueSnapshot(
        items = listOf(
            PlaybackQueueItemSnapshot(
                mediaId = mediaId,
                uri = "file:///music/$mediaId.mp3"
            )
        ),
        currentMediaId = mediaId,
        currentIndex = 0,
        currentPositionMs = positionMs
    )

    init {
        every { appContext.getSystemService(Context.POWER_SERVICE) } returns powerManager
        every { powerManager.isInteractive } returns true
    }

    @Test
    fun `paused override does not bleed into later occurrence with same media id`() {
        val holder = createHolder()

        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.rememberPausedPositionOverride("duplicate-song", 91_000L)

        holder.onPlaybackOccurrenceTransition("another-song")
        holder.onPlaybackOccurrenceTransition("duplicate-song")
        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)

        assertEquals(0L, holder.currentPosition.value)
    }

    @Test
    fun `clearing latest media controller restores previous activity controller`() {
        val holder = createHolder()
        val mainController = mockk<MediaController>(relaxed = true)
        val externalController = mockk<MediaController>(relaxed = true)

        holder.setMediaController(mainController)
        holder.setMediaController(externalController)

        assertSame(externalController, holder.mediaController)

        holder.clearMediaController(externalController)

        assertSame(mainController, holder.mediaController)
    }

    @Test
    fun `clearing stale media controller keeps active controller`() {
        val holder = createHolder()
        val mainController = mockk<MediaController>(relaxed = true)
        val externalController = mockk<MediaController>(relaxed = true)

        holder.setMediaController(externalController)
        holder.setMediaController(mainController)

        holder.clearMediaController(externalController)

        assertSame(mainController, holder.mediaController)
    }

    @Test
    fun `cold start snapshot only applies to the first matching occurrence`() = runTest {
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns snapshot()

        val holder = createHolder()
        holder.initialize(this)
        advanceUntilIdle()

        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)
        assertEquals(48_000L, holder.currentPosition.value)

        holder.onPlaybackOccurrenceTransition("another-song")
        holder.onPlaybackOccurrenceTransition("duplicate-song")
        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)

        assertEquals(0L, holder.currentPosition.value)
    }

    @Test
    fun `late cold start snapshot binds to the already active first occurrence`() = runTest {
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns snapshot()

        val holder = createHolder()
        holder.initialize(this)
        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)
        assertEquals(0L, holder.currentPosition.value)

        advanceUntilIdle()

        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)

        assertEquals(48_000L, holder.currentPosition.value)
    }

    @Test
    fun `late cold start snapshot is discarded after playback occurrence advances`() = runTest {
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns snapshot()

        val holder = createHolder()
        holder.initialize(this)
        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.onPlaybackOccurrenceTransition("another-song")
        holder.onPlaybackOccurrenceTransition("duplicate-song")

        advanceUntilIdle()

        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)

        assertEquals(0L, holder.currentPosition.value)
    }

    @Test
    fun `late cold start snapshot is discarded after first occurrence already ended`() = runTest {
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns snapshot()

        val holder = createHolder()
        holder.initialize(this)
        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.onPlaybackOccurrenceTransition(null)

        advanceUntilIdle()

        holder.ensureCurrentPlaybackOccurrence("duplicate-song")
        holder.syncCurrentPositionFromPlayer("duplicate-song", 0L)

        assertEquals(0L, holder.currentPosition.value)
    }

    // --- Auto-play on skip and Previous ---

    private fun connectedController(
        playWhenReady: Boolean = false,
        hasNext: Boolean = true,
        hasPrevious: Boolean = true,
        positionMs: Long = 5_000L,
        state: Int = Player.STATE_READY
    ): MediaController = mockk<MediaController>(relaxed = true).also { controller ->
        every { controller.isConnected } returns true
        every { controller.playWhenReady } returns playWhenReady
        every { controller.hasNextMediaItem() } returns hasNext
        every { controller.hasPreviousMediaItem() } returns hasPrevious
        every { controller.currentPosition } returns positionMs
        every { controller.playbackState } returns state
        every { controller.mediaItemCount } returns 3
        every { controller.currentMediaItem } returns null
    }

    /**
     * A holder whose "Auto-play on skip" and "Previous button" preferences are [autoplayOnSkip]
     * and [previousButtonBehavior], driving [controller].
     */
    private fun TestScope.holderFor(
        controller: MediaController,
        autoplayOnSkip: Boolean = true,
        previousButtonBehavior: PreviousButtonBehavior = PreviousButtonBehavior.RESTART_TRACK,
        queueStateHolder: QueueStateHolder = this@PlaybackStateHolderTest.queueStateHolder,
        circularQueuePlayback: Boolean = false
    ): PlaybackStateHolder {
        // Finite flows, so the collectors started by initialize() let runTest finish.
        every { userPreferencesRepository.autoplayOnSkipFlow } returns flowOf(autoplayOnSkip)
        every { userPreferencesRepository.circularQueuePlaybackFlow } returns flowOf(circularQueuePlayback)
        every { userPreferencesRepository.previousButtonBehaviorFlow } returns flowOf(previousButtonBehavior)
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns null
        // Shuffle edits the player the session presents, which the controller mirrors.
        every { dualPlayerEngine.presentedPlayer } returns controller
        return createHolder(queueStateHolder).also { holder ->
            holder.initialize(this)
            advanceUntilIdle()
            holder.setMediaController(controller)
        }
    }

    @Test
    fun `next while paused starts playback when auto-play on skip is on`() = runTest {
        val controller = connectedController()

        holderFor(controller).nextSong()

        verifyOrder {
            controller.seekToNext()
            controller.play()
        }
    }

    @Test
    fun `next while paused stays paused when auto-play on skip is off`() = runTest {
        val controller = connectedController()

        holderFor(controller, autoplayOnSkip = false).nextSong()

        verify { controller.seekToNext() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `next while already playing does not call play again`() = runTest {
        val controller = connectedController(playWhenReady = true)

        holderFor(controller).nextSong()

        verify { controller.seekToNext() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `next on the last item does not resume the paused song`() = runTest {
        val controller = connectedController(hasNext = false)

        holderFor(controller).nextSong()

        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `next on the last item goes back to the first song with circular queue on`() = runTest {
        val controller = connectedController(playWhenReady = true, hasNext = false)

        holderFor(controller, circularQueuePlayback = true).nextSong()

        verify { controller.seekTo(0, 0L) }
        verify(exactly = 0) { controller.seekToNext() }
    }

    @Test
    fun `circular next from a paused last song follows auto-play on skip`() = runTest {
        val controller = connectedController(hasNext = false)

        holderFor(controller, circularQueuePlayback = true).nextSong()

        verifyOrder {
            controller.seekTo(0, 0L)
            controller.play()
        }
    }

    @Test
    fun `previous between 3 and 10 seconds moves to the previous track`() = runTest {
        // Media3's seekToPrevious() restarts the track past 3 s, so it must not be used here.
        val controller = connectedController(positionMs = 5_000L)

        holderFor(controller).previousSong()

        verifyOrder {
            controller.seekToPreviousMediaItem()
            controller.play()
        }
        verify(exactly = 0) { controller.seekToPrevious() }
        verify(exactly = 0) { controller.seekTo(0L) }
    }

    @Test
    fun `previous after 10 seconds restarts the track without auto-play`() = runTest {
        val controller = connectedController(positionMs = 12_000L)

        holderFor(controller).previousSong()

        verify { controller.seekTo(0L) }
        verify(exactly = 0) { controller.seekToPreviousMediaItem() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `previous on the first item restarts it instead of doing nothing`() = runTest {
        val controller = connectedController(hasPrevious = false, positionMs = 1_000L)

        holderFor(controller).previousSong()

        verify { controller.seekTo(0L) }
        verify(exactly = 0) { controller.seekToPreviousMediaItem() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `previous after 10 seconds moves to the previous track in previous-track mode`() = runTest {
        val controller = connectedController(positionMs = 30_000L)

        holderFor(controller, previousButtonBehavior = PreviousButtonBehavior.PREVIOUS_TRACK).previousSong()

        verifyOrder {
            controller.seekToPreviousMediaItem()
            controller.play()
        }
        verify(exactly = 0) { controller.seekTo(0L) }
        verify(exactly = 0) { controller.seekToPrevious() }
    }

    @Test
    fun `previous early in the song still moves back in previous-track mode`() = runTest {
        val controller = connectedController(positionMs = 1_000L)

        holderFor(controller, previousButtonBehavior = PreviousButtonBehavior.PREVIOUS_TRACK).previousSong()

        verify { controller.seekToPreviousMediaItem() }
        verify(exactly = 0) { controller.seekTo(0L) }
    }

    @Test
    fun `previous on the first item restarts it in previous-track mode`() = runTest {
        val controller = connectedController(hasPrevious = false, positionMs = 30_000L)

        holderFor(controller, previousButtonBehavior = PreviousButtonBehavior.PREVIOUS_TRACK).previousSong()

        verify { controller.seekTo(0L) }
        verify(exactly = 0) { controller.seekToPreviousMediaItem() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `previous in previous-track mode stays paused when auto-play on skip is off`() = runTest {
        val controller = connectedController(positionMs = 30_000L)

        holderFor(
            controller,
            autoplayOnSkip = false,
            previousButtonBehavior = PreviousButtonBehavior.PREVIOUS_TRACK
        ).previousSong()

        verify { controller.seekToPreviousMediaItem() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `current previous button behavior mirrors the preference`() = runTest {
        val controller = connectedController()

        assertEquals(
            PreviousButtonBehavior.RESTART_TRACK,
            holderFor(controller).currentPreviousButtonBehavior()
        )
        assertEquals(
            PreviousButtonBehavior.PREVIOUS_TRACK,
            holderFor(controller, previousButtonBehavior = PreviousButtonBehavior.PREVIOUS_TRACK)
                .currentPreviousButtonBehavior()
        )
    }

    @Test
    fun `force previous while paused moves back and starts playback`() = runTest {
        val controller = connectedController(positionMs = 30_000L)

        holderFor(controller).forcePreviousSong()

        verifyOrder {
            controller.seekToPreviousMediaItem()
            controller.play()
        }
    }

    private fun playChapterTwoOfThree() {
        playingChapters = SongChapters(
            mediaId = "show",
            chapters = listOf(SongChapter(0, "One"), SongChapter(60_000, "Two"), SongChapter(120_000, "Three")),
            currentIndex = 1,
            areSkipped = true
        )
    }

    @Test
    fun `next goes to the next chapter and follows auto-play on skip`() = runTest {
        playChapterTwoOfThree()
        val controller = connectedController(positionMs = 65_000L)

        holderFor(controller).nextSong()

        verifyOrder {
            controller.seekTo(120_000L)
            controller.play()
        }
        verify(exactly = 0) { controller.seekToNext() }
    }

    @Test
    fun `next in the last chapter changes the song, past the session's own chapter skip`() = runTest {
        playChapterTwoOfThree()
        val controller = connectedController(positionMs = 125_000L)

        holderFor(controller).nextSong()

        verify(exactly = 1) { controller.seekToNextMediaItem() }
    }

    @Test
    fun `previous starts a chapter over after 10 seconds and goes back before`() = runTest {
        playChapterTwoOfThree()
        val late = connectedController(positionMs = 75_000L)
        holderFor(late).previousSong()
        verify { late.seekTo(60_000L) }
        verify(exactly = 0) { late.play() }

        val early = connectedController(positionMs = 65_000L)
        holderFor(early).previousSong()
        verifyOrder {
            early.seekTo(0L)
            early.play()
        }
        verify(exactly = 0) { early.seekToPreviousMediaItem() }
    }

    @Test
    fun `a swipe to the next song leaves the chapters`() = runTest {
        playChapterTwoOfThree()
        val controller = connectedController(positionMs = 65_000L)

        holderFor(controller).forceNextSong()

        verify(exactly = 1) { controller.seekToNextMediaItem() }
        verify(exactly = 0) { controller.seekTo(any<Long>()) }
    }

    @Test
    fun `skip from an idle player prepares it before playing`() = runTest {
        val controller = connectedController(state = Player.STATE_IDLE)

        holderFor(controller).nextSong()

        verifyOrder {
            controller.seekToNext()
            controller.prepare()
            controller.play()
        }
    }

    // --- Owner-scoped teardown ---

    // Separate Job so each owner has its own identity, while still running on the test
    // dispatcher that advanceTimeBy drives.
    private fun TestScope.ownerScope(): CoroutineScope = CoroutineScope(coroutineContext + Job())

    /** A playing controller whose reported position is read from [positionMs] on every tick. */
    private fun playingController(positionMs: () -> Long): MediaController =
        connectedController(playWhenReady = true).also { controller ->
            every { controller.isPlaying } returns true
            every { controller.currentPosition } answers { positionMs() }
        }

    /** Binds a holder to [owners] in order, so the last one is the current owner. */
    private fun TestScope.holderBoundTo(
        vararg owners: CoroutineScope,
        controller: MediaController
    ): PlaybackStateHolder {
        every { userPreferencesRepository.autoplayOnSkipFlow } returns flowOf(true)
        every { userPreferencesRepository.previousButtonBehaviorFlow } returns
            flowOf(PreviousButtonBehavior.RESTART_TRACK)
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns null
        return createHolder().also { holder ->
            owners.forEach(holder::initialize)
            runCurrent()
            holder.setMediaController(controller)
            // Progress only ticks while someone observes the position, as the player UI does.
            backgroundScope.launch { holder.currentPosition.collect {} }
            holder.startProgressUpdates()
            runCurrent()
        }
    }

    @Test
    fun `stale owner clearing keeps the newer owner's progress updates running`() = runTest {
        var positionMs = 5_000L
        val staleOwner = ownerScope()
        val currentOwner = ownerScope()
        val holder = holderBoundTo(staleOwner, currentOwner, controller = playingController { positionMs })
        assertEquals(5_000L, holder.currentPosition.value)

        holder.onCleared(staleOwner)
        staleOwner.cancel()
        positionMs = 7_000L
        advanceTimeBy(1_500L)
        runCurrent()

        assertEquals(7_000L, holder.currentPosition.value)
        currentOwner.cancel()
    }

    @Test
    fun `current owner clearing stops its progress updates`() = runTest {
        var positionMs = 5_000L
        val owner = ownerScope()
        val holder = holderBoundTo(owner, controller = playingController { positionMs })
        assertEquals(5_000L, holder.currentPosition.value)

        holder.onCleared(owner)
        positionMs = 7_000L
        advanceTimeBy(1_500L)
        runCurrent()
        // Unbound, so a later start request has no scope to run in.
        holder.startProgressUpdates()
        advanceTimeBy(1_500L)
        runCurrent()

        assertEquals(5_000L, holder.currentPosition.value)
        owner.cancel()
    }

    @Test
    fun `current owner clearing moves progress updates to the surviving owner`() = runTest {
        var positionMs = 5_000L
        val mainActivityOwner = ownerScope()
        val externalPlayerOwner = ownerScope()
        // Progress starts while ExternalPlayerActivity's view model is current, so in its scope.
        val holder = holderBoundTo(
            mainActivityOwner,
            externalPlayerOwner,
            controller = playingController { positionMs }
        )
        assertEquals(5_000L, holder.currentPosition.value)

        // ViewModel.clear() cancels the scope before onCleared runs.
        externalPlayerOwner.cancel()
        holder.onCleared(externalPlayerOwner)
        positionMs = 7_000L
        advanceTimeBy(1_500L)
        runCurrent()

        assertEquals(7_000L, holder.currentPosition.value)
        mainActivityOwner.cancel()
    }

    @Test
    fun `the position is sampled often only while the player's slider is visible`() = runTest {
        var positionMs = 5_000L
        val owner = ownerScope()
        val holder = holderBoundTo(owner, controller = playingController { positionMs })

        positionMs = 5_300L
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(5_000L, holder.currentPosition.value)

        // Opening the player shows the current position without waiting for the slow tick.
        holder.setPlayerSliderVisible(true)
        runCurrent()
        assertEquals(5_300L, holder.currentPosition.value)

        positionMs = 5_600L
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(5_600L, holder.currentPosition.value)
        owner.cancel()
    }

    @Test
    fun `stale owner clearing restarts the progress updates it was running`() = runTest {
        var positionMs = 5_000L
        val mainActivityOwner = ownerScope()
        val externalPlayerOwner = ownerScope()
        val holder = holderBoundTo(mainActivityOwner, controller = playingController { positionMs })
        holder.initialize(externalPlayerOwner)
        runCurrent()

        mainActivityOwner.cancel()
        holder.onCleared(mainActivityOwner)
        positionMs = 7_000L
        advanceTimeBy(1_500L)
        runCurrent()

        assertEquals(7_000L, holder.currentPosition.value)
        externalPlayerOwner.cancel()
    }

    @Test
    fun `a live station has no duration even when its stream reports one`() {
        val holder = createHolder()

        val stationDuration = holder.resolveDurationForPlaybackState(
            song = song("radio:960e57c5").copy(duration = 0L),
            reportedDurationMs = 60_000L,
            currentPositionMs = 42_000L
        )
        val songDuration = holder.resolveDurationForPlaybackState(
            song = song("7"),
            reportedDurationMs = 180_500L,
            currentPositionMs = 42_000L
        )

        assertEquals(0L, stationDuration)
        assertEquals(180_500L, songDuration)
    }

    // --- Playlist tags across a shuffle rebuild ---

    private fun song(id: String) = Song(
        id = id,
        title = id,
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null
    )

    private fun playlistOf(size: Int) = List(size) { index -> song("song-$index") }

    /**
     * A player queue of [songs], tagged by position with [playlistIds], playing the entry at
     * [currentIndex]. Bundle extras are stubs on the JVM, so the tags live in [tags], and
     * [controller] edits [items] the way the player would.
     */
    private inner class TaggedQueue(
        songs: List<Song>,
        playlistIds: List<String?>,
        currentIndex: Int
    ) {
        val tags = IdentityHashMap<MediaItem, String>()
        val items: MutableList<MediaItem> = songs.mapIndexedTo(mutableListOf()) { index, song ->
            MediaItem.Builder().setMediaId(song.id).build().also { item ->
                playlistIds[index]?.let { tags[item] = it }
            }
        }
        var playing: MediaItem = items[currentIndex]
            private set
        var onEntryRead: () -> Unit = {}
        val controller: MediaController = connectedController().also { controller ->
            every { controller.currentTimeline } answers { timelineOf(items.toList()) }
            every { controller.mediaItemCount } answers { items.size }
            every { controller.getMediaItemAt(any()) } answers { items[firstArg<Int>()] }
            every { controller.currentMediaItem } answers { playing }
            every { controller.currentMediaItemIndex } answers {
                items.indexOfFirst { it === playing }
            }
            every { controller.replaceMediaItems(any(), any(), any()) } answers {
                val fromIndex = firstArg<Int>()
                repeat(secondArg<Int>() - fromIndex) { items.removeAt(fromIndex) }
                items.addAll(fromIndex, thirdArg<List<MediaItem>>())
            }
            every { controller.addMediaItems(any<Int>(), any<List<MediaItem>>()) } answers {
                items.addAll(firstArg<Int>(), secondArg<List<MediaItem>>())
            }
            every { controller.removeMediaItems(any(), any()) } answers {
                items.subList(firstArg(), secondArg()).clear()
            }
        }

        private fun timelineOf(entries: List<MediaItem>) = mockk<Timeline> {
            every { windowCount } returns entries.size
            every { getWindow(any(), any<Timeline.Window>()) } answers {
                onEntryRead()
                secondArg<Timeline.Window>().also { it.mediaItem = entries[firstArg<Int>()] }
            }
        }

        /** Each entry as (media id, playlist tag), in player order. */
        fun entries(): List<Pair<String, String?>> = items.map { it.mediaId to tags[it] }

        /** Playback moves on to the entry at [index]. */
        fun playOn(index: Int) {
            playing = items[index]
        }
    }

    /**
     * Runs [block] with MediaItemBuilder keeping playlist tags in [tags], and with a clock that
     * moves on so one shuffle toggle can follow another.
     */
    private suspend fun withPlaylistTagsIn(
        tags: IdentityHashMap<MediaItem, String>,
        block: suspend () -> Unit
    ) {
        var nowMs = 10_000L
        mockkStatic(SystemClock::class)
        mockkObject(MediaItemBuilder)
        try {
            every { SystemClock.elapsedRealtime() } answers {
                nowMs += 1_000L
                nowMs
            }
            every { MediaItemBuilder.build(any()) } answers {
                MediaItem.Builder().setMediaId(firstArg<Song>().id).build()
            }
            every { MediaItemBuilder.playlistIdOf(any()) } answers { tags[firstArg<MediaItem>()] }
            every { MediaItemBuilder.withPlaylistId(any(), any()) } answers {
                firstArg<MediaItem>().also { item -> secondArg<String?>()?.let { tags[item] = it } }
            }
            every { userPreferencesRepository.persistentShuffleEnabledFlow } returns flowOf(false)
            every { userPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.CURRENT_QUEUE)
            block()
        } finally {
            unmockkObject(MediaItemBuilder)
            unmockkStatic(SystemClock::class)
        }
    }

    /** Toggles shuffle, waits for it to finish and returns the new queue. */
    private suspend fun PlaybackStateHolder.toggleShuffleAndWait(queue: List<Song>): List<Song> {
        val wasShuffled = stablePlayerState.value.isShuffleEnabled
        var newQueue = queue
        toggleShuffle(queue) { newQueue = it }
        stablePlayerState.first {
            it.isShuffleEnabled != wasShuffled && !it.isShuffleTransitionInProgress
        }
        return newQueue
    }

    /** Toggles shuffle and waits until it reports that it changed nothing. */
    private suspend fun PlaybackStateHolder.toggleShuffleWithoutEffect(queue: List<Song>) {
        val unchanged = CompletableDeferred<Unit>()
        toggleShuffle(queue, onShuffleUnchanged = { unchanged.complete(Unit) }) {}
        unchanged.await()
    }

    @Test
    fun `shuffling a large playlist queue keeps a hand-added copy of a playlist song untagged`() = runTest {
        val playlistSongs = playlistOf(81)
        val duplicated = playlistSongs[5]
        // The last entry is the copy added through Play next, which has no tag.
        val songs = playlistSongs + duplicated
        val queue = TaggedQueue(songs, playlistSongs.map { "playlist" } + null, currentIndex = 0)

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller)

            holder.toggleShuffleAndWait(songs)

            val duplicatedTags = queue.entries().filter { it.first == duplicated.id }.map { it.second }
            assertEquals(listOf("playlist", null), duplicatedTags.sortedBy { it == null })
            assertEquals(playlistSongs.size, queue.entries().count { it.second != null })
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `shuffling while the playlist copy of a song plays keeps its hand-added copy untagged`() = runTest {
        val playlistSongs = playlistOf(81)
        val duplicated = playlistSongs[5]
        val songs = playlistSongs + duplicated
        // The playlist's own copy plays and keeps its tag as it moves to the front, so the copy
        // added through Play next must not be handed that tag as well.
        val queue = TaggedQueue(songs, playlistSongs.map { "playlist" } + null, currentIndex = 5)
        val playing = queue.playing

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller)

            holder.toggleShuffleAndWait(songs)

            assertSame(playing, queue.items[0])
            val rebuilt = queue.entries().drop(1)
            assertEquals(listOf(null), rebuilt.filter { it.first == duplicated.id }.map { it.second })
            assertEquals(playlistSongs.size - 1, rebuilt.count { it.second != null })
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `whole library shuffle puts the library after the playing song and shuffle off restores library order`() = runTest {
        val album = List(3) { index -> song("${index + 1}") }
        val library = List(120) { index -> song("${index + 1}") }
        val queue = TaggedQueue(album, album.map { "album-playlist" }, currentIndex = 1)
        val playing = queue.playing
        val musicRepository = mockk<MusicRepository>()
        coEvery {
            musicRepository.getSongIdsSorted(
                com.pixel.player.data.model.SortOption.SongDefaultOrder,
                com.pixel.player.data.model.StorageFilter.ALL
            )
        } returns library.map { it.id.toLong() }
        coEvery { musicRepository.getSongsByIdsOnce(any()) } answers {
            val requested = firstArg<Collection<String>>().toSet()
            library.filter { it.id in requested }
        }
        val queueStateHolder = QueueStateHolder(musicRepository, mockk(relaxed = true))
        every { appContext.getString(any()) } returns "All songs"

        withPlaylistTagsIn(queue.tags) {
            every { userPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.WHOLE_LIBRARY)
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            var queueName: String? = null
            var shuffled = album

            holder.toggleShuffle(album, updateQueueNameCallback = { queueName = it }) { shuffled = it }
            holder.stablePlayerState.first { it.isShuffleEnabled && !it.isShuffleTransitionInProgress }

            assertEquals("All songs", queueName)
            assertEquals(album[1], shuffled.first())
            assertEquals(library.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
            assertEquals(shuffled.map { it.id }, queue.items.map { it.mediaId })
            assertSame(playing, queue.items[0])
            // Library songs left the album behind, so none carries its playlist tag.
            assertEquals(listOf("album-playlist"), queue.entries().mapNotNull { it.second })

            val restored = holder.toggleShuffleAndWait(shuffled)

            assertEquals(library, restored)
            assertEquals(library.map { it.id }, queue.items.map { it.mediaId })
            assertSame(playing, queue.items[1])
        }
    }

    @Test
    fun `turning shuffle on moves the playing song to the front without restarting it`() = runTest {
        val songs = playlistOf(10)
        val queue = TaggedQueue(songs, songs.map { null }, currentIndex = 4)
        val playing = queue.playing

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller)

            val shuffled = holder.toggleShuffleAndWait(songs)

            assertEquals(songs[4], shuffled.first())
            assertEquals(songs.toSet(), shuffled.toSet())
            assertSame(playing, queue.items[0])
            assertEquals(shuffled.map { it.id }, queue.items.map { it.mediaId })
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `a song starting while the shuffled order is built leaves the queue and its order alone`() = runTest {
        val songs = playlistOf(120)
        val queue = TaggedQueue(songs, songs.map { null }, currentIndex = 40)
        val entriesBefore = queue.entries()
        val queueStateHolder = mockk<QueueStateHolder>(relaxed = true)
        // The rules load after the toggle has read the queue, right before it is shuffled.
        coEvery { queueStateHolder.shuffleRules() } answers {
            assertEquals(entriesBefore, queue.entries())
            queue.playOn(41)
            com.pixel.player.data.shuffle.ShuffleRules.NONE
        }

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)

            holder.toggleShuffleWithoutEffect(songs)

            assertEquals(entriesBefore, queue.entries())
            assertEquals(false, holder.stablePlayerState.value.isShuffleEnabled)
            verify(exactly = 0) { queueStateHolder.setOriginalQueueOrder(any(), any()) }
        }
    }

    @Test
    fun `turning shuffle on leaves a queue alone whose playing song the app does not know yet`() = runTest {
        val newQueue = List(100) { song("new-$it") }
        val queue = TaggedQueue(newQueue, newQueue.map { null }, currentIndex = 3)
        val entriesBefore = queue.entries()
        val staleSongs = playlistOf(100)

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller)

            holder.toggleShuffleWithoutEffect(staleSongs)

            assertEquals(entriesBefore, queue.entries())
            assertEquals(false, holder.stablePlayerState.value.isShuffleEnabled)
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `turning shuffle off keeps the player's song playing at its original place`() = runTest {
        val original = playlistOf(120)
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)).apply { setOriginalQueueOrder(original, null) }
        val shuffled = original.reversed()
        val queue = TaggedQueue(shuffled, shuffled.map { null }, currentIndex = 1)
        val playing = queue.playing

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            holder.toggleShuffleAndWait(shuffled)

            assertEquals(original.map { it.id }, queue.items.map { it.mediaId })
            assertSame(playing, queue.items[118])
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `songs added before or during shuffle stay and removed ones stay removed`() = runTest {
        for (size in listOf(10, 100)) {
            val album = playlistOf(size)
            val addedBefore = song("added-before")
            val addedDuring = song("added-during")
            val queued = album + addedBefore
            val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
            // Saved when the album started, before anything was added.
            queueStateHolder.setOriginalQueueOrder(album, album.map { "album" })
            // The album's last song plays; without the added ones nothing would follow it.
            val queue = TaggedQueue(queued, album.map { "album" } + null, currentIndex = size - 1)
            val playing = queue.playing

            withPlaylistTagsIn(queue.tags) {
                val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
                val shuffled = holder.toggleShuffleAndWait(queued)
                assertEquals(size + 1, queue.items.size)

                queue.items.removeAll { it.mediaId == album[2].id }
                queue.items.add(1, MediaItem.Builder().setMediaId(addedDuring.id).build())
                val edited = shuffled.toMutableList().apply {
                    remove(album[2])
                    add(1, addedDuring)
                }
                val restored = holder.toggleShuffleAndWait(edited)

                val expected = album - album[2] + addedBefore + addedDuring
                assertEquals(expected.map { it.id }, restored.map { it.id })
                assertEquals(
                    expected.map { it.id to if (it in album) "album" else null },
                    queue.entries()
                )
                assertSame(playing, queue.items[size - 2])
                verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
            }
        }
    }

    @Test
    fun `shuffling again on repeat keeps the order from before shuffle was turned on`() = runTest {
        val album = playlistOf(100)
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        val queue = TaggedQueue(album, album.map { null }, currentIndex = 0)

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            var shuffled = holder.toggleShuffleAndWait(album)

            holder.reshuffleForRepeat(shuffled) { shuffled = it }
            holder.stablePlayerState.first { it.isShuffleTransitionInProgress }
            holder.stablePlayerState.first { !it.isShuffleTransitionInProgress }

            assertEquals(album, holder.toggleShuffleAndWait(shuffled))
        }
    }

    @Test
    fun `songs queued by hand stay next and in order while shuffle goes on and off`() = runTest {
        val album = playlistOf(12)
        // Queued behind the fourth song; the second of them is also on the album, further down.
        val added = listOf(song("added"), album[9])
        val songs = album.take(4) + added + album.drop(4)
        val queue = TaggedQueue(songs, songs.map { null }, currentIndex = 3)
        val before = queue.items.toList()
        val marks = HandQueueMarks()
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        listOf(4, 5).forEach { marks.mark(queue.items[it]) }

        withPlaylistTagsIn(queue.tags) {
            marks.stub()
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)

            val shuffled = holder.toggleShuffleAndWait(songs)

            assertEquals(before.subList(3, 6), queue.items.take(3))
            assertEquals(songs.map { it.id }.sorted(), queue.items.map { it.mediaId }.sorted())
            assertEquals(shuffled.map { it.id }, queue.items.map { it.mediaId })

            // Shuffle goes off while the first of them plays.
            queue.playOn(1)
            val restored = holder.toggleShuffleAndWait(shuffled)

            assertEquals(songs.map { it.id }, queue.items.map { it.mediaId })
            assertEquals(songs.map { it.id }, restored.map { it.id })
            assertSame(before[4], queue.items[4])
            assertSame(before[5], queue.items[5])
        }
    }

    @Test
    fun `a song queued by hand during shuffle plays next after shuffle goes off`() = runTest {
        val album = playlistOf(12)
        val queue = TaggedQueue(album, album.map { null }, currentIndex = 6)
        val marks = HandQueueMarks()
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))

        withPlaylistTagsIn(queue.tags) {
            marks.stub()
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            val shuffled = holder.toggleShuffleAndWait(album)
            val added = song("added")
            queue.items.add(1, marks.mark(MediaItem.Builder().setMediaId(added.id).build()))

            holder.toggleShuffleAndWait(shuffled.take(1) + added + shuffled.drop(1))

            assertEquals(
                (album.take(7) + added + album.drop(7)).map { it.id },
                queue.items.map { it.mediaId }
            )
        }
    }

    @Test
    fun `a repeated queue mixes the songs queued by hand in its last pass, not those queued since`() = runTest {
        val songs = playlistOf(12)
        val queue = TaggedQueue(songs, songs.map { null }, currentIndex = 0)
        val marks = HandQueueMarks()
        marks.mark(queue.items[1], atMs = 900L)
        val since = marks.mark(queue.items[2], atMs = 1_000L)

        withPlaylistTagsIn(queue.tags) {
            marks.stub()
            val holder = holderFor(
                queue.controller,
                queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
            )
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            holder.reshuffleForRepeat(songs, passStartedAtMs = 1_000L) {}
            holder.stablePlayerState.first { it.isShuffleTransitionInProgress }
            holder.stablePlayerState.first { !it.isShuffleTransitionInProgress }

            assertSame(since, queue.items[1])
            assertEquals(listOf(since), queue.items.filter(marks::isMarked))
            assertEquals(songs.map { it.id }.sorted(), queue.items.map { it.mediaId }.sorted())
        }
    }

    @Test
    fun `a song queued by hand in the last pass loses its mark although the new order is the same`() = runTest {
        // With two songs the playing one leads, so the order cannot change.
        val songs = playlistOf(2)
        val queue = TaggedQueue(songs, songs.map { null }, currentIndex = 0)
        val playing = queue.playing
        val marks = HandQueueMarks()
        marks.mark(queue.items[1], atMs = 900L)

        withPlaylistTagsIn(queue.tags) {
            marks.stub()
            val holder = holderFor(
                queue.controller,
                queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
            )
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            holder.reshuffleForRepeat(songs, passStartedAtMs = 1_000L) {}
            holder.stablePlayerState.first { it.isShuffleTransitionInProgress }
            holder.stablePlayerState.first { !it.isShuffleTransitionInProgress }

            assertEquals(songs.map { it.id }, queue.items.map { it.mediaId })
            assertSame(playing, queue.items[0])
            assertEquals(emptyList<MediaItem>(), queue.items.filter(marks::isMarked))
            assertEquals(1, queue.controller.insertionIndexFor(QueuePlacement.AFTER_ADDED))
        }
    }

    @Test
    fun `whole library shuffle plays the songs queued by hand before the library`() = runTest {
        val album = List(3) { index -> song("${index + 1}") }
        val library = List(20) { index -> song("${index + 1}") }
        val queue = TaggedQueue(album, album.map { null }, currentIndex = 0)
        val marks = HandQueueMarks()
        val added = marks.mark(queue.items[1])
        val musicRepository = mockk<MusicRepository>()
        coEvery { musicRepository.getSongIdsSorted(any(), any()) } returns library.map { it.id.toLong() }
        coEvery { musicRepository.getSongsByIdsOnce(any()) } answers {
            val requested = firstArg<Collection<String>>().toSet()
            library.filter { it.id in requested }
        }
        every { appContext.getString(any()) } returns "All songs"

        withPlaylistTagsIn(queue.tags) {
            marks.stub()
            every { userPreferencesRepository.shuffleModeFlow } returns flowOf(ShuffleMode.WHOLE_LIBRARY)
            val holder = holderFor(
                queue.controller,
                queueStateHolder = QueueStateHolder(musicRepository, mockk(relaxed = true))
            )

            val shuffled = holder.toggleShuffleAndWait(album)

            assertSame(added, queue.items[1])
            assertEquals(library.size + 1, queue.items.size)
            assertEquals(shuffled.map { it.id }, queue.items.map { it.mediaId })

            holder.toggleShuffleAndWait(shuffled)

            assertEquals(listOf("1", "2") + library.drop(1).map { it.id }, queue.items.map { it.mediaId })
            assertSame(added, queue.items[1])
        }
    }

    @Test
    fun `turning shuffle off after a cold start puts each copy's tag back at its own place`() = runTest {
        // A restored queue: the playlist plays at song-2 and song-50 was added again through
        // Play next. Nothing set an original order, so turning shuffle on takes it from the player.
        val playlistSongs = playlistOf(81)
        val songs = playlistSongs.take(3) + playlistSongs[50] + playlistSongs.drop(3)
        val playlistIds = songs.indices.map { index -> if (index == 3) null else "playlist" }
        val queue = TaggedQueue(songs, playlistIds, currentIndex = 2)
        val originalEntries = queue.entries()
        val playing = queue.playing

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)))

            val shuffled = holder.toggleShuffleAndWait(songs)
            assertSame(playing, queue.items[0])
            holder.toggleShuffleAndWait(shuffled)

            assertEquals(originalEntries, queue.entries())
            // The playing entry is moved, never rebuilt or seeked, so it plays on undisturbed.
            assertSame(playing, queue.items[2])
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
            verify(exactly = 0) { queue.controller.seekTo(any(), any()) }
        }
    }

    @Test
    fun `turning shuffle off leaves the queue alone when another song started meanwhile`() = runTest {
        val original = playlistOf(81)
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)).apply { setOriginalQueueOrder(original, null) }
        val shuffled = original.reversed()
        val queue = TaggedQueue(shuffled, shuffled.map { null }, currentIndex = 0)
        val entriesBefore = queue.entries()

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }
            // By the time the toggle edits the queue it read, the next entry plays.
            queue.onEntryRead = { queue.playOn(1) }

            holder.toggleShuffleWithoutEffect(shuffled)

            assertEquals(entriesBefore, queue.entries())
            assertEquals(true, holder.stablePlayerState.value.isShuffleEnabled)
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `turning shuffle off while the playlist copy of a song plays puts it back at its own place`() = runTest {
        val playlistSongs = playlistOf(81)
        val duplicated = playlistSongs[50]
        // The copy added through Play next sits at 3, the playlist's own copy at 51.
        val original = playlistSongs.take(3) + duplicated + playlistSongs.drop(3)
        val originalIds = original.indices.map { index -> if (index == 3) null else "playlist" }
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)).apply { setOriginalQueueOrder(original, originalIds) }
        // Shuffled around the playing entry, the playlist's copy, which shuffle keeps in place.
        val shuffledOrder = (original.indices - 51).reversed().toMutableList().apply { add(51, 51) }
        val shuffled = shuffledOrder.map { original[it] }
        val queue = TaggedQueue(shuffled, shuffledOrder.map { originalIds[it] }, currentIndex = 51)
        val playing = queue.playing

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            holder.toggleShuffleAndWait(shuffled)

            assertEquals(original.map { it.id }.zip(originalIds), queue.entries())
            assertSame(playing, queue.items[51])
        }
    }

    @Test
    fun `turning shuffle off on a short queue moves each copy back to its own place`() = runTest {
        val playlistSongs = playlistOf(10)
        val duplicated = playlistSongs[6]
        // The copy added through Play next sits at 3, the playlist's own copy at 7.
        val original = playlistSongs.take(3) + duplicated + playlistSongs.drop(3)
        val originalIds = original.indices.map { index -> if (index == 3) null else "playlist" }
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true)).apply { setOriginalQueueOrder(original, originalIds) }
        // Reversed, so the playlist's copy comes before the hand-added one.
        val shuffledOrder = original.indices.reversed()
        val shuffled = shuffledOrder.map { original[it] }
        val queue = TaggedQueue(shuffled, shuffledOrder.map { originalIds[it] }, currentIndex = 0)

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            holder.toggleShuffleAndWait(shuffled)

            assertEquals(original.map { it.id }.zip(originalIds), queue.entries())
            verify(exactly = 0) { queue.controller.setMediaItems(any(), any(), any()) }
        }
    }

    @Test
    fun `turning shuffle off after a restart keeps the songs of the queue and goes by the saved order`() = runTest {
        val album = playlistOf(100)
        // All that is left of the original order is what was saved with the queue.
        val savedOrder = album.map { Song.emptySong().copy(id = it.id) }
        val queueStateHolder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
            .apply { setOriginalQueueOrder(savedOrder, null) }
        val shuffled = album.reversed()
        val queue = TaggedQueue(shuffled, shuffled.map { null }, currentIndex = 0)

        withPlaylistTagsIn(queue.tags) {
            val holder = holderFor(queue.controller, queueStateHolder = queueStateHolder)
            holder.updateStablePlayerState { it.copy(isShuffleEnabled = true) }

            assertEquals(album, holder.toggleShuffleAndWait(shuffled))
        }
    }

    @Test
    fun `seeking to zero while idle clears cold start snapshot and reapplies seek on ready`() = runTest {
        coEvery { userPreferencesRepository.getPlaybackQueueSnapshotOnce() } returns snapshot(
            mediaId = "restored-song",
            positionMs = 48_000L
        )
        val mediaItem = MediaItem.Builder().setMediaId("restored-song").build()
        val controller = mockk<MediaController>(relaxed = true)
        every { controller.isConnected } returns true
        every { controller.currentMediaItem } returns mediaItem
        every { controller.currentMediaItemIndex } returns 2
        every { controller.mediaItemCount } returns 80
        every { controller.playbackState } returns Player.STATE_IDLE
        every { controller.isPlaying } returns false
        every { controller.currentPosition } returns 48_000L

        val holder = createHolder()
        holder.setMediaController(controller)
        holder.initialize(this)
        advanceUntilIdle()

        holder.ensureCurrentPlaybackOccurrence("restored-song")
        holder.syncCurrentPositionFromPlayer("restored-song", 0L)
        assertEquals(48_000L, holder.currentPosition.value)

        // User drags seek bar to 0:00 while player is still STATE_IDLE.
        holder.seekTo(0L)
        assertEquals(0L, holder.currentPosition.value)
        verify { controller.seekTo(2, 0L) }

        // Even if the platform MediaController ignored the idle seek and reports 48_000L on READY,
        // consuming the pending idle seek forces playback back to 0:00.
        val applied = holder.consumePendingIdleSeekIfNeeded(controller)
        assertEquals(true, applied)
        verify { controller.seekTo(0L) }
        assertEquals(0L, holder.currentPosition.value)
    }

    @Test
    fun `playPause pauses a song that is still loading`() = runTest {
        val controller = connectedController(playWhenReady = true, state = Player.STATE_BUFFERING)

        holderFor(controller).playPause()

        verify { controller.pause() }
        verify(exactly = 0) { controller.play() }
    }

    @Test
    fun `playPause plays again once the queue has ended`() = runTest {
        // The player still reports playWhenReady after the last song.
        val controller = connectedController(playWhenReady = true, state = Player.STATE_ENDED)

        holderFor(controller).playPause()

        verify { controller.play() }
        verify(exactly = 0) { controller.pause() }
    }

    @Test
    fun `playPause applies pending idle seek before prepare`() = runTest {
        val mediaItem = MediaItem.Builder().setMediaId("restored-song").build()
        val controller = mockk<MediaController>(relaxed = true)
        every { controller.isConnected } returns true
        every { controller.currentMediaItem } returns mediaItem
        every { controller.currentMediaItemIndex } returns 1
        every { controller.mediaItemCount } returns 60
        every { controller.playbackState } returns Player.STATE_IDLE
        every { controller.isPlaying } returns false

        val holder = createHolder()
        holder.setMediaController(controller)
        holder.initialize(this)
        holder.seekTo(0L)
        holder.playPause()

        verifyOrder {
            controller.seekTo(1, 0L)
            controller.prepare()
            controller.play()
        }
    }

    @Test
    fun `ensureProgressUpdatesRunning restarts updates after stop`() = runTest {
        val mediaItem = MediaItem.Builder().setMediaId("song-1").build()
        val controller = mockk<MediaController>(relaxed = true)
        every { controller.isConnected } returns true
        every { controller.isPlaying } returns true
        every { controller.playWhenReady } returns true
        every { controller.playbackState } returns Player.STATE_READY
        every { controller.mediaItemCount } returns 1
        every { controller.currentMediaItem } returns mediaItem
        every { controller.duration } returns 180_000L
        var positionMs = 21_000L
        every { controller.currentPosition } answers { positionMs }

        val holder = createHolder()
        holder.setMediaController(controller)
        holder.initialize(this)
        holder.stopProgressUpdates()

        val collectorJob = launch { holder.currentPosition.collect { } }
        runCurrent()

        positionMs = 34_000L
        holder.ensureProgressUpdatesRunning()
        runCurrent()
        assertEquals(34_000L, holder.currentPosition.value)

        positionMs = 35_000L
        advanceTimeBy(1_100L)
        runCurrent()
        assertEquals(35_000L, holder.currentPosition.value)

        collectorJob.cancel()
        holder.stopProgressUpdates()
    }
}
