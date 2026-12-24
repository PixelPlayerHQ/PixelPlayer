package com.pixel.player.data.navidrome

import android.os.Looper
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import dagger.Lazy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opens [NavidromeAccounts] off the main thread.
 *
 * Creating them reads the encrypted [NavidromeAccountStore] through the Android Keystore, which
 * takes tens of milliseconds. Whatever is created while the app or its playback service starts
 * takes this class instead of [NavidromeAccounts], and waits with [await] or [observe].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class NavidromeAccountsLoader @Inject constructor(
    private val accounts: Lazy<NavidromeAccounts>,
    private val presence: NavidromeAccountPresence,
    private val dispatchers: DispatcherProvider,
    @AppScope private val appScope: CoroutineScope
) {
    /** Shared, so that everyone waiting suspends instead of each blocking a thread on the singleton's lock. */
    private val opening = appScope.async(dispatchers.io, CoroutineStart.LAZY) { accounts.get() }

    /** The accounts, opened in the background if they aren't yet. */
    suspend fun await(): NavidromeAccounts = opening.await()

    /** The accounts if they're already open; never waits. */
    fun openOrNull(): NavidromeAccounts? = if (opening.isCompleted) opening.getCompleted() else null

    /** The accounts, opened on the calling thread if they aren't yet. Not for code that runs at start-up. */
    fun get(): NavidromeAccounts = accounts.get()

    /**
     * What [select] reads from the accounts, or [none] while no account is saved, which leaves
     * the encrypted store closed. Switches over by itself when the first account is added.
     */
    fun <T> observe(none: T, select: (NavidromeAccounts) -> Flow<T>): Flow<T> =
        presence.mayHaveAccounts
            .flatMapLatest { mayHaveAccounts -> if (mayHaveAccounts) select(await()) else flowOf(none) }
            .flowOn(dispatchers.io)

    /** Tells which app playlists screens leave out; see [NavidromeAccounts.isSwitchedOffPlaylist]. */
    fun observeSwitchedOffPlaylists(): Flow<(appPlaylistId: String) -> Boolean> =
        observe<(String) -> Boolean>({ false }) { accounts ->
            accounts.enabledSummaries.map { accounts::isSwitchedOffPlaylist }
        }

    /** Begins to open the accounts in the background; the playback service calls this when it starts. */
    fun start() {
        RemoteArtworkCache.findLegacyNavidromePartition = {
            legacyAccountIdForArtwork(isMainThread = Looper.myLooper() == Looper.getMainLooper())
        }
        appScope.launch { preload() }
    }

    /**
     * Opens the accounts ahead of the screens that create them on the main thread. Without a saved
     * account only the account screens need them, so that waits until the app has started.
     */
    internal suspend fun preload() {
        val mayHaveAccounts = withContext(dispatchers.io) { presence.mayHaveAccountsNow() }
        if (!mayHaveAccounts) delay(NO_ACCOUNT_PRELOAD_DELAY_MS)
        await()
    }

    /**
     * The account of legacy cover URIs, for the artwork provider, whose reads can't suspend. The
     * binder thread waits for the accounts, but not for long: Bluetooth reads covers on its main
     * thread. Null on this app's main thread, and without a saved account.
     */
    internal fun legacyAccountIdForArtwork(isMainThread: Boolean): String? {
        if (isMainThread || !presence.mayHaveAccountsNow()) return null
        return runBlocking { withTimeoutOrNull(ARTWORK_WAIT_MS) { await().legacyAccountId } }
    }

    internal companion object {
        const val NO_ACCOUNT_PRELOAD_DELAY_MS = 3_000L
        private const val ARTWORK_WAIT_MS = 500L
    }
}
