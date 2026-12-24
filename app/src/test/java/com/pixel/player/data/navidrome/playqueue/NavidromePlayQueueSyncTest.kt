package com.pixel.player.data.navidrome.playqueue

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeSongRef
import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.network.navidrome.SubsonicPlayQueue
import com.pixel.player.data.service.player.QueueTimeline
import com.pixel.player.presentation.viewmodel.resolvePlaybackStartIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class NavidromePlayQueueSyncTest {

    private val saved = mutableListOf<PlayQueueSnapshot>()
    private var current: PlayQueueSnapshot? = PlayQueueSnapshot(listOf("a", "b"), 0, 0L, ACCOUNT)
    private var saveSucceeds = true
    private var accountsOpen = CompletableDeferred(Unit)

    private fun TestScope.scheduler() = PlayQueueSaveScheduler(
        scope = backgroundScope,
        saveScope = backgroundScope,
        debounceMs = 3_000L,
        periodMs = 30_000L,
        capture = {
            current?.let { queue ->
                captured(queue.songIds.map { serverItem(it) }, queue.currentIndex, queue.positionMs)
            }
        },
        resolve = { captured ->
            accountsOpen.await()
            captured.toSnapshot { it.accountId }
        },
        save = { snapshot ->
            saved += snapshot
            saveSucceeds
        }
    )

    /** A scheduler past its first playback, paused, with nothing pending. */
    private fun TestScope.pausedScheduler() = scheduler().apply {
        onPlayingChanged(true)
        onPlayingChanged(false)
        saveNow()
        runCurrent()
        saved.clear()
        current = current!!.copy(positionMs = 10_000L)
    }

    @Test
    fun `nothing is saved before playback starts`() = runTest {
        val scheduler = scheduler()

        scheduler.requestSave()
        scheduler.saveNow()
        advanceTimeBy(100_000L)

        assertThat(saved).isEmpty()
    }

    @Test
    fun `bursts of changes are saved once with the latest queue`() = runTest {
        val scheduler = pausedScheduler()

        scheduler.requestSave()
        advanceTimeBy(1_000L)
        current = PlayQueueSnapshot(listOf("a", "b"), 1, 10_000L)
        scheduler.requestSave()
        advanceTimeBy(2_999L)
        runCurrent()
        assertThat(saved).isEmpty()

        advanceTimeBy(2L)
        runCurrent()
        assertThat(saved).containsExactly(PlayQueueSnapshot(listOf("a", "b"), 1, 10_000L, ACCOUNT))
    }

    @Test
    fun `the queue of a service that stops while the accounts are opening is saved once they are`() = runTest {
        accountsOpen = CompletableDeferred()
        val scheduler = scheduler()
        scheduler.onPlayingChanged(true)

        scheduler.saveNow()
        scheduler.cancel()
        current = null
        runCurrent()
        assertThat(saved).isEmpty()

        accountsOpen.complete(Unit)
        runCurrent()
        assertThat(saved).containsExactly(PlayQueueSnapshot(listOf("a", "b"), 0, 0L, ACCOUNT))
    }

    @Test
    fun `a queue is saved to the one account all its songs belong to`() {
        val legacy = mediaItem("navidrome_a")
        val accountOf = { ref: NavidromeSongRef -> ref.resolveAccountId(legacyAccountId = ACCOUNT) }

        // A song of the single-server version belongs to the migrated account.
        assertThat(captured(listOf(legacy, serverItem("b")), 1, 5L).toSnapshot(accountOf))
            .isEqualTo(PlayQueueSnapshot(listOf("a", "b"), 1, 5L, ACCOUNT))
        assertThat(
            captured(listOf(legacy, serverItem("b", OTHER_ACCOUNT)), 1, 5L).toSnapshot(accountOf)
        ).isNull()
        assertThat(captured(listOf(legacy), 0, 0L).toSnapshot { it.accountId }).isNull()
    }

    @Test
    fun `a queue with a song from elsewhere is not saved to any account`() {
        val queue = captured(listOf(serverItem("a"), mediaItem("42")), 0, 0L)

        assertThat(queue.toSnapshot { it.accountId }).isNull()
    }

    @Test
    fun `an unchanged queue is not sent again but a failed save is`() = runTest {
        val scheduler = pausedScheduler()
        saveSucceeds = false

        scheduler.saveNow()
        runCurrent()
        saveSucceeds = true
        scheduler.saveNow()
        runCurrent()
        current = current!!.copy(positionMs = 11_500L)
        scheduler.saveNow()
        runCurrent()

        assertThat(saved).hasSize(2)
    }

    @Test
    fun `while playing the position is saved every period, and pausing stops it`() = runTest {
        val scheduler = scheduler()

        scheduler.onPlayingChanged(true)
        advanceTimeBy(3_001L)
        assertThat(saved).hasSize(1)

        current = current!!.copy(positionMs = 30_000L)
        advanceTimeBy(30_000L)
        assertThat(saved).hasSize(2)

        current = current!!.copy(positionMs = 31_000L)
        scheduler.onPlayingChanged(false)
        current = current!!.copy(positionMs = 45_000L)
        advanceTimeBy(120_000L)
        // Only the pause itself is saved after that.
        assertThat(saved.map { it.positionMs }).containsExactly(0L, 30_000L, 45_000L).inOrder()
    }

    @Test
    fun `a queue that isn't all server songs is never saved`() = runTest {
        current = null
        val scheduler = scheduler()

        scheduler.onPlayingChanged(true)
        advanceTimeBy(100_000L)

        assertThat(saved).isEmpty()
    }

    @Test
    fun `long queues are cut to a window around the current song`() {
        val ids = (0 until 2_000).map { "s$it" }

        val snapshot = playQueueSnapshot(ids, currentIndex = 1_500, positionMs = 42L, maxItems = 1_000)!!

        assertThat(snapshot.songIds).hasSize(1_000)
        assertThat(snapshot.songIds[snapshot.currentIndex]).isEqualTo("s1500")
        assertThat(snapshot.songIds.first()).isEqualTo("s1000")
        assertThat(playQueueSnapshot(ids, 1_990, 0L, maxItems = 1_000)!!.songIds.last()).isEqualTo("s1999")
        assertThat(playQueueSnapshot(emptyList(), 0, 0L)).isNull()
    }

    @Test
    fun `a loaded queue prefers library songs and resumes at the saved entry`() {
        val librarySong = Song.emptySong().copy(id = "-42", title = "From library")
        val queue = SubsonicPlayQueue(
            songs = listOf(serverSong("a"), serverSong("b"), serverSong("c")),
            currentId = "b",
            currentIndex = 1,
            positionMs = 61_000L
        )

        val loaded = mapServerPlayQueue(queue, mapOf("b" to librarySong), ACCOUNT)!!

        assertThat(loaded.songs.map { it.id })
            .containsExactly("navidrome_$ACCOUNT:a", "-42", "navidrome_$ACCOUNT:c")
            .inOrder()
        // Server songs without a library copy play from the queue's own account.
        assertThat(loaded.songs.first().contentUriString).isEqualTo("navidrome://$ACCOUNT/a")
        assertThat(loaded.startIndex).isEqualTo(1)
        assertThat(loaded.positionMs).isEqualTo(61_000L)
    }

    @Test
    fun `a queue without a known current entry starts at the top`() {
        val queue = SubsonicPlayQueue(songs = listOf(serverSong("a")), currentIndex = 5, positionMs = 9_000L)

        val loaded = mapServerPlayQueue(queue, emptyMap(), ACCOUNT)!!

        assertThat(loaded.startIndex).isEqualTo(0)
        assertThat(loaded.positionMs).isEqualTo(0L)
        assertThat(mapServerPlayQueue(SubsonicPlayQueue(songs = emptyList()), emptyMap(), ACCOUNT)).isNull()
    }

    @Test
    fun `resolvePlaybackStartIndex preserves explicit index when the queue repeats songs`() {
        val songA = Song.emptySong().copy(id = "navidrome_a", title = "A")
        val songB = Song.emptySong().copy(id = "navidrome_b", title = "B")
        val songC = Song.emptySong().copy(id = "navidrome_c", title = "C")
        val queue = listOf(songA, songB, songA, songC)

        assertThat(resolvePlaybackStartIndex(queue, startSongId = "navidrome_a", explicitStartIndex = 2))
            .isEqualTo(2)
        // Without an explicit index, falls back to the first matching song.
        assertThat(resolvePlaybackStartIndex(queue, startSongId = "navidrome_a"))
            .isEqualTo(0)
        // Out-of-bounds or mismatched index safely falls back to the first matching song.
        assertThat(resolvePlaybackStartIndex(queue, startSongId = "navidrome_a", explicitStartIndex = 1))
            .isEqualTo(0)
    }

    private fun captured(items: List<MediaItem>, currentIndex: Int, positionMs: Long) = CapturedPlayQueue(
        QueueTimeline(items, ShuffleOrder.UnshuffledShuffleOrder(items.size)), currentIndex, positionMs
    )

    private fun serverItem(songId: String, accountId: String = ACCOUNT) = mediaItem("navidrome_$accountId:$songId")

    private fun mediaItem(mediaId: String): MediaItem = MediaItem.Builder().setMediaId(mediaId).build()

    private fun serverSong(id: String) = NavidromeSong(id = id, title = id, artist = "Artist", album = "Album", duration = 180_000L)

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
        const val OTHER_ACCOUNT = "fedcba9876543210"
    }
}
