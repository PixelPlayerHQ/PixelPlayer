package com.pixel.player.data.favorites

import android.content.SharedPreferences
import androidx.core.content.edit
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * How the first sync of an account combines the app's likes with the server's favourites, used
 * while no last-synced baseline exists. Later syncs are three-way against that baseline.
 */
enum class FavoriteFirstLinkMode {
    /** Union: app likes are pushed, server favourites are pulled; nothing is removed. */
    MERGE,

    /** The app takes the server's favourites: app likes of this server's songs it lacks are removed. */
    SERVER,

    /** The server takes the app's likes: server favourites the app lacks are removed from the server. */
    APP
}

data class FavoriteSyncDiff(
    val addLocally: Set<String>,
    val removeLocally: Set<String>,
    val addRemotely: Set<String>,
    val removeRemotely: Set<String>,
    val resultingFavorites: Set<String>
)

/**
 * Three-way favourite diff between the app ([localFavorites]), the server ([remoteFavorites]) and
 * the state both agreed on after the last sync ([baseline]). Every set holds server ids; ids
 * outside [knownIds] (songs not in the app's library) are never touched. [protectedPendingIds]
 * (queued or in-flight local toggles) keep their local state.
 *
 * Without a baseline the [firstLinkMode] decides how the two sides are combined. [serverDecidesIds]
 * are songs the baseline couldn't cover yet although [FavoriteFirstLinkMode.SERVER] applies to
 * them: their app likes are removed when the server lacks them, not pushed.
 */
fun computeFavoriteSyncDiff(
    knownIds: Set<String>,
    localFavorites: Set<String>,
    remoteFavorites: Set<String>,
    baseline: Set<String>?,
    protectedPendingIds: Set<String> = emptySet(),
    firstLinkMode: FavoriteFirstLinkMode = FavoriteFirstLinkMode.MERGE,
    serverDecidesIds: Set<String> = emptySet()
): FavoriteSyncDiff {
    val scopedLocal = localFavorites.intersect(knownIds)
    val scopedRemote = remoteFavorites.intersect(knownIds)

    if (baseline == null) {
        val remoteOnly = (scopedRemote - scopedLocal) - protectedPendingIds
        val localOnly = (scopedLocal - scopedRemote) - protectedPendingIds
        return when (firstLinkMode) {
            FavoriteFirstLinkMode.MERGE -> FavoriteSyncDiff(
                addLocally = remoteOnly,
                removeLocally = emptySet(),
                addRemotely = localOnly,
                removeRemotely = emptySet(),
                resultingFavorites = scopedLocal + remoteOnly
            )
            FavoriteFirstLinkMode.SERVER -> FavoriteSyncDiff(
                addLocally = remoteOnly,
                removeLocally = localOnly,
                addRemotely = emptySet(),
                removeRemotely = emptySet(),
                resultingFavorites = (scopedLocal + remoteOnly) - localOnly
            )
            FavoriteFirstLinkMode.APP -> FavoriteSyncDiff(
                addLocally = emptySet(),
                removeLocally = emptySet(),
                addRemotely = localOnly,
                removeRemotely = remoteOnly,
                resultingFavorites = scopedLocal
            )
        }
    }

    val scopedBaseline = baseline.intersect(knownIds)
    val addedRemotely = (scopedRemote - scopedBaseline) - protectedPendingIds
    val removedRemotely = (scopedBaseline - scopedRemote) - protectedPendingIds
    val addedLocally = (scopedLocal - scopedBaseline) - protectedPendingIds
    val removedLocally = (scopedBaseline - scopedLocal) - protectedPendingIds

    val addLocally = addedRemotely - scopedLocal
    val appOnly = addedLocally - scopedRemote
    val removeLocally = removedRemotely.intersect(scopedLocal) + appOnly.intersect(serverDecidesIds)
    val addRemotely = appOnly - serverDecidesIds
    val removeRemotely = (removedLocally.intersect(scopedRemote)) - addedRemotely

    return FavoriteSyncDiff(
        addLocally = addLocally,
        removeLocally = removeLocally,
        addRemotely = addRemotely,
        removeRemotely = removeRemotely,
        resultingFavorites = (scopedLocal + addLocally) - removeLocally
    )
}

