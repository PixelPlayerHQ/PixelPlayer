package com.pixel.player.data.jellyfin

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.http
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.items
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.playlist
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.signedIn
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.song
import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import com.pixel.player.data.stream.CloudAccountRef
import com.pixel.player.data.worker.JellyfinSyncWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class JellyfinSessionTest {

    @TempDir
    lateinit var directory: File

    private var signsInAs = "user-1"

    /** One song and one playlist holding it; signs everybody in as [signsInAs]. */
    private val server = FakeJellyfinServer { request ->
        when {
            request.url.encodedPath == "/Users/AuthenticateByName" -> signedIn("new-token", signsInAs)
            request.url.queryParameter("IncludeItemTypes") == "Audio" -> items(listOf(song("s1")))
            request.url.queryParameter("IncludeItemTypes") == "Playlist" -> items(listOf(playlist("p1")))
            request.url.encodedPath == "/Playlists/p1/Items" -> items(listOf(song("s1")))
            else -> items(emptyList())
        }
    }

    private val harness by lazy { JellyfinRepositoryHarness(directory, server) }

    private fun assertAccountKept() {
        assertThat(harness.librarySongIds()).containsExactly("s1")
        assertThat(harness.appPlaylists.keys).containsExactly("jellyfin_playlist:p1")
        coVerify(exactly = 0) { harness.musicDao.clearAllJellyfinSongs() }
        coVerify(exactly = 0) { harness.writeBack.onLoggedOut(any()) }
        coVerify(exactly = 0) { harness.cleanup.onAccountRemoved(any()) }
    }

    private fun assertAccountRemoved() {
        assertThat(harness.cachedSongs).isEmpty()
        assertThat(harness.playlists).isEmpty()
        assertThat(harness.appPlaylists).isEmpty()
        coVerify { harness.musicDao.clearAllJellyfinSongs() }
        coVerify { harness.writeBack.onLoggedOut("user-1") }
        coVerify { harness.cleanup.onAccountRemoved(CloudAccountRef.Jellyfin) }
        verify { harness.workManager.cancelUniqueWork(JellyfinSyncWorker.WORK_NAME_ALL) }
    }

    @Test
    fun `a refused token shows as an expired session, also after a restart`() = runBlocking {
        val repository = harness.repository()
        val answers = server.answer
        server.answer = { http(401) }

        val sync = repository.syncAllPlaylistsAndSongs()

        assertThat((sync.exceptionOrNull() as JellyfinHttpException).statusCode).isEqualTo(401)
        assertThat(repository.isLoggedIn).isTrue()
        assertThat(repository.sessionExpiredFlow.value).isTrue()
        val restarted = harness.repository()
        assertThat(restarted.sessionExpiredFlow.value).isTrue()

        // The server may take the token again, e.g. once a proxy in front of it is back.
        server.answer = answers
        restarted.checkSession()
        assertThat(restarted.sessionExpiredFlow.value).isFalse()
    }

    @Test
    fun `signing in again as the same user, also at a new address, keeps everything`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        harness.selectedLibraryIds.value = setOf("music")
        // An unlike the server doesn't know about yet.
        harness.prefs["favorite_sync_account"] = "https://jf.example|user-1"
        harness.prefs["pending_favorite_removes"] = setOf("s1")
        val answers = server.answer
        server.answer = { http(401) }
        repository.checkSession()
        assertThat(repository.sessionExpiredFlow.value).isTrue()
        server.answer = answers

        for (address in listOf("https://jf.example", "https://music.example")) {
            assertThat(repository.login(address, "alice", "pw").isSuccess).isTrue()

            assertAccountKept()
            assertThat(repository.serverUrl).isEqualTo(address)
            assertThat(repository.sessionExpiredFlow.value).isFalse()
            assertThat(repository.needsFirstSync).isFalse()
            assertThat(repository.getAuthorizationHeader()).contains("new-token")
            assertThat(harness.selectedLibraryIds.value).containsExactly("music")
            // The queues of unsent likes and playlist changes follow the account.
            assertThat(harness.prefs["favorite_sync_account"]).isEqualTo("$address|user-1")
            assertThat(harness.prefs["pending_favorite_removes"]).isEqualTo(setOf("s1"))
        }
        // Once for the saved sign-in.
        verify(exactly = 3) { harness.writeBack.onLoggedIn("user-1") }
    }

    @Test
    fun `another user replaces the account and its data`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        signsInAs = "user-2"
        // The song URIs name no account, so the old one must be gone before the new one exists.
        coEvery { harness.cleanup.onAccountRemoved(any()) } answers {
            assertThat(harness.prefs["user_id"]).isEqualTo("user-1")
        }
        // A playlist change that is still being sent must not go on in the new user's name.
        coEvery { harness.writeBack.awaitIdle() } answers {
            assertThat(repository.getAuthorizationHeader()).isNull()
        }

        assertThat(repository.login("https://jf.example", "bob", "pw").isSuccess).isTrue()

        assertAccountRemoved()
        coVerify(exactly = 1) { harness.writeBack.awaitIdle() }
        assertThat(repository.isLoggedIn).isTrue()
        assertThat(repository.username).isEqualTo("bob")
        assertThat(repository.needsFirstSync).isTrue()
    }

    @Test
    fun `a sign-in while the saved one can't be read replaces only another user's data`() = runBlocking {
        // The encrypted file didn't open: no account is known, only whose data is on the phone.
        val unread = JellyfinRepositoryHarness(directory, server, signedInAs = null)
        unread.prefs["data_owner"] = "user-1"

        assertThat(unread.repository().login("https://jf.example", "alice", "pw").isSuccess).isTrue()
        coVerify(exactly = 0) { unread.cleanup.onAccountRemoved(any()) }

        unread.prefs.clear()
        unread.prefs["data_owner"] = "user-1"
        signsInAs = "user-2"
        assertThat(unread.repository().login("https://jf.example", "bob", "pw").isSuccess).isTrue()
        coVerify(exactly = 1) { unread.cleanup.onAccountRemoved(CloudAccountRef.Jellyfin) }
        assertThat(unread.prefs["data_owner"]).isEqualTo("user-2")
    }

    @Test
    fun `a failed sign-in leaves the signed-in account as it was`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        server.answer = { http(401) }

        assertThat(repository.login("https://jf.example", "alice", "typo").isFailure).isTrue()
        assertThat(repository.login("http://203.0.113.7", "alice", "pw").isFailure).isTrue()

        assertAccountKept()
        assertThat(repository.isLoggedIn).isTrue()
        assertThat(repository.getAuthorizationHeader()).contains("old-token")
    }

    @Test
    fun `signing out while a sync waits for the server doesn't bring the account back`() = runBlocking {
        val repository = harness.repository()
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val answers = server.answer
        server.answer = { request ->
            if (request.url.queryParameter("IncludeItemTypes") == "Audio") {
                asked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            answers(request)
        }

        val sync = async(Dispatchers.IO) { repository.syncAllPlaylistsAndSongs() }
        assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue()
        repository.logout()
        release.countDown()

        assertThat(sync.await().exceptionOrNull()).isInstanceOf(JellyfinSessionEndedException::class.java)
        assertAccountRemoved()
        coVerify(exactly = 0) { harness.dao.replaceLibrarySongs(any()) }
        coVerify(exactly = 0) { harness.dao.insertPlaylist(any()) }
        assertThat(harness.prefs).isEmpty()
        assertThat(repository.syncState.value).isEqualTo(JellyfinSyncState())
    }

    @Test
    fun `signing out finishes although the screen that started it is gone`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        val screen = CoroutineScope(Dispatchers.IO)
        coEvery { harness.writeBack.onLoggedOut(any()) } answers { screen.cancel() }

        screen.launch(start = CoroutineStart.UNDISPATCHED) { repository.logout() }.join()

        assertAccountRemoved()
        assertThat(harness.prefs).isEmpty()
    }

    @Test
    fun `a removal cut short is finished after a restart`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        coEvery { harness.dao.clearAllSongs() } throws IllegalStateException("process is dying")
        repository.logout()
        assertThat(harness.cachedSongs).isNotEmpty()
        coEvery { harness.dao.clearAllSongs() } answers { harness.cachedSongs.clear() }

        val restarted = harness.repository()
        assertThat(restarted.isLoggedIn).isFalse()
        restarted.finishInterruptedRemoval()

        assertAccountRemoved()
        assertThat(harness.prefs).isEmpty()
    }
}
