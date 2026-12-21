package com.lostf1sh.pixelplayeross.data.navidrome

import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.favorites.mapBackedPrefs
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromePlaybackClock
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromePlaybackReporter
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.NavidromePlayQueueSync
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.presentation.navidrome.favorites.NavidromeFavoriteLinkViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class NavidromeAccountsLoaderTest {

    @TempDir
    lateinit var tempDir: File

    private val accounts = mockk<NavidromeAccounts> {
        every { repositories } returns MutableStateFlow(emptyList())
        every { enabledRepositories } returns MutableStateFlow(emptyList())
        every { hasEnabledAccountFlow } returns MutableStateFlow(true)
        every { forSong(any()) } returns null
        every { legacyAccountId } returns ACCOUNT
    }

    private fun noAccountSaved(): NavidromeAccountPresence =
        NavidromeAccountPresence { File(tempDir, "has_accounts") }.apply { update(false) }

    @Test
    fun `nothing created with the service or the first frame opens the accounts on its own thread`() {
        val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + io)
        val openedOn = CopyOnWriteArrayList<Thread>()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val loader = accountsLoader(scope) {
                openedOn.add(Thread.currentThread())
                accounts
            }
            val preferences = mockk<UserPreferencesRepository> {
                every { navidromeSyncPlayQueueFlow } returns flowOf(false)
            }

            NavidromePlaybackReporter(loader, mockk(relaxed = true), NavidromePlaybackClock(), scope)
                .onTrackChanged(NavidromeSongRef(null, "s1"), 60_000L, 0L, isPlaying = true, playbackRate = 1f)
            NavidromePlayQueueSync(loader, mockk(), preferences, scope)
            val viewModel = NavidromeFavoriteLinkViewModel(loader)
            runBlocking {
                loader.await()
                // Its background work resumes on Main, which is reset below.
                viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            }

            assertThat(openedOn).hasSize(1)
            assertThat(openedOn.single()).isNotSameInstanceAs(Thread.currentThread())
        } finally {
            scope.cancel()
            io.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `without a saved account the store stays closed until the first one is added`() = runTest {
        val presence = noAccountSaved()
        var opened = 0
        val loader = accountsLoader(backgroundScope, presence) {
            opened++
            accounts
        }
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { loader.observe(false) { it.hasEnabledAccountFlow }.collect { seen += it } }
        runCurrent()
        assertThat(opened).isEqualTo(0)
        assertThat(seen).containsExactly(false)

        NavidromeAccountStore(mapBackedPrefs(mutableMapOf()), onHasAccounts = presence::update).upsert(
            NavidromeAccountRecord(
                credentials = NavidromeCredentials("https://music.example", "alice", "secret"),
                authMethod = NavidromeAuthMethod.TOKEN,
                capabilities = null
            )
        )
        runCurrent()

        assertThat(opened).isEqualTo(1)
        assertThat(seen).containsExactly(false, true).inOrder()
    }

    @Test
    fun `a legacy cover read waits for the accounts, but never on the main thread or without an account`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var opened = 0
        val open = {
            opened++
            accounts
        }
        try {
            val withoutAccount = accountsLoader(scope, noAccountSaved(), open)
            assertThat(withoutAccount.legacyAccountIdForArtwork(isMainThread = false)).isNull()

            val loader = accountsLoader(scope, open = open)
            assertThat(loader.legacyAccountIdForArtwork(isMainThread = true)).isNull()
            assertThat(opened).isEqualTo(0)

            assertThat(loader.legacyAccountIdForArtwork(isMainThread = false)).isEqualTo(ACCOUNT)
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
