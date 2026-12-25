package com.pixel.player.data.stream

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudAccountCleanupTest {

    private val removedAccount = "0123456789abcdef"
    private val otherAccount = "fedcba9876543210"
    private val removedSong = NavidromeSongUri.build(removedAccount, "s1")
    private val otherSong = NavidromeSongUri.build(otherAccount, "s1")
    private val legacySong = "navidrome://s1"
    private val jellyfinSong = "jellyfin://s1"
    private val localSong = "content://media/external/audio/media/1"
    private val allSongs = listOf(removedSong, otherSong, legacySong, jellyfinSong, localSong)

    private val fullQueue = PlaybackQueueSnapshot(
        items = allSongs.map { PlaybackQueueItemSnapshot(mediaId = it, uri = it) }
    )
    private var savedQueue: PlaybackQueueSnapshot? = fullQueue
    private var downloads = allSongs

    private val preferences = mockk<UserPreferencesRepository> {
        coEvery { updatePlaybackQueueSnapshot(any()) } coAnswers {
            val transform = firstArg<(PlaybackQueueSnapshot) -> PlaybackQueueSnapshot?>()
            savedQueue = savedQueue?.let(transform)
        }
    }
    private val offline = mockk<CloudOfflineRepository> {
        coEvery { removeAll(any()) } coAnswers {
            val matches = firstArg<(String) -> Boolean>()
            downloads = downloads.filterNot(matches)
        }
    }
    private val cleanup = CloudAccountCleanup({ offline }, preferences)

    private val queuedUris: List<String> get() = savedQueue?.items.orEmpty().map { it.uri }

    @Test
    fun `removing an account clears its queue entries and downloads only`() = runTest {
        mapOf(
            CloudAccountRef.Navidrome(removedAccount, ownsLegacyUris = false) to listOf(removedSong),
            CloudAccountRef.Navidrome(removedAccount, ownsLegacyUris = true) to listOf(removedSong, legacySong),
            CloudAccountRef.Jellyfin to listOf(jellyfinSong)
        ).forEach { (account, removed) ->
            savedQueue = fullQueue
            downloads = allSongs

            cleanup.onAccountRemoved(account)

            assertThat(queuedUris).isEqualTo(allSongs - removed.toSet())
            assertThat(downloads).isEqualTo(allSongs - removed.toSet())
        }
    }

    @Test
    fun `a saved queue that cannot be written fails the removal but not the downloads' part of it`() = runTest {
        coEvery { preferences.updatePlaybackQueueSnapshot(any()) } throws IOException("disk full")

        val failure = runCatching { cleanup.onAccountRemoved(CloudAccountRef.Jellyfin) }.exceptionOrNull()

        assertThat(failure).isInstanceOf(IOException::class.java)
        assertThat(downloads).doesNotContain(jellyfinSong)
    }

    @Test
    fun `the removal is not finished before the playing queue is clean`() = runTest {
        val queueIsClean = CompletableDeferred<Unit>()
        cleanup.playingQueueCleaner = { queueIsClean.await() }

        val removal = launch { cleanup.onAccountRemoved(CloudAccountRef.Jellyfin) }
        runCurrent()
        assertThat(removal.isCompleted).isFalse()

        queueIsClean.complete(Unit)
        removal.join()
        assertThat(downloads).doesNotContain(jellyfinSong)
    }

    @Test
    fun `a playback service that starts during the removal is cleaned too`() = runTest {
        val playing = mutableListOf<String>()
        coEvery { preferences.updatePlaybackQueueSnapshot(any()) } coAnswers {
            // The service restores the saved queue just before the removal rewrites it.
            playing += allSongs
            cleanup.playingQueueCleaner = { account -> playing.removeAll(account::owns) }
        }

        cleanup.onAccountRemoved(CloudAccountRef.Jellyfin)

        assertThat(playing).containsExactly(removedSong, otherSong, legacySong, localSong)
    }
}
