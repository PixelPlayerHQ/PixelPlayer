package com.lostf1sh.pixelplayeross.data.navidrome.playlist

import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountKey
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountSummary
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountsLoader
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromePlaylist
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.network.navidrome.isUnsupportedEndpointError
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules [NavidromePlaylistWriteBack.flushAll] for later, once the network is available. */
interface NavidromePlaylistRetryScheduler {
    fun scheduleRetry()
    fun cancel()
}

/**
 * Sends the user's playlist edits on Navidrome/Subsonic playlists to the server they belong to.
 *
 * Every edit is first applied to the app playlist, then queued per account as a
 * [NavidromePlaylistOp] and sent in order. A failure the server may get over (no network,
 * HTTP 5xx/429, rejected credentials) keeps the op queued and schedules a retry; a refusal
 * (read-only playlist, unknown id, unsupported endpoint) drops it, and the playlist is reloaded
 * from the server so the app shows what the server has.
 *
 * Playlists the account doesn't own or that the server reports read-only (smart playlists)
 * can't be edited: [canEdit] is false and their ops are never queued. A server playlist only
 * takes songs of its own server.
 */
@Singleton
class NavidromePlaylistWriteBack @Inject constructor(
    private val navidromeDao: NavidromeDao,
    private val musicDao: MusicDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val accounts: NavidromeAccountsLoader,
    private val store: NavidromePlaylistWriteBackStore,
    private val retryScheduler: NavidromePlaylistRetryScheduler,
    @AppScope private val appScope: CoroutineScope
) {
    enum class FlushResult { DONE, RETRY }

    private sealed interface Outcome {
        /** The server has the change; [playlistId] is reloaded once nothing else is queued for it. */
        data class Applied(val playlistId: String?) : Outcome
        data class Deleted(val playlistId: String) : Outcome
        data class Dropped(val playlistId: String?, val error: Throwable?) : Outcome
        data object Retry : Outcome
    }

    /**
     * A switched-on account. [storageId] keys the stored state; [username] is blank for API-key
     * logins (LMS), which have no user name to compare playlist owners with.
     */
    private class Account(val repository: NavidromeRepository) {
        val id: String = repository.accountId
        val storageId: String = storageIdOf(repository.accountKey.value)
        val username: String = repository.username.trim()
        val api: NavidromeApiService get() = repository.api

        /** Whether [owner], a playlist's `owner`, is this account's user. Unknown owners count as ours. */
        fun owns(owner: String?): Boolean =
            owner.isNullOrBlank() || username.isBlank() || owner.equals(username, ignoreCase = true)

        fun appPlaylistId(serverPlaylistId: String): String =
            NavidromeAppPlaylistIds.forServerPlaylist(id, repository.legacyIds, serverPlaylistId)
    }

    /** App playlist ids of the read-only server playlists, per account id. */
    private val _readOnlyByAccount = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    private val _readOnlyPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    private val queueMutex = Mutex()
    private val flushMutex = Mutex()

    /** Whether a server account is connected, so server playlists can be created. */
    val isAvailable: StateFlow<Boolean> = accounts.observe(false) { it.hasEnabledAccountFlow }
        .stateIn(appScope, SharingStarted.Eagerly, false)

    /** The switched-on accounts a new server playlist can be created on. */
    val playlistAccounts: StateFlow<List<NavidromeAccountSummary>> =
        accounts.observe(emptyList<NavidromeAccountSummary>()) { it.enabledSummaries }
            .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    /** App playlist ids of the server playlists their account can't edit. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = _readOnlyPlaylistIds.asStateFlow()

    init {
        appScope.launch {
            accounts.observe(emptyList<NavidromeRepository>()) { it.repositories }.collect { repositories ->
                repositories.forEach { onAccountSignedIn(it.accountId) }
                val known = repositories.mapTo(HashSet()) { it.accountId }
                updateReadOnly { current -> current.filterKeys { it in known } }
            }
        }
    }

    private fun account(accountId: String?): Account? =
        accountId?.let { accounts.get().get(it) }?.takeIf { it.isLoggedIn }?.let(::Account)

    private fun accountIdOf(ref: NavidromeAppPlaylistRef): String? = ref.accountId ?: accounts.get().legacyAccountId

    private fun updateReadOnly(transform: (Map<String, Set<String>>) -> Map<String, Set<String>>) {
        _readOnlyByAccount.update(transform)
        _readOnlyPlaylistIds.value = _readOnlyByAccount.value.values.flatMapTo(HashSet()) { it }
    }

    /** Loads [accountId]'s read-only playlists and resumes sending its queued changes. */
    fun onAccountSignedIn(accountId: String) {
        val acct = account(accountId) ?: return
        val readOnly = store.readOnlyPlaylistIds(acct.storageId).mapTo(HashSet(), acct::appPlaylistId)
        updateReadOnly { it + (accountId to readOnly) }
        if (store.ops(acct.storageId).isNotEmpty()) retryScheduler.scheduleRetry()
    }

    /** Forgets [accountId]'s queued changes and removes its app playlists that never reached its server. */
    suspend fun onAccountRemoved(accountId: String) {
        val repository = accounts.get().get(accountId) ?: return
        val storageId = storageIdOf(repository.accountKey.value)
        updateReadOnly { it - accountId }
        flushMutex.withLock {
            queueMutex.withLock { store.clear(storageId) }
            val legacyAccountId = accounts.get().legacyAccountId
            playlistPreferencesRepository.getPlaylistsOnce()
                .filter { playlist ->
                    val ref = NavidromeAppPlaylistIds.parse(playlist.id) as? NavidromeAppPlaylistRef.Pending
                    ref != null && (ref.accountId ?: legacyAccountId) == accountId
                }
                .forEach { playlistPreferencesRepository.deletePlaylist(it.id) }
        }
    }

    fun isServerPlaylist(appPlaylistId: String): Boolean = NavidromeAppPlaylistIds.isServerPlaylist(appPlaylistId)

    /** False for server playlists their account can't change; true for every other playlist. */
    fun canEdit(appPlaylistId: String): Boolean = appPlaylistId !in _readOnlyPlaylistIds.value

    /** The account an app playlist of a server playlist belongs to; null for other playlists. */
    fun accountIdOf(appPlaylistId: String): String? = NavidromeAppPlaylistIds.parse(appPlaylistId)?.let(::accountIdOf)

    /** Id for a new app playlist that [enqueueCreate] then creates on [accountId]'s server. */
    fun newPendingPlaylistId(accountId: String): String {
        val repository = accounts.get().get(accountId) ?: error("Unknown account")
        return NavidromeAppPlaylistIds.newPending(accountId, repository.legacyIds)
    }

    /** Queues the server creation of the app playlist [pendingAppPlaylistId] (from [newPendingPlaylistId]). */
    suspend fun enqueueCreate(pendingAppPlaylistId: String) {
        val ref = NavidromeAppPlaylistIds.parse(pendingAppPlaylistId)
        require(ref is NavidromeAppPlaylistRef.Pending)
        val acct = account(accountIdOf(ref)) ?: return
        enqueue(acct, listOf(NavidromePlaylistOp.Create(pendingAppPlaylistId)))
    }

    /**
     * The switched-on account a new server playlist of [appSongIds] is created on: the one that
     * has the most of those songs, the first account on a tie or without songs.
     */
    suspend fun accountForNewPlaylist(appSongIds: List<String>): String? {
        val enabled = accounts.get().enabledRepositories.value.filter { it.isLoggedIn }
        if (enabled.size <= 1 || appSongIds.isEmpty()) return enabled.firstOrNull()?.accountId
        return enabled.maxBy { repository -> resolveServerSongIds(Account(repository), appSongIds).size }.accountId
    }

    /** The subset of [appSongIds] that are songs of [accountId]'s server, in order. */
    suspend fun serverSongsOnly(accountId: String, appSongIds: List<String>): List<String> {
        val acct = account(accountId) ?: return emptyList()
        val serverIds = resolveServerSongIds(acct, appSongIds)
        return appSongIds.filter { it in serverIds }
    }

    /**
     * Runs [edit], a change to app playlists, and queues the matching server ops for the
     * server playlists among [appPlaylistIds] (every server playlist when null).
     *
     * Songs that aren't on a playlist's server can't be in it: the ones [edit] added are taken back
     * out locally.
     *
     * @return how many songs were taken back out.
     */
    suspend fun trackEdits(appPlaylistIds: Collection<String>?, edit: suspend () -> Unit): Int {
        val before = playlistPreferencesRepository.getPlaylistsOnce().filter {
            isServerPlaylist(it.id) && canEdit(it.id) && (appPlaylistIds == null || it.id in appPlaylistIds)
        }
        edit()
        if (before.isEmpty()) return 0

        val afterById = playlistPreferencesRepository.getPlaylistsOnce().associateBy { it.id }
        val changed = before.mapNotNull { old ->
            afterById[old.id]?.takeIf { it.name != old.name || it.songIds != old.songIds }?.let { old to it }
        }
        if (changed.isEmpty()) return 0

        var takenOut = 0
        changed.groupBy { (_, new) -> accountIdOf(new.id) }.forEach { (accountId, playlists) ->
            val acct = account(accountId) ?: return@forEach
            val serverIds = resolveServerSongIds(acct, playlists.flatMap { (old, new) -> old.songIds + new.songIds })
            val ops = mutableListOf<NavidromePlaylistOp>()
            playlists.forEach { (old, new) ->
                val oldSongs = old.songIds.toHashSet()
                val notOnServer = new.songIds.filter { it !in serverIds && it !in oldSongs }
                if (notOnServer.isNotEmpty()) {
                    playlistPreferencesRepository.replacePlaylistSongs(new.id, new.songIds - notOnServer.toHashSet())
                    takenOut += notOnServer.size
                }
                // A playlist still waiting to be created sends its latest state when it is.
                val serverPlaylistId = serverPlaylistId(new.id) ?: return@forEach
                ops += navidromePlaylistEditOps(
                    playlistId = serverPlaylistId,
                    beforeName = old.name,
                    before = old.songIds.mapNotNull(serverIds::get),
                    afterName = new.name,
                    after = new.songIds.mapNotNull(serverIds::get)
                )
            }
            enqueue(acct, ops)
        }
        return takenOut
    }

    /**
     * Deletes the server playlist behind [appPlaylistId] here and on its server.
     *
     * @return false when the playlist is read-only for its account, so nothing was deleted.
     */
    suspend fun deletePlaylist(appPlaylistId: String): Boolean {
        val ref = NavidromeAppPlaylistIds.parse(appPlaylistId) ?: return false
        val accountId = accountIdOf(ref)
        if (ref is NavidromeAppPlaylistRef.Pending) {
            account(accountId)?.let { acct ->
                queueMutex.withLock {
                    store.setOps(acct.storageId, store.ops(acct.storageId).filterNot {
                        it is NavidromePlaylistOp.Create && it.pendingAppPlaylistId == appPlaylistId
                    })
                }
            }
            playlistPreferencesRepository.deletePlaylist(appPlaylistId)
            return true
        }
        val serverPlaylistId = (ref as NavidromeAppPlaylistRef.Server).serverPlaylistId
        if (!canEdit(appPlaylistId)) return false
        val acct = account(accountId) ?: return false
        acct.repository.deletePlaylist(serverPlaylistId)
        return true
    }

    /**
     * Queues the server deletion of [accountId]'s [serverPlaylistId]; [NavidromeRepository.deletePlaylist]
     * calls this before deleting its copy.
     *
     * @return false when the playlist is read-only for this account and must stay.
     */
    suspend fun enqueueDelete(accountId: String, serverPlaylistId: String): Boolean {
        val acct = account(accountId) ?: return false
        if (!canEdit(acct.appPlaylistId(serverPlaylistId))) return false
        enqueue(acct, listOf(NavidromePlaylistOp.Delete(serverPlaylistId)))
        return true
    }

    /** Records which of [accountId]'s server [playlists] the account can't edit. */
    fun onServerPlaylistsSynced(accountId: String, playlists: List<NavidromePlaylist>) {
        val acct = account(accountId) ?: return
        val readOnly = playlists.filter { it.readOnly || !acct.owns(it.owner) }.mapTo(HashSet()) { it.id }
        store.setReadOnlyPlaylistIds(acct.storageId, readOnly)
        updateReadOnly { it + (accountId to readOnly.mapTo(HashSet(), acct::appPlaylistId)) }
    }

    /** Whether changes to [accountId]'s [serverPlaylistId] still wait to be sent; a sync must not overwrite them. */
    fun hasPendingChanges(accountId: String, serverPlaylistId: String): Boolean =
        account(accountId)?.let { acct -> store.ops(acct.storageId).any { it.playlistId == serverPlaylistId } } == true

    /** [accountId]'s server playlists deleted here whose deletion hasn't reached the server; a sync must not bring them back. */
    fun pendingDeletes(accountId: String): Set<String> = account(accountId)
        ?.let { acct -> store.ops(acct.storageId).filterIsInstance<NavidromePlaylistOp.Delete>().mapTo(HashSet()) { it.playlistId } }
        .orEmpty()

    /** Sends every account's queued ops; [FlushResult.RETRY] when any account has some left for later. */
    suspend fun flushAll(): FlushResult {
        var result = FlushResult.DONE
        accounts.get().enabledRepositories.value.forEach { repository ->
            if (flush(repository.accountId) == FlushResult.RETRY) result = FlushResult.RETRY
        }
        return result
    }

    /**
     * Sends [accountId]'s queued ops, in order, stopping at the first one to retry later.
     *
     * @param reloadSyncedPlaylists False when called from inside a full playlist sync (which holds
     *   `syncMutex` and is about to fetch all playlists itself, avoiding re-entering `syncMutex`).
     */
    suspend fun flush(accountId: String, reloadSyncedPlaylists: Boolean = true): FlushResult {
        var acctForReload: Account? = null
        var toReload: List<String> = emptyList()
        val flushResult = flushMutex.withLock {
            val acct = account(accountId) ?: return@withLock FlushResult.DONE
            acctForReload = acct
            val reload = LinkedHashSet<String>()
            val deleted = HashSet<String>()
            while (acct.repository.isLoggedIn) {
                val op = queueMutex.withLock { store.ops(acct.storageId).firstOrNull() } ?: break
                val outcome = try {
                    execute(acct, op)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isRetryableWriteBackFailure(e)) Outcome.Retry else Outcome.Dropped(op.playlistId, e)
                }
                when (outcome) {
                    Outcome.Retry -> {
                        Timber.w("NavidromePlaylists: %s failed, retrying later", op::class.simpleName)
                        return@withLock FlushResult.RETRY
                    }
                    is Outcome.Applied -> outcome.playlistId?.let(reload::add)
                    is Outcome.Deleted -> deleted += outcome.playlistId
                    is Outcome.Dropped -> {
                        Timber.w(outcome.error, "NavidromePlaylists: server refused %s", op::class.simpleName)
                        outcome.playlistId?.let(reload::add)
                    }
                }
                queueMutex.withLock {
                    val queue = store.ops(acct.storageId)
                    val index = queue.indexOf(op)
                    if (index >= 0) store.setOps(acct.storageId, queue.toMutableList().apply { removeAt(index) })
                }
            }
            toReload = reload.filterNot { it in deleted || hasPendingChanges(accountId, it) }
            FlushResult.DONE
        }
        if (flushResult == FlushResult.DONE && reloadSyncedPlaylists) {
            val acct = acctForReload
            if (acct != null && acct.repository.isLoggedIn) {
                toReload.forEach { playlistId -> acct.repository.syncPlaylistSongs(playlistId) }
            }
        }
        return flushResult
    }

    private fun requestFlush(acct: Account) {
        appScope.launch {
            if (flush(acct.id) == FlushResult.RETRY) retryScheduler.scheduleRetry()
        }
    }

    private suspend fun enqueue(acct: Account, ops: List<NavidromePlaylistOp>) {
        if (appendOps(acct, ops)) requestFlush(acct)
    }

    private suspend fun appendOps(acct: Account, ops: List<NavidromePlaylistOp>): Boolean {
        val readOnly = store.readOnlyPlaylistIds(acct.storageId)
        val accepted = ops.filter { it.playlistId == null || it.playlistId !in readOnly }
        if (accepted.isEmpty()) return false
        queueMutex.withLock {
            store.setOps(acct.storageId, accepted.fold(store.ops(acct.storageId)) { queue, op -> queue.plusCoalesced(op) })
        }
        return true
    }

    private suspend fun execute(acct: Account, op: NavidromePlaylistOp): Outcome = when (op) {
        is NavidromePlaylistOp.Create -> create(acct, op)
        is NavidromePlaylistOp.Rename -> {
            acct.api.updatePlaylist(op.playlistId, name = op.name).getOrThrow()
            navidromeDao.getPlaylistById(acct.id, op.playlistId)?.let { navidromeDao.insertPlaylist(it.copy(name = op.name)) }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.AddSongs -> {
            acct.api.updatePlaylist(op.playlistId, songIdsToAdd = op.songIds).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveSongs -> {
            val indexes = navidromeRemovalIndexes(serverSongIds(acct, op.playlistId), op.songIds)
            if (indexes.isNotEmpty()) {
                acct.api.updatePlaylist(op.playlistId, songIndexesToRemove = indexes).getOrThrow()
            }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Reorder -> {
            val current = serverSongIds(acct, op.playlistId)
            val reordered = mergeServerPlaylistOrder(current, op.songIds)
            if (reordered != current) acct.api.replacePlaylistSongs(op.playlistId, reordered).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Delete -> {
            acct.api.deletePlaylist(op.playlistId).onFailure { error ->
                if (!(error is SubsonicException && error.isNotFound)) throw error
            }
            Outcome.Deleted(op.playlistId)
        }
    }

    private suspend fun create(acct: Account, op: NavidromePlaylistOp.Create): Outcome {
        val pendingId = op.pendingAppPlaylistId
        val local = findAppPlaylist(pendingId) ?: return Outcome.Dropped(null, null)
        val localServerIds = resolveServerSongIds(acct, local.songIds)
        val sentSongs = local.songIds.mapNotNull(localServerIds::get)
        val created = acct.api.createPlaylist(local.name, sentSongs).getOrThrow()
            ?: findCreatedPlaylist(acct, local.name)
        if (!acct.repository.isLoggedIn) return Outcome.Dropped(null, null)
        if (created == null) {
            // Created, but the server didn't say under which id: the next sync brings it in.
            Timber.w("NavidromePlaylists: server did not return the created playlist")
            playlistPreferencesRepository.deletePlaylist(pendingId)
            return Outcome.Dropped(null, null)
        }

        navidromeDao.insertPlaylist(
            NavidromePlaylistEntity(
                accountId = acct.id,
                id = created.id,
                name = created.name.ifBlank { local.name },
                comment = created.comment,
                owner = created.owner,
                coverArtId = created.coverArt,
                songCount = sentSongs.size,
                duration = created.duration,
                public = created.public,
                lastSyncTime = System.currentTimeMillis()
            )
        )
        // Re-key the app playlist to the server id, keeping edits made while the request ran.
        val current = findAppPlaylist(pendingId) ?: local
        playlistPreferencesRepository.updatePlaylist(
            current.copy(id = acct.appPlaylistId(created.id), source = PLAYLIST_SOURCE)
        )
        playlistPreferencesRepository.deletePlaylist(pendingId)
        val currentServerIds = resolveServerSongIds(acct, current.songIds)
        appendOps(
            acct,
            navidromePlaylistEditOps(
                playlistId = created.id,
                beforeName = local.name,
                before = sentSongs,
                afterName = current.name,
                after = current.songIds.mapNotNull(currentServerIds::get)
            )
        )
        return Outcome.Applied(created.id)
    }

    /** For servers that don't return the new playlist: this account's newest one with [name]. */
    private suspend fun findCreatedPlaylist(acct: Account, name: String): NavidromePlaylist? =
        acct.api.getPlaylists().getOrNull()
            ?.let(NavidromeResponseParser::parsePlaylists)
            ?.filter { it.name == name && acct.owns(it.owner) }
            ?.maxByOrNull { it.created }

    private suspend fun serverSongIds(acct: Account, playlistId: String): List<String> =
        acct.api.getPlaylist(playlistId).getOrThrow().second.map { it.optString("id") }

    private suspend fun findAppPlaylist(appPlaylistId: String): Playlist? =
        playlistPreferencesRepository.getPlaylistsOnce().find { it.id == appPlaylistId }

    /** App song id → server song id, for the [appSongIds] that are songs of [acct]'s server. */
    private suspend fun resolveServerSongIds(acct: Account, appSongIds: Collection<String>): Map<String, String> {
        val result = HashMap<String, String>()
        val unifiedIds = LinkedHashSet<Long>()
        appSongIds.forEach { appId ->
            if (appId.startsWith(DIRECT_SONG_ID_PREFIX)) {
                val tail = appId.removePrefix(DIRECT_SONG_ID_PREFIX)
                val colon = tail.indexOf(':')
                if (colon > 0 && NavidromeAccountKey.isAccountId(tail.substring(0, colon))) {
                    val songId = tail.substring(colon + 1)
                    if (tail.substring(0, colon) == acct.id && songId.isNotEmpty()) result[appId] = songId
                } else if (acct.repository.legacyIds && tail.isNotEmpty()) {
                    // Played straight from the server without a library copy; legacy ids had no account prefix.
                    result[appId] = tail
                }
            } else {
                // Server songs have negative unified ids; MediaStore songs are never looked up.
                appId.toLongOrNull()?.takeIf { it < 0 }?.let(unifiedIds::add)
            }
        }
        val legacyAccountId = accounts.get().legacyAccountId
        unifiedIds.chunked(ID_LOOKUP_CHUNK).forEach { chunk ->
            musicDao.getSongsByIdsListSimple(chunk).forEach { song ->
                val ref = NavidromeSongUri.parse(song.contentUriString) ?: return@forEach
                if (ref.resolveAccountId(legacyAccountId) == acct.id) result[song.id.toString()] = ref.songId
            }
        }
        return result
    }

    private fun serverPlaylistId(appPlaylistId: String): String? =
        (NavidromeAppPlaylistIds.parse(appPlaylistId) as? NavidromeAppPlaylistRef.Server)?.serverPlaylistId

    companion object {
        /** Prefix of the app copies of server playlists (see [NavidromeAppPlaylistIds]). */
        const val APP_PLAYLIST_PREFIX = NavidromeAppPlaylistIds.PREFIX
        const val PLAYLIST_SOURCE = "NAVIDROME"

        /** Server songs that aren't in the unified library are played as `navidrome_<id>`. */
        private const val DIRECT_SONG_ID_PREFIX = "navidrome_"
        private const val ID_LOOKUP_CHUNK = 500
        private const val STORAGE_ID_BYTES = 16

        /** Hashes the account key so the stored keys don't carry the server address or user name. */
        private fun storageIdOf(serverKey: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(serverKey.toByteArray(Charsets.UTF_8))
                .take(STORAGE_ID_BYTES)
                .joinToString("") { "%02x".format(it) }
    }
}

/**
 * Whether a failed playlist change may work later (keep it queued) rather than being a refusal
 * (drop it). Rejected credentials are kept: the user can fix the login.
 */
internal fun isRetryableWriteBackFailure(error: Throwable): Boolean = when (error) {
    is SubsonicException -> error.isAuthenticationFailure
    is HttpStatusException ->
        !isUnsupportedEndpointError(error) && (error.status == 408 || error.status == 429 || error.status >= 500)
    else -> true
}
