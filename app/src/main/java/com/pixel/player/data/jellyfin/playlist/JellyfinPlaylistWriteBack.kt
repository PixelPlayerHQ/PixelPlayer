package com.pixel.player.data.jellyfin.playlist

import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.model.JellyfinPlaylist
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.playlist.LOCAL_PLAYLIST_SOURCE
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp
import com.pixel.player.data.navidrome.playlist.isSameOpAs
import com.pixel.player.data.navidrome.playlist.mergeServerPlaylistOrder
import com.pixel.player.data.navidrome.playlist.missingServerSongs
import com.pixel.player.data.navidrome.playlist.navidromePlaylistEditOps
import com.pixel.player.data.navidrome.playlist.plusCoalesced
import com.pixel.player.data.navidrome.playlist.removedCopyIndexes
import com.pixel.player.data.navidrome.playlist.updateCreate
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import com.pixel.player.data.network.jellyfin.JellyfinPlaylistEntry
import com.pixel.player.data.network.jellyfin.JellyfinPlaylistNotReplaceableException
import com.pixel.player.data.network.jellyfin.JellyfinResponseParser
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.di.AppScope
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules [JellyfinPlaylistWriteBack.flush] for later, once the network is available. */
interface JellyfinPlaylistRetryScheduler {
    fun scheduleRetry()
    fun cancel()
}

/**
 * Sends the user's playlist edits on Jellyfin playlists to the server.
 *
 * Every edit is first applied to the app playlist, then queued per account and sent in order. A
 * failure the server may get over (no network, HTTP 5xx/429, an expired session) keeps the op
 * queued and schedules a retry; a refusal drops it, and the playlist is reloaded from the server
 * so the app shows what the server has. A playlist the server refuses to create stays as a local
 * one ([playlistsKeptLocally]).
 *
 * An answer can get lost after the server took a change, so sending any op twice must do no harm.
 *
 * Jellyfin doesn't list a playlist's owner or share rights with the playlist, so a playlist only
 * becomes read-only here once the server refuses a change with HTTP 403 (a playlist another user
 * shared without edit rights, or opened to everyone). From then on [canEdit] is false for it.
 */
