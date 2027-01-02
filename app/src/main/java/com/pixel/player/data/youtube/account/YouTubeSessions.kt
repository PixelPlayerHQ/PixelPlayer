package com.pixel.player.data.youtube.account

import android.content.Context
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Who is signed in. Every change names the account it is meant for, so what a request of an
 * earlier account still brings along never reaches a later one, nor brings it back after a sign-out.
 *
 * Nothing is read or decrypted before the first use.
 */
@Singleton
class YouTubeSessions internal constructor(private val store: YouTubeAccountStore) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(EncryptedYouTubeAccountStore(context))

    private class State(val account: StoredYouTubeAccount?)

    /** Null until the store was read. Only changed while holding [mutex]. */
    private val state = MutableStateFlow<State?>(null)
    private val mutex = Mutex()

    /** Counts sign-ins and sign-outs. Guarded by [mutex]. */
    private var changes = 0

    internal val account: Flow<StoredYouTubeAccount?> = flow {
        current()
        emitAll(state.filterNotNull().map { it.account })
    }

    internal suspend fun current(): StoredYouTubeAccount? = (state.value ?: mutex.withLock { loaded() }).account

    /** What [signIn] has to be given. Fails at once if an account could not be stored. */
    internal suspend fun beginSignIn(): Int = mutex.withLock {
        withContext(Dispatchers.IO) { store.requireSafe() }
        changes
    }

    /** @param begun from [beginSignIn]; a sign-out since then wins */
    internal suspend fun signIn(account: StoredYouTubeAccount, begun: Int) = mutex.withLock {
        if (changes != begun) throw YouTubeException(YouTubeProblem.SIGNED_OUT, "Signed out while signing in")
        withContext(NonCancellable + Dispatchers.IO) {
            store.write(account)
            changes++
            state.value = State(account)
        }
    }

    /** Happens even if the caller is cancelled while it still waits for another change. */
    internal suspend fun signOut() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            changes++
            state.value = State(null)
            store.clear()
        }
    }

    /**
     * Keeps the cookies an answer to a request with [sent] came with. False if [id] is no longer
     * the account.
     */
    internal suspend fun keepCookies(
        id: String,
        sent: YouTubeLogin,
        setCookies: List<String>,
        nowMs: Long,
    ): Boolean = mutex.withLock {
        val account = loaded().account
        val login = account?.login
        if (account?.id != id || login == null) return@withLock false
        val cookies = login.cookies.merge(setCookies, nowMs, sent.cookies)
        if (cookies !== login.cookies) replace(account.with(login.withCookies(cookies)))
        true
    }

    /**
     * YouTube no longer accepts [refused], and its cookies are of no use any more. False if the
     * account has newer ones by now, or is another: then nothing is known about those.
     */
    internal suspend fun expire(refused: YouTubeLogin): Boolean = mutex.withLock {
        val account = loaded().account
        if (account == null || account.login !== refused) return@withLock false
        replace(account.with(login = null))
        true
    }

    /** For callers that hold [mutex]. */
    private suspend fun loaded(): State =
        state.value ?: State(withContext(Dispatchers.IO) { store.read() }).also { state.value = it }

    private suspend fun replace(account: StoredYouTubeAccount) = withContext(NonCancellable + Dispatchers.IO) {
        state.value = State(account)
        try {
            store.write(account)
        } catch (e: YouTubeException) {
            // Works until the app is closed; the next change is saved again.
            Timber.w("Could not save the YouTube account: %s", e.message)
        }
    }
}