/** Binds a local toggle to the account session it was made in; see [CloudFavoriteSync.recordLocalMutation]. */
data class FavoriteMutationToken(
    val sessionGen: Long,
    val accountKey: String,
    val mutationGen: Long
)

/**
 * Per-id result of a favourite push.
 *
 * @property applied The server took the change.
 * @property refused The server answered and rejected the change; it is dropped, not retried, and
 *   the next sync brings the app back to the server's state.
 * @property retry Not delivered (network, HTTP or auth failure, or the session ended); queued.
 */
data class FavoritePushOutcome(
    val applied: Set<String> = emptySet(),
    val refused: Set<String> = emptySet(),
    val retry: Set<String> = emptySet(),
    val lastError: Throwable? = null
)

/** The server side of [CloudFavoriteSync]. */
interface FavoriteRemote {
    /** Favourites or unfavourites [ids] on the server. Stops early, returning the rest as retry, once [isCurrent] is false. */
    suspend fun setFavorite(ids: List<String>, favorite: Boolean, isCurrent: () -> Boolean): FavoritePushOutcome

    /** Every favourite song on the server, mapped to its favourited time in epoch ms when the server reports one. */
    suspend fun fetchFavorites(isCurrent: () -> Boolean): Result<Map<String, Long?>>
}

/**
 * Two-way favourite sync between the app's Liked songs and one server account.
 *
 * Local toggles are recorded under [withLocalLock] together with the Room write and then pushed;
 * failed pushes wait in pending add/remove sets (newest toggle per song wins). [sync] pushes those
 * first, pulls the server's favourites and applies [computeFavoriteSyncDiff] against the baseline
 * stored after the previous sync. A session counter, bumped on login/logout, makes in-flight work
 * from an old session discard its results.
 *
 * State lives in [prefs] under [keyPrefix] of the account key, guarded by the stored account so a
 * different account never replays another's queue.
 */
