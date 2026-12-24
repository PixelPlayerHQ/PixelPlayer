package com.pixel.player.data.navidrome.playlist

import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.NavidromeAccountKey
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.model.NavidromePlaylist
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.NavidromeResponseParser
import com.pixel.player.data.network.navidrome.SubsonicErrorCode
import com.pixel.player.data.network.navidrome.SubsonicException
import com.pixel.player.data.network.navidrome.isUnsupportedEndpointError
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
 * from the server so the app shows what the server has. A playlist the server refuses to create
 * stays as a local one ([playlistsKeptLocally]).
 *
 * An answer can get lost after the server took a change, so sending any op twice must do no harm.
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
    private val editRevisions = ConcurrentHashMap<String, Long>()
    private val flushMutex = Mutex()

    /**
     * Held while an app playlist is edited together with its queue, and while a playlist moves from
     * its pending id to the one it keeps, so neither misses what the other changed.
     */
    private val editMutex = Mutex()

    private val _playlistsKeptLocally = Channel<String>(Channel.BUFFERED)

    /** Names of playlists a server refused to create, to tell the user once (one collector gets each). */
    val playlistsKeptLocally: Flow<String> = _playlistsKeptLocally.receiveAsFlow()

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
            playlistPreferencesRepository.getPlaylistRowsOnce()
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
    suspend fun trackEdits(appPlaylistIds: Collection<String>?, edit: suspend () -> Unit): Int =
        editMutex.withLock {
            // A playlist can have got its server id since the caller read it.
            trackEditsLocked(appPlaylistIds?.map { playlistPreferencesRepository.currentPlaylistId(it) }?.distinct(), edit)
        }

    private suspend fun trackEditsLocked(appPlaylistIds: List<String>?, edit: suspend () -> Unit): Int {
        fun isTracked(playlistId: String) = isServerPlaylist(playlistId) && canEdit(playlistId)
        val before = if (appPlaylistIds == null) {
            playlistPreferencesRepository.getPlaylistsOnce().filter { isTracked(it.id) }
        } else {
            playlistPreferencesRepository.getPlaylistsOnce(appPlaylistIds.filter(::isTracked))
        }
        edit()
        if (before.isEmpty()) return 0

        val afterById = playlistPreferencesRepository.getPlaylistsOnce(before.map { it.id }).associateBy { it.id }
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
                    playlistPreferencesRepository.updateSongsInPlaylist(
                        new.id, added = emptyList(), removed = notOnServer.toHashSet()
                    )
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
     * Runs [save], which writes [accountId]'s [serverPlaylistId] as the server has it over the app
     * playlist, unless changes made here still wait to be sent or were sent since the server was
     * asked, when [editRevision] was [revision]. No edit is under way meanwhile, so none gets lost
     * and none is mistaken for a change the server made.
     *
     * @return whether [save] ran.
     */
    suspend fun saveFromServer(
        accountId: String,
        serverPlaylistId: String,
        revision: Long,
        save: suspend () -> Unit
    ): Boolean = editMutex.withLock {
        val isCurrent = !hasPendingChanges(accountId, serverPlaylistId) &&
            editRevision(accountId, serverPlaylistId) == revision
        if (isCurrent) save()
        isCurrent
    }

    /** Changes whenever an edit of [accountId]'s [serverPlaylistId] is queued or leaves the queue. */
    fun editRevision(accountId: String, serverPlaylistId: String): Long =
        editRevisions["$accountId/$serverPlaylistId"] ?: 0L

    /**
     * Deletes the server playlists behind [appPlaylistIds] here and on their servers.
     *
     * @return the ones that stay: read-only for their account, or of an account that is switched off.
     */
    suspend fun deletePlaylists(appPlaylistIds: Collection<String>): List<String> {
        val kept = ArrayList<String>()
        val serverIdsByAccount = LinkedHashMap<String, MutableList<String>>()
        editMutex.withLock {
            // A playlist can get its server id right until this lock is held, and keeps it from then on.
            appPlaylistIds.map { playlistPreferencesRepository.currentPlaylistId(it) }.forEach { appPlaylistId ->
                val ref = NavidromeAppPlaylistIds.parse(appPlaylistId)
                val accountId = ref?.let(::accountIdOf)
                when {
                    // Its server refused it meanwhile, so it only lives here.
                    ref == null -> playlistPreferencesRepository.deletePlaylist(appPlaylistId)
                    ref is NavidromeAppPlaylistRef.Pending -> deletePendingPlaylist(appPlaylistId, accountId)
                    ref is NavidromeAppPlaylistRef.Server && accountId != null && canEdit(appPlaylistId) &&
                        account(accountId) != null ->
                        serverIdsByAccount.getOrPut(accountId) { ArrayList() } += ref.serverPlaylistId
                    else -> kept += appPlaylistId
                }
            }
        }
        serverIdsByAccount.forEach { (accountId, serverPlaylistIds) ->
            account(accountId)?.repository?.deletePlaylists(serverPlaylistIds)
        }
        return kept
    }

    /** Runs under [editMutex]. */
    private suspend fun deletePendingPlaylist(appPlaylistId: String, accountId: String?) {
        account(accountId)?.let { acct ->
            updateQueue(acct) { queue ->
                val creation = queue.find { it.isCreationOf(appPlaylistId) } as? NavidromePlaylistOp.Create
                val others = queue.filterNot { it.isCreationOf(appPlaylistId) }
                // The server has it already, only the app's copy hadn't moved to its id yet.
                creation?.createdId?.let { others.plusCoalesced(NavidromePlaylistOp.Delete(it)) } ?: others
            }
            requestFlush(acct)
        }
        playlistPreferencesRepository.deletePlaylist(appPlaylistId)
    }

    /**
     * Queues the server deletion of [accountId]'s [serverPlaylistIds]; [NavidromeRepository.deletePlaylists]
     * calls this before deleting its copies.
     *
     * @return the ones queued; the others are read-only for this account and must stay.
     */
    suspend fun enqueueDeletes(accountId: String, serverPlaylistIds: Collection<String>): List<String> {
        val acct = account(accountId) ?: return emptyList()
        val deletable = serverPlaylistIds.filter { canEdit(acct.appPlaylistId(it)) }
        enqueue(acct, deletable.map(NavidromePlaylistOp::Delete))
        return deletable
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
        val accountIds = accounts.get().enabledRepositories.value.map { it.accountId }
        var result = FlushResult.DONE
        accountIds.forEach { if (flush(it) == FlushResult.RETRY) result = FlushResult.RETRY }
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
                        if (op is NavidromePlaylistOp.Create && outcome.error != null) {
                            if (isTemporaryCreateRefusal(outcome.error) && op.refusals + 1 < MAX_CREATE_REFUSALS) {
                                updateQueuedCreate(acct, op) { it.copy(refusals = it.refusals + 1) }
                                return@withLock FlushResult.RETRY
                            }
                            keepOnDevice(op.pendingAppPlaylistId)
                        }
                        outcome.playlistId?.let { playlistId ->
                            reload += playlistId
                            // The change is still visible here, so whatever syncs next must read the playlist.
                            acct.repository.markPlaylistOutdated(playlistId)
                        }
                    }
                }
                updateQueue(acct) { queue ->
                    val index = queue.indexOfFirst { it.isSameOpAs(op) }
                    if (index >= 0) queue.toMutableList().apply { removeAt(index) } else queue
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
        updateQueue(acct) { queue -> accepted.fold(queue) { ops, op -> ops.plusCoalesced(op) } }
        return true
    }

    /** Replaces [acct]'s queue with what [transform] makes of it. The new one is on disk when this returns. */
    private suspend fun updateQueue(
        acct: Account,
        transform: (List<NavidromePlaylistOp>) -> List<NavidromePlaylistOp>
    ) = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            val before = store.ops(acct.storageId)
            val after = transform(before)
            if (after == before) return@withLock
            store.setOps(acct.storageId, after)
            ((before - after.toSet()) + (after - before.toSet())).mapNotNullTo(HashSet()) { it.playlistId }
                .forEach { editRevisions.merge("${acct.id}/$it", 1L, Long::plus) }
        }
    }

    private suspend fun updateQueuedCreate(
        acct: Account,
        op: NavidromePlaylistOp.Create,
        transform: (NavidromePlaylistOp.Create) -> NavidromePlaylistOp.Create
    ) = updateQueue(acct) { queue -> queue.updateCreate(op.pendingAppPlaylistId, transform) }

    /** Turns a playlist its server won't take into a local one, which stays editable and is backed up. */
    private suspend fun keepOnDevice(pendingAppPlaylistId: String) {
        val name = findAppPlaylist(pendingAppPlaylistId)?.name ?: return
        val kept = editMutex.withLock {
            playlistPreferencesRepository.rekeyPlaylist(
                pendingAppPlaylistId,
                // Always the same one, so an interrupted move goes on where it stopped.
                UUID.nameUUIDFromBytes(pendingAppPlaylistId.toByteArray()).toString(),
                LOCAL_PLAYLIST_SOURCE
            )
        }
        if (kept) _playlistsKeptLocally.trySend(name)
    }

    private suspend fun execute(acct: Account, op: NavidromePlaylistOp): Outcome = when (op) {
        is NavidromePlaylistOp.Create -> create(acct, op)
        is NavidromePlaylistOp.Rename -> {
            acct.api.updatePlaylist(op.playlistId, name = op.name).getOrThrow()
            navidromeDao.getPlaylistById(acct.id, op.playlistId)?.let { navidromeDao.insertPlaylist(it.copy(name = op.name)) }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.AddSongs -> {
            val missing = missingServerSongs(serverSongIds(acct, op.playlistId), op.songIds)
            if (missing.isNotEmpty()) acct.api.updatePlaylist(op.playlistId, songIdsToAdd = missing).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveSongs -> {
            val indexes = navidromeRemovalIndexes(serverSongIds(acct, op.playlistId), op.songIds)
            if (indexes.isNotEmpty()) {
                acct.api.updatePlaylist(op.playlistId, songIndexesToRemove = indexes).getOrThrow()
            }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveCopies -> {
            val indexes = removedCopyIndexes(serverSongIds(acct, op.playlistId), op)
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
        if (op.sent != null && op.createdId != null) return finishCreate(acct, op, op.sent, op.createdId)
        val local = findAppPlaylist(op.pendingAppPlaylistId) ?: return Outcome.Dropped(null, null)
        val listed = serverPlaylists(acct)
        val leftBehind = op.sent?.let { findSentPlaylist(acct, it, listed) }
        val sent: NavidromePlaylistOp.SentPlaylist
        val createdId: String
        if (op.sent != null && leftBehind != null) {
            sent = op.sent
            createdId = leftBehind.id
        } else {
            val serverIds = resolveServerSongIds(acct, local.songIds)
            sent = NavidromePlaylistOp.SentPlaylist(
                name = local.name,
                songIds = local.songIds.mapNotNull(serverIds::get),
                existingIds = listed.filter { it.name == local.name }.map { it.id }
            )
            // Recorded first: the server may take the request without its answer arriving.
            updateQueuedCreate(acct, op) { it.copy(sent = sent) }
            createdId = (
                acct.api.createPlaylist(sent.name, sent.songIds).getOrThrow()
                    ?: findCreatedPlaylist(acct, sent, serverPlaylists(acct))
                    ?: return Outcome.Dropped(null, IOException("The server didn't list the playlist it created"))
                ).id
        }
        // Recorded before the app playlist moves, so whatever interrupts that, the next attempt goes on with it.
        updateQueuedCreate(acct, op) { it.copy(sent = sent, createdId = createdId) }
        // Switched off or removed meanwhile; a switched-off account goes on later.
        if (!acct.repository.isLoggedIn) return Outcome.Retry
        return finishCreate(acct, op, sent, createdId)
    }

    /**
     * Moves the app playlist to [createdId], the server's playlist made of [sent], and queues the
     * edits made since in place of [op]. Can be repeated after an interruption at any point.
     */
    private suspend fun finishCreate(
        acct: Account,
        op: NavidromePlaylistOp.Create,
        sent: NavidromePlaylistOp.SentPlaylist,
        createdId: String
    ): Outcome = editMutex.withLock {
        if (store.ops(acct.storageId).none { it.isSameOpAs(op) }) {
            // Deleted here while the request ran.
            appendOps(acct, listOf(NavidromePlaylistOp.Delete(createdId)))
            return@withLock Outcome.Applied(null)
        }
        val appPlaylistId = acct.appPlaylistId(createdId)
        // False when an earlier attempt already moved it.
        playlistPreferencesRepository.rekeyPlaylist(op.pendingAppPlaylistId, appPlaylistId, PLAYLIST_SOURCE)
        navidromeDao.insertPlaylist(
            NavidromePlaylistEntity(
                accountId = acct.id,
                id = createdId,
                name = sent.name,
                comment = null,
                owner = null,
                coverArtId = null,
                songCount = sent.songIds.size,
                duration = 0L,
                public = false,
                lastSyncTime = System.currentTimeMillis()
            )
        )
        val edits = findAppPlaylist(appPlaylistId)?.let { current ->
            val serverIds = resolveServerSongIds(acct, current.songIds)
            navidromePlaylistEditOps(
                playlistId = createdId,
                beforeName = sent.name,
                before = sent.songIds,
                afterName = current.name,
                after = current.songIds.mapNotNull(serverIds::get)
            )
        }.orEmpty()
        updateQueue(acct) { queue ->
            edits.fold(queue.filterNot { it.isSameOpAs(op) }) { ops, edit -> ops.plusCoalesced(edit) }
        }
        Outcome.Applied(createdId)
    }

    private suspend fun serverPlaylists(acct: Account): List<NavidromePlaylist> =
        NavidromeResponseParser.parsePlaylists(acct.api.getPlaylists().getOrThrow())

    /**
     * The playlist an earlier attempt to create [sent] left on the server, if it got that far. None
     * when several could be it: a second copy does less harm than changing someone's playlist.
     */
    private suspend fun findSentPlaylist(
        acct: Account,
        sent: NavidromePlaylistOp.SentPlaylist,
        listed: List<NavidromePlaylist>
    ): NavidromePlaylist? =
        newPlaylistsNamed(acct, sent, listed).filter { serverSongIds(acct, it.id) == sent.songIds }.singleOrNull()

    /** The playlist just created of [sent], for servers that don't return it. */
    private suspend fun findCreatedPlaylist(
        acct: Account,
        sent: NavidromePlaylistOp.SentPlaylist,
        listed: List<NavidromePlaylist>
    ): NavidromePlaylist? =
        newPlaylistsNamed(acct, sent, listed).singleOrNull() ?: findSentPlaylist(acct, sent, listed)

    private fun newPlaylistsNamed(
        acct: Account,
        sent: NavidromePlaylistOp.SentPlaylist,
        listed: List<NavidromePlaylist>
    ): List<NavidromePlaylist> =
        listed.filter { it.name == sent.name && it.id !in sent.existingIds && acct.owns(it.owner) }

    private suspend fun serverSongIds(acct: Account, playlistId: String): List<String> =
        acct.api.getPlaylist(playlistId).getOrThrow().second.map { it.optString("id") }

    /**
     * The app playlist under exactly this id: a creation that finds its playlist moved on already
     * has nothing left to do.
     */
    private suspend fun findAppPlaylist(appPlaylistId: String): Playlist? =
        playlistPreferencesRepository.getPlaylistsOnce(listOf(appPlaylistId)).firstOrNull()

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

private fun NavidromePlaylistOp.isCreationOf(appPlaylistId: String): Boolean =
    this is NavidromePlaylistOp.Create && pendingAppPlaylistId == appPlaylistId

/** Whether a refused creation may still work later: some servers answer like this while they start or scan. */
private fun isTemporaryCreateRefusal(error: Throwable): Boolean = when (error) {
    is HttpStatusException -> error.status == 404
    is SubsonicException -> error.code == SubsonicErrorCode.GENERIC
    else -> false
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