@Singleton
class JellyfinPlaylistWriteBack @Inject constructor(
    private val api: JellyfinApiService,
    private val jellyfinDao: JellyfinDao,
    private val musicDao: MusicDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val repository: Lazy<JellyfinRepository>,
    private val store: JellyfinPlaylistWriteBackStore,
    private val retryScheduler: JellyfinPlaylistRetryScheduler,
    @AppScope private val appScope: CoroutineScope
) {
    enum class FlushResult { DONE, RETRY }

    private sealed interface Outcome {
        /** The server has the change; [playlistId] is reloaded once nothing else is queued for it. */
        data class Applied(val playlistId: String?) : Outcome
        data class Deleted(val playlistId: String) : Outcome
        data class Dropped(val op: NavidromePlaylistOp, val error: Throwable?) : Outcome
        data object Retry : Outcome
    }

    /** What a flush leaves to do once it no longer holds the queue. */
    private class FlushWork {
        val reload = LinkedHashSet<String>()
        val deleted = HashSet<String>()
        var restorePlaylists = false
    }

    @Volatile
    private var account: String? = null
    private val _isAvailable = MutableStateFlow(false)
    private val _readOnlyPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    private val queueMutex = Mutex()
    private val flushMutex = Mutex()

    /**
     * Held while an app playlist is edited together with its queue, and while a playlist moves from
     * its pending id to the one it keeps, so neither misses what the other changed.
     */
    private val editMutex = Mutex()

    private val _playlistsKeptLocally = Channel<String>(Channel.BUFFERED)

    /** Names of playlists the server refused to create, to tell the user once (one collector gets each). */
    val playlistsKeptLocally: Flow<String> = _playlistsKeptLocally.receiveAsFlow()

    /** Whether a Jellyfin account is connected, so Jellyfin playlists can be created. */
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    /** App playlist ids of the Jellyfin playlists this account can't edit. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = _readOnlyPlaylistIds.asStateFlow()

    /**
     * Called by [JellyfinRepository] on start-up and after a login with the account's Jellyfin user
     * id (null when logged out), which unlike the server's address never changes.
     */
    fun onLoggedIn(userId: String?) {
        val newAccount = userId?.takeIf { it.isNotBlank() }?.let(::storageIdOf)
        account = newAccount
        _isAvailable.value = newAccount != null
        _readOnlyPlaylistIds.value = newAccount
            ?.let { store.readOnlyPlaylistIds(it).mapTo(HashSet(), ::appPlaylistId) }
            .orEmpty()
        if (newAccount != null && store.ops(newAccount).isNotEmpty()) retryScheduler.scheduleRetry()
    }

    /**
     * Returns once no change of a signed-out account is being sent any more. Until then another
     * account must not sign in, or the rest of that change would go out in its name.
     */
    suspend fun awaitIdle() = flushMutex.withLock { }

    /**
     * Forgets the queued changes of [userId] (by default the signed-in account) and removes app
     * playlists that never reached its server.
     */
    suspend fun onLoggedOut(userId: String? = null) {
        val loggedOut = userId?.let(::storageIdOf) ?: account ?: return
        account = null
        _isAvailable.value = false
        _readOnlyPlaylistIds.value = emptySet()
        retryScheduler.cancel()
        queueMutex.withLock { store.clear(loggedOut) }
        playlistPreferencesRepository.getPlaylistRowsOnce()
            .filter { isPendingPlaylist(it.id) }
            .forEach { playlistPreferencesRepository.deletePlaylist(it.id) }
    }

    fun isServerPlaylist(appPlaylistId: String): Boolean = appPlaylistId.startsWith(APP_PLAYLIST_PREFIX)

    /** False for Jellyfin playlists the server won't let this account change; true for every other playlist. */
    fun canEdit(appPlaylistId: String): Boolean = appPlaylistId !in _readOnlyPlaylistIds.value

    /** Id for a new app playlist that [enqueueCreate] then creates on the server. */
    fun newPendingPlaylistId(): String = "$PENDING_PREFIX${UUID.randomUUID()}"

    /** Queues the server creation of the app playlist [pendingAppPlaylistId] (from [newPendingPlaylistId]). */
    suspend fun enqueueCreate(pendingAppPlaylistId: String) {
        require(isPendingPlaylist(pendingAppPlaylistId))
        enqueue(listOf(NavidromePlaylistOp.Create(pendingAppPlaylistId)))
    }

    /** The subset of [appSongIds] that are songs of the Jellyfin server, in order. */
    suspend fun serverSongsOnly(appSongIds: List<String>): List<String> {
        val serverIds = resolveServerSongIds(appSongIds)
        return appSongIds.filter { it in serverIds }
    }

    /**
     * Runs [edit], a change to app playlists, and queues the matching server ops for the Jellyfin
     * playlists among [appPlaylistIds] (every Jellyfin playlist when null).
     *
     * Songs that aren't on the server can't be in a Jellyfin playlist: the ones [edit] added are
     * taken back out locally.
     *
     * @return how many songs were taken back out.
     */
    suspend fun trackEdits(appPlaylistIds: Collection<String>?, edit: suspend () -> Unit): Int =
        editMutex.withLock {
            // A playlist can have got its server id since the caller read it.
            trackEditsLocked(appPlaylistIds?.map { playlistPreferencesRepository.currentPlaylistId(it) }?.distinct(), edit)
        }

    private suspend fun trackEditsLocked(appPlaylistIds: List<String>?, edit: suspend () -> Unit): Int {
        if (account == null) {
            edit()
            return 0
        }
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

        val serverIds = resolveServerSongIds(changed.flatMap { (old, new) -> old.songIds + new.songIds })
        var takenOut = 0
        val ops = mutableListOf<NavidromePlaylistOp>()
        changed.forEach { (old, new) ->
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
        enqueue(ops)
        return takenOut
    }

    /**
     * Runs [save], which writes [serverPlaylistId] as the server has it over the app playlist,
     * unless changes made here still wait to be sent. No edit is under way meanwhile, so none gets
     * lost and none is mistaken for a change the server made.
     */
    suspend fun saveFromServer(serverPlaylistId: String, save: suspend () -> Unit) = editMutex.withLock {
        if (!hasPendingChanges(serverPlaylistId)) save()
    }

    /**
     * Deletes the Jellyfin playlists behind [appPlaylistIds] here and on the server.
     *
     * @return the ones that stay because they are read-only for this account.
     */
    suspend fun deletePlaylists(appPlaylistIds: Collection<String>): List<String> {
        val onServer = editMutex.withLock {
            // Read under the lock: a playlist being created gets another id while this waits for it.
            val (onServer, onDevice) = appPlaylistIds.map { playlistPreferencesRepository.currentPlaylistId(it) }
                .partition { serverPlaylistId(it) != null }
            onDevice.forEach { deletePlaylistOnDevice(it) }
            onServer
        }
        val (deletable, kept) = onServer.partition(::canEdit)
        if (deletable.isNotEmpty()) repository.get().deletePlaylists(deletable.mapNotNull(::serverPlaylistId))
        return kept
    }

    /** Deletes a playlist the server doesn't have, with its queued creation. Call with [editMutex] held. */
    private suspend fun deletePlaylistOnDevice(appPlaylistId: String) {
        account?.let { acct ->
            val creation = queueMutex.withLock {
                val queue = store.ops(acct)
                queue.filterIsInstance<NavidromePlaylistOp.Create>().find { it.pendingAppPlaylistId == appPlaylistId }
                    ?.also { store.setOps(acct, queue - it) }
            }
            // The server made it already, only the app's copy hadn't moved to the new id.
            creation?.createdId?.let { enqueue(listOf(NavidromePlaylistOp.Delete(it))) }
        }
        playlistPreferencesRepository.deletePlaylist(appPlaylistId)
    }

    /**
     * Queues the server deletion of [serverPlaylistIds]; [JellyfinRepository.deletePlaylists] calls
     * this before deleting its copies.
     *
     * @return the ones queued; the others are read-only for this account and must stay.
     */
    suspend fun enqueueDeletes(serverPlaylistIds: Collection<String>): List<String> {
        val deletable = serverPlaylistIds.filter { canEdit(appPlaylistId(it)) }
        enqueue(deletable.map(NavidromePlaylistOp::Delete))
        return deletable
    }

    /** Forgets read-only marks of playlists that are gone from the server ([serverPlaylistIds] are the ones left). */
    fun onServerPlaylistsSynced(serverPlaylistIds: Set<String>) {
        val acct = account ?: return
        val readOnly = store.readOnlyPlaylistIds(acct)
        val kept = readOnly.filterTo(HashSet()) { it in serverPlaylistIds }
        if (kept.size == readOnly.size) return
        store.setReadOnlyPlaylistIds(acct, kept)
        _readOnlyPlaylistIds.value = kept.mapTo(HashSet(), ::appPlaylistId)
    }

    /** Whether changes to [serverPlaylistId] still wait to be sent; a sync must not overwrite them. */
    fun hasPendingChanges(serverPlaylistId: String): Boolean =
        account?.let { acct -> store.ops(acct).any { it.playlistId == serverPlaylistId } } == true

    /** Playlists deleted here whose deletion hasn't reached the server; a sync must not bring them back. */
    fun pendingDeletes(): Set<String> = account
        ?.let { acct -> store.ops(acct).filterIsInstance<NavidromePlaylistOp.Delete>().mapTo(HashSet()) { it.playlistId } }
        .orEmpty()

    /** Sends every queued op, in order, stopping at the first one to retry later. */
    suspend fun flush(): FlushResult {
        val work = FlushWork()
        val acct = account
        val result = flushMutex.withLock { sendQueued(work) }
        if (account != acct) return result
        // Reloads go through the repository's own sync, which flushes first: so outside the lock.
        if (work.restorePlaylists) repository.get().syncPlaylists()
        val toReload = work.reload.filterNot { it in work.deleted || hasPendingChanges(it) }
        if (toReload.isNotEmpty()) {
            toReload.forEach { playlistId -> repository.get().syncPlaylistSongs(playlistId) }
            repository.get().syncUnifiedLibrarySongsFromJellyfinIfChanged()
        }
        return result
    }

    private suspend fun sendQueued(work: FlushWork): FlushResult {
        val acct = account ?: return FlushResult.DONE
        while (account == acct) {
            val op = queueMutex.withLock { store.ops(acct).firstOrNull() } ?: break
            val outcome = try {
                execute(acct, op)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isRetryableJellyfinWriteBackFailure(e)) Outcome.Retry else Outcome.Dropped(op, e)
            }
            when (outcome) {
                Outcome.Retry -> {
                    Timber.w("JellyfinPlaylists: %s failed, retrying later", op::class.simpleName)
                    return FlushResult.RETRY
                }
                is Outcome.Applied -> outcome.playlistId?.let(work.reload::add)
                is Outcome.Deleted -> work.deleted += outcome.playlistId
                is Outcome.Dropped -> onDropped(acct, outcome, work)
            }
            queueMutex.withLock {
                val queue = store.ops(acct)
                val index = queue.indexOfFirst { it.isSameOpAs(op) }
                if (index >= 0) store.setOps(acct, queue.toMutableList().apply { removeAt(index) })
            }
        }
        return FlushResult.DONE
    }

    private suspend fun onDropped(acct: String, dropped: Outcome.Dropped, work: FlushWork) {
        val op = dropped.op
        Timber.w(dropped.error, "JellyfinPlaylists: server refused %s", op::class.simpleName)
        if (op is NavidromePlaylistOp.Create) {
            keepOnDevice(op.pendingAppPlaylistId)
            return
        }
        val playlistId = op.playlistId ?: return
        if (op is NavidromePlaylistOp.Delete) {
            // The server still has the playlist, so it comes back. Only its owner may delete one
            // others can edit, so this doesn't make it read-only.
            work.restorePlaylists = true
        } else if ((dropped.error as? JellyfinHttpException)?.statusCode == HTTP_FORBIDDEN) {
            // The rest of this playlist's queue would be refused the same way.
            queueMutex.withLock {
                store.setOps(acct, store.ops(acct).filterNot { it.playlistId == playlistId && it != op })
            }
            val readOnly = store.readOnlyPlaylistIds(acct) + playlistId
            store.setReadOnlyPlaylistIds(acct, readOnly)
            _readOnlyPlaylistIds.value = readOnly.mapTo(HashSet(), ::appPlaylistId)
        }
        work.reload += playlistId
    }

    private fun requestFlush() {
        appScope.launch {
            if (flush() == FlushResult.RETRY) retryScheduler.scheduleRetry()
        }
    }

    private suspend fun enqueue(ops: List<NavidromePlaylistOp>) {
        if (appendOps(ops)) requestFlush()
    }

    private suspend fun appendOps(ops: List<NavidromePlaylistOp>): Boolean {
        val acct = account ?: return false
        val readOnly = store.readOnlyPlaylistIds(acct)
        val accepted = ops.filter { it.playlistId == null || it.playlistId !in readOnly }
        if (accepted.isEmpty()) return false
        queueMutex.withLock {
            store.setOps(acct, accepted.fold(store.ops(acct)) { queue, op -> queue.plusCoalesced(op) })
        }
        return true
    }

    private suspend fun updateQueuedCreate(
        acct: String,
        op: NavidromePlaylistOp.Create,
        transform: (NavidromePlaylistOp.Create) -> NavidromePlaylistOp.Create
    ) = queueMutex.withLock {
        store.setOps(acct, store.ops(acct).updateCreate(op.pendingAppPlaylistId, transform))
    }

    /** Turns a playlist the server won't take into a local one, which stays editable and is backed up. */
    private suspend fun keepOnDevice(pendingAppPlaylistId: String) {
        val name = findAppPlaylist(pendingAppPlaylistId)?.name ?: return
        val kept = editMutex.withLock {
            playlistPreferencesRepository.rekeyPlaylist(
                pendingAppPlaylistId,
                UUID.randomUUID().toString(),
                LOCAL_PLAYLIST_SOURCE
            )
        }
        if (kept) _playlistsKeptLocally.trySend(name)
    }

    private suspend fun execute(acct: String, op: NavidromePlaylistOp): Outcome = when (op) {
        is NavidromePlaylistOp.Create -> create(acct, op)
        is NavidromePlaylistOp.Rename -> {
            api.renamePlaylist(op.playlistId, op.name).getOrThrow()
            jellyfinDao.getPlaylistById(op.playlistId)?.let { jellyfinDao.insertPlaylist(it.copy(name = op.name)) }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.AddSongs -> {
            val missing = missingServerSongs(serverSongIds(op.playlistId), op.songIds)
            if (missing.isNotEmpty()) api.addToPlaylist(op.playlistId, missing).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveSongs -> {
            val remove = op.songIds.toHashSet()
            val entryIds = serverEntries(op.playlistId).filter { it.itemId in remove }.map { it.entryId }
            if (entryIds.isNotEmpty()) api.removeFromPlaylist(op.playlistId, entryIds).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveCopies -> {
            val entries = serverEntries(op.playlistId)
            val songIds = entries.map { it.itemId }
            val removed = removedCopyIndexes(songIds, op).toHashSet()
            if (removed.isNotEmpty()) {
                if (entries.shareIds()) {
                    val left = songIds.filterIndexed { index, _ -> index !in removed }
                    api.replacePlaylistItems(op.playlistId, songIds, left).getOrThrow()
                } else {
                    api.removeFromPlaylist(op.playlistId, removed.map { entries[it].entryId }).getOrThrow()
                }
            }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Reorder -> {
            val entries = serverEntries(op.playlistId)
            if (entries.shareIds()) {
                val songIds = entries.map { it.itemId }
                val ordered = mergeServerPlaylistOrder(songIds, op.songIds)
                if (ordered != songIds) api.replacePlaylistItems(op.playlistId, songIds, ordered).getOrThrow()
            } else {
                jellyfinPlaylistMoves(entries, op.songIds).forEach { (entryId, newIndex) ->
                    api.movePlaylistItem(op.playlistId, entryId, newIndex).getOrThrow()
                }
            }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Delete -> {
            api.deleteItem(op.playlistId).onFailure { error ->
                if ((error as? JellyfinHttpException)?.statusCode != HTTP_NOT_FOUND) throw error
            }
            Outcome.Deleted(op.playlistId)
        }
    }

    private suspend fun create(acct: String, op: NavidromePlaylistOp.Create): Outcome {
        if (op.sent != null && op.createdId != null) return finishCreate(acct, op, op.sent, op.createdId)

        val local = findAppPlaylist(op.pendingAppPlaylistId) ?: return Outcome.Applied(null)
        val leftBehindId = op.sent?.let { findSentPlaylist(it) }
        val sent: NavidromePlaylistOp.SentPlaylist
        val createdId: String
        if (op.sent != null && leftBehindId != null) {
            sent = op.sent
            createdId = leftBehindId
        } else {
            val serverIds = resolveServerSongIds(local.songIds)
            sent = NavidromePlaylistOp.SentPlaylist(
                name = local.name,
                songIds = local.songIds.mapNotNull(serverIds::get),
                // As the server has them now: one made elsewhere since the last sync isn't ours.
                existingIds = serverPlaylists().filter { it.name == local.name }.map { it.id }
            )
            // Recorded first: the server may take the request without its answer arriving.
            updateQueuedCreate(acct, op) { it.copy(sent = sent) }
            createdId = api.createPlaylist(sent.name, sent.songIds).getOrThrow()
                ?: findSentPlaylist(sent)
                ?: return Outcome.Dropped(op, IOException("The server didn't list the playlist it created"))
        }
        // Recorded before the playlist moves to its server id, where only this leads to it if the
        // process ends before the edits made since are queued.
        updateQueuedCreate(acct, op) { it.copy(sent = sent, createdId = createdId) }
        return finishCreate(acct, op, sent, createdId)
    }

    /**
     * Moves the app playlist of [op] to [createdId], which the server gave it, and queues the edits
     * made since [sent]. Can be repeated from any point it was interrupted at.
     */
    private suspend fun finishCreate(
        acct: String,
        op: NavidromePlaylistOp.Create,
        sent: NavidromePlaylistOp.SentPlaylist,
        createdId: String
    ): Outcome {
        return editMutex.withLock {
            // Logging out removed the pending playlist along with its queue.
            if (account != acct) return@withLock Outcome.Applied(null)
            if (queueMutex.withLock { store.ops(acct).none { it.isSameOpAs(op) } }) {
                // Deleted here while the request ran.
                appendOps(listOf(NavidromePlaylistOp.Delete(createdId)))
                return@withLock Outcome.Applied(null)
            }
            // Finds nothing to move when it already did before an interruption.
            playlistPreferencesRepository.rekeyPlaylist(op.pendingAppPlaylistId, appPlaylistId(createdId), PLAYLIST_SOURCE)
            jellyfinDao.insertPlaylist(
                JellyfinPlaylistEntity(
                    id = createdId,
                    name = sent.name,
                    songCount = sent.songIds.size,
                    duration = 0L,
                    lastSyncTime = System.currentTimeMillis()
                )
            )
            val edits = findAppPlaylist(appPlaylistId(createdId))?.let { current ->
                val serverIds = resolveServerSongIds(current.songIds)
                navidromePlaylistEditOps(
                    playlistId = createdId,
                    beforeName = sent.name,
                    before = sent.songIds,
                    afterName = current.name,
                    after = current.songIds.mapNotNull(serverIds::get)
                )
            }.orEmpty()
            // One write puts them in the place of the creation, and of edits queued since it was
            // interrupted, which they include.
            queueMutex.withLock {
                store.setOps(acct, edits + store.ops(acct).filterNot { it.playlistId == createdId })
            }
            Outcome.Applied(createdId)
        }
    }

    /**
     * Id of the playlist a request to create [sent] left on the server, if it got that far. Null
     * also when several could be it: a second copy does less harm than taking over someone's playlist.
     */
    private suspend fun findSentPlaylist(sent: NavidromePlaylistOp.SentPlaylist): String? =
        serverPlaylists()
            .filter { it.name == sent.name && it.id !in sent.existingIds }
            .filter { serverSongIds(it.id) == sent.songIds }
            .singleOrNull()
            ?.id

    private suspend fun serverPlaylists(): List<JellyfinPlaylist> =
        JellyfinResponseParser.parsePlaylists(api.getPlaylists().getOrThrow())

    private suspend fun serverSongIds(playlistId: String): List<String> = serverEntries(playlistId).map { it.itemId }

    private suspend fun serverEntries(playlistId: String): List<JellyfinPlaylistEntry> =
        api.getPlaylistEntries(playlistId).getOrThrow()

    /**
     * The playlist stored under exactly this id. A pending playlist that already moved to its server
     * id must not be found by its old one: [create] would send it again.
     */
    private suspend fun findAppPlaylist(appPlaylistId: String): Playlist? =
        playlistPreferencesRepository.getPlaylistsOnce(listOf(appPlaylistId)).firstOrNull()

    /** App song id → Jellyfin item id, for the [appSongIds] that are Jellyfin songs. */
    private suspend fun resolveServerSongIds(appSongIds: Collection<String>): Map<String, String> {
        val result = HashMap<String, String>()
        val unifiedIds = LinkedHashSet<Long>()
        appSongIds.forEach { appId ->
            if (appId.startsWith(DIRECT_SONG_ID_PREFIX)) {
                // `jellyfin_<cache row id>` and `jellyfin_search_<id>`; Jellyfin ids hold no underscore.
                appId.substringAfterLast('_').takeIf { it.isNotEmpty() }?.let { result[appId] = it }
            } else {
                // Server songs have negative unified ids; MediaStore songs are never looked up.
                appId.toLongOrNull()?.takeIf { it < 0 }?.let(unifiedIds::add)
            }
        }
        unifiedIds.chunked(ID_LOOKUP_CHUNK).forEach { chunk ->
            musicDao.getSongsByIdsListSimple(chunk).forEach { song ->
                song.contentUriString.takeIf { it.startsWith(CONTENT_URI_PREFIX) }
                    ?.removePrefix(CONTENT_URI_PREFIX)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { result[song.id.toString()] = it }
            }
        }
        return result
    }

    /** Hashes the user id so the stored keys don't carry it. */
    private fun storageIdOf(userId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(userId.toByteArray(Charsets.UTF_8))
            .take(STORAGE_ID_BYTES)
            .joinToString("") { "%02x".format(it) }

    private fun isPendingPlaylist(appPlaylistId: String): Boolean = isPendingPlaylistId(appPlaylistId)

    private fun serverPlaylistId(appPlaylistId: String): String? =
        appPlaylistId.takeIf { isServerPlaylist(it) && !isPendingPlaylist(it) }?.removePrefix(APP_PLAYLIST_PREFIX)

    companion object {
        /** Same prefix [JellyfinRepository] gives the app copies of server playlists. */
        const val APP_PLAYLIST_PREFIX = "jellyfin_playlist:"
        const val PLAYLIST_SOURCE = "JELLYFIN"
        private const val PENDING_PREFIX = "${APP_PLAYLIST_PREFIX}pending-"

        private const val DIRECT_SONG_ID_PREFIX = "jellyfin_"
        private const val CONTENT_URI_PREFIX = "jellyfin://"
        private const val ID_LOOKUP_CHUNK = 500
        private const val STORAGE_ID_BYTES = 16
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404

        fun appPlaylistId(serverPlaylistId: String): String = "$APP_PLAYLIST_PREFIX$serverPlaylistId"

        /** Whether [appPlaylistId] is a playlist still waiting to be created on the server. */
        fun isPendingPlaylistId(appPlaylistId: String): Boolean = appPlaylistId.startsWith(PENDING_PREFIX)
    }
}

/**
 * Whether a failed playlist change may work later (keep it queued) rather than being a refusal
 * (drop it). An expired session (401) is kept: the user can sign in again.
 */
internal fun isRetryableJellyfinWriteBackFailure(error: Throwable): Boolean = when (error) {
    is JellyfinHttpException -> error.statusCode == 401 || error.statusCode == 408 ||
        error.statusCode == 429 || error.statusCode >= 500
    is JellyfinPlaylistNotReplaceableException -> false
    else -> true
}

/** Whether an entry id stands for several entries, so that the server's calls for one can hit another. */
private fun List<JellyfinPlaylistEntry>.shareIds(): Boolean = distinctBy { it.entryId }.size < size

/**
 * The `Move` calls, as (entry id, new index) pairs in call order, that put the playlist [entries]
 * in the order of [desiredOrder] (song ids, see [mergeServerPlaylistOrder]). Entries that are
 * already in order relative to each other (the longest such run) stay put, so dragging one song
 * costs one call. Each index is the entry's final position, as Jellyfin's `Move` takes it. Every
 * entry needs an id of its own.
 */
internal fun jellyfinPlaylistMoves(
    entries: List<JellyfinPlaylistEntry>,
    desiredOrder: List<String>
): List<Pair<String, Int>> {
    val currentItems = entries.map { it.itemId }
    val targetItems = mergeServerPlaylistOrder(currentItems, desiredOrder)
    if (targetItems == currentItems) return emptyList()

    // The k-th copy of a song in the target order is its k-th entry on the server.
    val entriesByItem = HashMap<String, ArrayDeque<Int>>()
    entries.forEachIndexed { index, entry -> entriesByItem.getOrPut(entry.itemId) { ArrayDeque() }.addLast(index) }
    val target = targetItems.map { entriesByItem.getValue(it).removeFirst() }
    val kept = longestIncreasingRun(target)

    val working = entries.indices.toMutableList()
    val moves = ArrayList<Pair<String, Int>>()
    target.forEachIndexed { position, entryIndex ->
        if (position in kept) return@forEachIndexed
        val from = working.indexOf(entryIndex)
        working.removeAt(from)
        // Right behind its predecessor, which is already where the target order wants it.
        val to = if (position == 0) 0 else working.indexOf(target[position - 1]) + 1
        working.add(to, entryIndex)
        if (to != from) moves += entries[entryIndex].entryId to to
    }
    return moves
}

/** Positions in [values] of one longest strictly increasing subsequence. */
private fun longestIncreasingRun(values: List<Int>): Set<Int> {
    val tailPositions = ArrayList<Int>()
    val previous = IntArray(values.size) { -1 }
    values.forEachIndexed { position, value ->
        var low = 0
        var high = tailPositions.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (values[tailPositions[mid]] < value) low = mid + 1 else high = mid
        }
        if (low > 0) previous[position] = tailPositions[low - 1]
        if (low == tailPositions.size) tailPositions += position else tailPositions[low] = position
    }
    val run = HashSet<Int>()
    var position = tailPositions.lastOrNull() ?: -1
    while (position >= 0) {
        run += position
        position = previous[position]
    }
    return run
}