class CloudFavoriteSync(
    private val tag: String,
    private val prefs: SharedPreferences,
    private val favoritesDao: FavoritesDao,
    private val remote: FavoriteRemote,
    private val currentAccountKey: () -> String?,
    private val isLoggedIn: () -> Boolean,
    /** The first-link mode while sync is enabled for the account, or null when it is off. */
    private val activeMode: suspend (accountKey: String) -> FavoriteFirstLinkMode?,
    /** Server song id to unified song id, for every song of this account in the app's library. */
    private val loadMappings: suspend () -> Map<String, Long>,
    private val keyPrefix: (accountKey: String) -> String = { "" }
) {
    private val syncMutex = Mutex()
    private val localMutex = Mutex()
    private val sessionGeneration = AtomicLong(0L)
    private val mutationGeneration = AtomicLong(0L)
    private val inFlight = ConcurrentHashMap<String, Pair<Long, Boolean>>()

    private class StoredState(
        val pendingAdds: MutableSet<String>,
        val pendingRemoves: MutableSet<String>,
        val baseline: MutableSet<String>?,
        /**
         * Unified ids of likes whose songs weren't in the library when the app took the server's
         * favourites, as after restoring a backup. That choice applies to them once they arrive.
         */
        val serverDecidesSongIds: Set<String>
    )

    /** Serializes a local favourite write with [sync]'s read-diff-apply step. */
    suspend fun <T> withLocalLock(block: suspend () -> T): T = localMutex.withLock { block() }

    /** Runs [block] while no push or sync is in progress, for credential changes. */
    suspend fun <T> withSyncLock(block: suspend () -> T): T = syncMutex.withLock { block() }

    /** Ends the current session: in-flight pushes and syncs discard their results. */
    fun beginNewSession() {
        sessionGeneration.incrementAndGet()
        inFlight.clear()
    }

    /** Drops queued changes and the baseline of the current account, e.g. when sync is turned off. */
    suspend fun resetStoredState() {
        inFlight.clear()
        syncMutex.withLock {
            val accountKey = currentAccountKey() ?: return@withLock
            prefs.edit { removeStoredState(this, accountKey) }
        }
    }

    fun removeStoredState(editor: SharedPreferences.Editor, accountKey: String): SharedPreferences.Editor {
        val prefix = keyPrefix(accountKey)
        return editor
            .remove(prefix + KEY_ACCOUNT)
            .remove(prefix + KEY_HAS_BASELINE)
            .remove(prefix + KEY_BASELINE)
            .remove(prefix + KEY_SERVER_DECIDES)
            .remove(prefix + KEY_PENDING_ADDS)
            .remove(prefix + KEY_PENDING_REMOVES)
    }

    /**
     * Hands the queued changes and the baseline of [accountKey] on to the same account under
     * [newAccountKey], e.g. when its server moved to another address. Both share a [keyPrefix].
     */
    fun renameStoredAccount(editor: SharedPreferences.Editor, accountKey: String, newAccountKey: String) {
        val key = keyPrefix(newAccountKey) + KEY_ACCOUNT
        if (prefs.getString(key, null) == accountKey) editor.putString(key, newAccountKey)
    }

    /**
     * Records a local toggle synchronously before awaiting the network lock, binding the pending
     * push to the current account session so neither an in-flight [sync] nor a later
     * logout/account switch can misapply it.
     */
    fun recordLocalMutation(remoteId: String, isFavorite: Boolean): FavoriteMutationToken? {
        val sessionGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        if (!isLoggedIn() || accountKey == null || remoteId.isBlank()) return null
        val gen = mutationGeneration.incrementAndGet()
        inFlight[remoteId] = gen to isFavorite
        return FavoriteMutationToken(sessionGen = sessionGen, accountKey = accountKey, mutationGen = gen)
    }

    fun clearLocalMutation(remoteId: String, isFavorite: Boolean, token: FavoriteMutationToken) {
        inFlight.remove(remoteId, token.mutationGen to isFavorite)
    }

    suspend fun pushChange(
        remoteId: String,
        isFavorite: Boolean,
        recordedToken: FavoriteMutationToken? = null
    ) {
        val token = recordedToken ?: recordLocalMutation(remoteId, isFavorite) ?: return
        val accountKey = token.accountKey
        try {
            if (!isCurrent(token)) return
            if (activeMode(accountKey) == null) return

            syncMutex.withLock {
                withContext(Dispatchers.IO) {
                    if (!isCurrent(token)) return@withContext
                    if (activeMode(accountKey) == null) return@withContext
                    // Skip superseded pushes when the user toggled the same song again while waiting.
                    val latest = inFlight[remoteId]
                    if (latest != null && latest.first != token.mutationGen) return@withContext

                    val outcome = remote.setFavorite(listOf(remoteId), isFavorite) { isCurrent(token) }

                    // Re-check after network I/O so logout/account switch never stores stale retries.
                    if (!isCurrent(token)) return@withContext
                    if (activeMode(accountKey) == null) return@withContext

                    val state = loadState(accountKey)
                    if (remoteId in outcome.retry) {
                        Timber.w(outcome.lastError, "$tag: Failed pushing favorite=$isFavorite; queueing retry")
                        state.queue(remoteId, isFavorite)
                        saveState(accountKey, state)
                    } else {
                        // Applied, or refused and dropped: either way the server's answer is final,
                        // so the baseline takes the requested state and the next pull settles it.
                        state.pendingAdds.remove(remoteId)
                        state.pendingRemoves.remove(remoteId)
                        state.baseline?.let { if (isFavorite) it.add(remoteId) else it.remove(remoteId) }
                        if (remoteId in outcome.refused) {
                            Timber.w(outcome.lastError, "$tag: Server refused favorite=$isFavorite; dropped")
                        }
                        saveState(accountKey, state)
                    }
                }
            }
        } finally {
            inFlight.remove(remoteId, token.mutationGen to isFavorite)
        }
    }

    suspend fun sync(): Result<Unit> {
        val sessionGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        if (!isLoggedIn() || accountKey == null) return Result.success(Unit)
        if (activeMode(accountKey) == null) return Result.success(Unit)
        val isCurrent = { isSessionCurrent(sessionGen, accountKey) }

        return syncMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    if (!isCurrent()) return@withContext Result.success(Unit)
                    val mode = activeMode(accountKey) ?: return@withContext Result.success(Unit)
                    val state = loadState(accountKey)
                    val pendingAdds = state.pendingAdds
                    val pendingRemoves = state.pendingRemoves
                    val baseline = state.baseline

                    // 1. Flush queued offline changes first (only for this account).
                    val stillPending = HashSet<String>()
                    for (favorite in booleanArrayOf(true, false)) {
                        val queue = if (favorite) pendingAdds else pendingRemoves
                        val toSend = queue.filter { id ->
                            val busy = inFlight.containsKey(id)
                            if (busy) stillPending.add(id)
                            !busy
                        }
                        if (toSend.isEmpty()) continue
                        val outcome = remote.setFavorite(toSend, favorite, isCurrent)
                        if (!isCurrent()) return@withContext Result.success(Unit)
                        (outcome.applied + outcome.refused).forEach { id ->
                            queue.remove(id)
                            if (favorite) baseline?.add(id) else baseline?.remove(id)
                        }
                        stillPending.addAll(outcome.retry)
                    }

                    // 2. Pull the server's favourites.
                    val remoteFavorites = remote.fetchFavorites(isCurrent).getOrElse { error ->
                        if (isCurrent()) saveState(accountKey, state)
                        Timber.w(error, "$tag: Failed fetching server favourites")
                        return@withContext Result.failure(error)
                    }
                    if (!isCurrent()) return@withContext Result.success(Unit)

                    // 3. Map the account's songs in the app's library. With none yet (first library
                    // sync still running) no baseline is set, so the first-link mode still applies later.
                    val remoteIdToSongId = loadMappings()
                    if (remoteIdToSongId.isEmpty()) {
                        saveState(accountKey, state)
                        return@withContext Result.success(Unit)
                    }

                    val knownSongIds = remoteIdToSongId.values.mapTo(HashSet()) { it.toString() }
                    var undecidedSongIds = state.serverDecidesSongIds - knownSongIds

                    // 4. Snapshot local favourites and in-flight toggles, diff, and apply Room updates
                    // under the local lock so concurrent toggles cannot interleave between read and write.
                    val (diff, agreedFavorites) = localMutex.withLock {
                        if (!isCurrent()) return@withContext Result.success(Unit)

                        val allLocalFavIds = favoritesDao.getFavoriteSongIdsOnce().toHashSet()
                        val localFavorites = remoteIdToSongId.filterValues { it in allLocalFavIds }.keys
                        if (baseline == null && mode == FavoriteFirstLinkMode.SERVER) {
                            // Server songs have negative ids. Those of other accounts never match.
                            undecidedSongIds = allLocalFavIds.filter { it < 0L }
                                .mapTo(HashSet()) { it.toString() } - knownSongIds
                        }

                        // Protect failed retries and toggles made while the requests were in flight,
                        // so the merge never resurrects an unlike.
                        val computed = computeFavoriteSyncDiff(
                            knownIds = remoteIdToSongId.keys,
                            localFavorites = localFavorites,
                            remoteFavorites = remoteFavorites.keys,
                            baseline = baseline,
                            protectedPendingIds = stillPending + inFlight.keys,
                            firstLinkMode = mode,
                            serverDecidesIds = localFavorites.filterTo(HashSet()) {
                                remoteIdToSongId[it].toString() in state.serverDecidesSongIds
                            }
                        )

                        val agreed = computed.resultingFavorites.toMutableSet()
                        val now = System.currentTimeMillis()
                        val adds = ArrayList<FavoritesEntity>(computed.addLocally.size)
                        computed.addLocally.forEach { id ->
                            if (inFlight.containsKey(id)) {
                                agreed.remove(id)
                                return@forEach
                            }
                            val songId = remoteIdToSongId[id] ?: return@forEach
                            adds += FavoritesEntity(
                                songId = songId,
                                isFavorite = true,
                                timestamp = remoteFavorites[id]?.takeIf { it > 0L } ?: now
                            )
                        }
                        val removes = ArrayList<Long>(computed.removeLocally.size)
                        computed.removeLocally.forEach { id ->
                            if (inFlight.containsKey(id)) {
                                agreed.add(id)
                                return@forEach
                            }
                            removes += remoteIdToSongId[id] ?: return@forEach
                        }
                        if (adds.isNotEmpty() || removes.isNotEmpty()) {
                            favoritesDao.applyFavoriteChanges(adds, removes)
                        }
                        computed to agreed
                    }

                    // 5. Push local changes to the server; queue failures for retry. Refused ids
                    // stay in the baseline, so the next sync takes the server's state back.
                    for (favorite in booleanArrayOf(true, false)) {
                        val ids = if (favorite) diff.addRemotely else diff.removeRemotely
                        val toSend = ids.filterNot { inFlight.containsKey(it) }
                        if (toSend.isEmpty()) continue
                        val outcome = remote.setFavorite(toSend, favorite, isCurrent)
                        if (!isCurrent()) return@withContext Result.success(Unit)
                        outcome.retry.forEach { id ->
                            state.queue(id, favorite)
                            if (favorite) agreedFavorites.remove(id) else agreedFavorites.add(id)
                        }
                    }

                    if (!isCurrent()) return@withContext Result.success(Unit)

                    pendingEditor(accountKey, state)
                        .putBoolean(keyPrefix(accountKey) + KEY_HAS_BASELINE, true)
                        .putStringSet(keyPrefix(accountKey) + KEY_BASELINE, agreedFavorites)
                        .putStringSet(keyPrefix(accountKey) + KEY_SERVER_DECIDES, undecidedSongIds)
                        .apply()

                    Timber.d(
                        "$tag: Favourites synced (+${diff.addLocally.size}/-${diff.removeLocally.size} local, " +
                            "+${diff.addRemotely.size}/-${diff.removeRemotely.size} remote)"
                    )
                    Result.success(Unit)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "$tag: Failed to sync favourites")
                    Result.failure(e)
                }
            }
        }
    }

    private fun isCurrent(token: FavoriteMutationToken): Boolean =
        isSessionCurrent(token.sessionGen, token.accountKey)

    private fun isSessionCurrent(sessionGen: Long, accountKey: String): Boolean =
        isLoggedIn() && sessionGeneration.get() == sessionGen && currentAccountKey() == accountKey

    /** Reads the account's stored state, first dropping state another account left behind. */
    private fun loadState(accountKey: String): StoredState {
        val prefix = keyPrefix(accountKey)
        val storedAccount = prefs.getString(prefix + KEY_ACCOUNT, null)
        if (storedAccount != null && storedAccount != accountKey) {
            prefs.edit { removeStoredState(this, accountKey) }
        }
        return StoredState(
            pendingAdds = prefs.getStringSet(prefix + KEY_PENDING_ADDS, null).orEmpty().toMutableSet(),
            pendingRemoves = prefs.getStringSet(prefix + KEY_PENDING_REMOVES, null).orEmpty().toMutableSet(),
            baseline = if (prefs.getBoolean(prefix + KEY_HAS_BASELINE, false)) {
                prefs.getStringSet(prefix + KEY_BASELINE, null).orEmpty().toMutableSet()
            } else {
                null
            },
            serverDecidesSongIds = prefs.getStringSet(prefix + KEY_SERVER_DECIDES, null).orEmpty()
        )
    }

    /** Queues [id] for retry; the newest toggle replaces any older one for the same song. */
    private fun StoredState.queue(id: String, favorite: Boolean) {
        if (favorite) {
            pendingAdds.add(id)
            pendingRemoves.remove(id)
        } else {
            pendingRemoves.add(id)
            pendingAdds.remove(id)
        }
    }

    private fun pendingEditor(accountKey: String, state: StoredState): SharedPreferences.Editor {
        val prefix = keyPrefix(accountKey)
        return prefs.edit()
            .putString(prefix + KEY_ACCOUNT, accountKey)
            .putStringSet(prefix + KEY_PENDING_ADDS, state.pendingAdds)
            .putStringSet(prefix + KEY_PENDING_REMOVES, state.pendingRemoves)
    }

    /**
     * Saves the queue together with the baseline: a change leaves the queue because the server's
     * answer is final, and without it in the baseline the next sync would take it for a new one.
     */
    private fun saveState(accountKey: String, state: StoredState) {
        val editor = pendingEditor(accountKey, state)
        state.baseline?.let { editor.putStringSet(keyPrefix(accountKey) + KEY_BASELINE, it) }
        editor.apply()
    }

    private companion object {
        const val KEY_BASELINE = "last_synced_favorite_ids"
        const val KEY_HAS_BASELINE = "has_favorite_sync_baseline"
        const val KEY_SERVER_DECIDES = "server_decides_favorite_song_ids"
        const val KEY_ACCOUNT = "favorite_sync_account"
        const val KEY_PENDING_ADDS = "pending_favorite_adds"
        const val KEY_PENDING_REMOVES = "pending_favorite_removes"
    }
}
