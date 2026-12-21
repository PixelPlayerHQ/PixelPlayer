package com.lostf1sh.pixelplayeross.data.jellyfin.playlist

import com.lostf1sh.pixelplayeross.data.database.JellyfinDao
import com.lostf1sh.pixelplayeross.data.database.JellyfinPlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.jellyfin.JellyfinRepository
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistOp
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.mergeServerPlaylistOrder
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.navidromePlaylistEditOps
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.plusCoalesced
import com.lostf1sh.pixelplayeross.data.network.jellyfin.JellyfinApiService
import com.lostf1sh.pixelplayeross.data.network.jellyfin.JellyfinHttpException
import com.lostf1sh.pixelplayeross.data.network.jellyfin.JellyfinPlaylistEntry
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.di.AppScope
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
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
 * so the app shows what the server has.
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

    /** Whether a Jellyfin account is connected, so Jellyfin playlists can be created. */
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    /** App playlist ids of the Jellyfin playlists this account can't edit. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = _readOnlyPlaylistIds.asStateFlow()

    /**
     * Called by [JellyfinRepository] on start-up and after a login, with its `server|userId`
     * account key (null when logged out).
     */
    fun onLoggedIn(accountKey: String?) {
        val newAccount = accountKey?.takeIf { it.isNotBlank() }?.let(::storageIdOf)
        account = newAccount
        _isAvailable.value = newAccount != null
        _readOnlyPlaylistIds.value = newAccount
            ?.let { store.readOnlyPlaylistIds(it).mapTo(HashSet(), ::appPlaylistId) }
            .orEmpty()
        if (newAccount != null && store.ops(newAccount).isNotEmpty()) retryScheduler.scheduleRetry()
    }

    /** Forgets the account's queued changes and removes app playlists that never reached its server. */
    suspend fun onLoggedOut() {
        val loggedOut = account ?: return
        account = null
        _isAvailable.value = false
        _readOnlyPlaylistIds.value = emptySet()
        retryScheduler.cancel()
        queueMutex.withLock { store.clear(loggedOut) }
        playlistPreferencesRepository.getPlaylistsOnce()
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
    suspend fun trackEdits(appPlaylistIds: Collection<String>?, edit: suspend () -> Unit): Int {
        if (account == null) {
            edit()
            return 0
        }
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

        val serverIds = resolveServerSongIds(changed.flatMap { (old, new) -> old.songIds + new.songIds })
        var takenOut = 0
        val ops = mutableListOf<NavidromePlaylistOp>()
        changed.forEach { (old, new) ->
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
        enqueue(ops)
        return takenOut
    }

    /**
     * Deletes the Jellyfin playlist behind [appPlaylistId] here and on the server.
     *
     * @return false when the playlist is read-only for this account, so nothing was deleted.
     */
    suspend fun deletePlaylist(appPlaylistId: String): Boolean {
        if (isPendingPlaylist(appPlaylistId)) {
            account?.let { acct ->
                queueMutex.withLock {
                    store.setOps(acct, store.ops(acct).filterNot {
                        it is NavidromePlaylistOp.Create && it.pendingAppPlaylistId == appPlaylistId
                    })
                }
            }
            playlistPreferencesRepository.deletePlaylist(appPlaylistId)
            return true
        }
        val serverPlaylistId = serverPlaylistId(appPlaylistId) ?: return false
        if (!canEdit(appPlaylistId)) return false
        repository.get().deletePlaylist(serverPlaylistId)
        return true
    }

    /**
     * Queues the server deletion of [serverPlaylistId]; [JellyfinRepository.deletePlaylist] calls
     * this before deleting its copy.
     *
     * @return false when the playlist is read-only for this account and must stay.
     */
    suspend fun enqueueDelete(serverPlaylistId: String): Boolean {
        if (!canEdit(appPlaylistId(serverPlaylistId))) return false
        enqueue(listOf(NavidromePlaylistOp.Delete(serverPlaylistId)))
        return true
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
        val result = flushMutex.withLock { sendQueued(work) }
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
                val index = queue.indexOf(op)
                if (index >= 0) store.setOps(acct, queue.toMutableList().apply { removeAt(index) })
            }
        }
        return FlushResult.DONE
    }

    private suspend fun onDropped(acct: String, dropped: Outcome.Dropped, work: FlushWork) {
        val op = dropped.op
        Timber.w(dropped.error, "JellyfinPlaylists: server refused %s", op::class.simpleName)
        if (op is NavidromePlaylistOp.Create) {
            // Creation was refused (e.g. HTTP 403/400): convert the pending playlist to a local
            // playlist so it is editable instead of staying an orphaned jellyfin_playlist:pending-*
            // entry whose edits are silently ignored.
            val pending = findAppPlaylist(op.pendingAppPlaylistId)
            if (pending != null) {
                playlistPreferencesRepository.updatePlaylist(
                    pending.copy(id = UUID.randomUUID().toString(), source = LOCAL_PLAYLIST_SOURCE)
                )
                playlistPreferencesRepository.deletePlaylist(op.pendingAppPlaylistId)
            }
            return
        }
        val playlistId = op.playlistId ?: return
        if ((dropped.error as? JellyfinHttpException)?.statusCode == HTTP_FORBIDDEN) {
            // The rest of this playlist's queue would be refused the same way.
            queueMutex.withLock {
                store.setOps(acct, store.ops(acct).filterNot { it.playlistId == playlistId && it != op })
            }
            val readOnly = store.readOnlyPlaylistIds(acct) + playlistId
            store.setReadOnlyPlaylistIds(acct, readOnly)
            _readOnlyPlaylistIds.value = readOnly.mapTo(HashSet(), ::appPlaylistId)
        }
        // A refused deletion brings the playlist back, as the server still has it.
        if (op is NavidromePlaylistOp.Delete) work.restorePlaylists = true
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

    private suspend fun execute(acct: String, op: NavidromePlaylistOp): Outcome = when (op) {
        is NavidromePlaylistOp.Create -> create(acct, op)
        is NavidromePlaylistOp.Rename -> {
            api.renamePlaylist(op.playlistId, op.name).getOrThrow()
            jellyfinDao.getPlaylistById(op.playlistId)?.let { jellyfinDao.insertPlaylist(it.copy(name = op.name)) }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.AddSongs -> {
            api.addToPlaylist(op.playlistId, op.songIds).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveSongs -> {
            val remove = op.songIds.toHashSet()
            val entryIds = serverEntries(op.playlistId).filter { it.itemId in remove }.map { it.entryId }
            if (entryIds.isNotEmpty()) api.removeFromPlaylist(op.playlistId, entryIds).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Reorder -> {
            jellyfinPlaylistMoves(serverEntries(op.playlistId), op.songIds).forEach { (entryId, newIndex) ->
                api.movePlaylistItem(op.playlistId, entryId, newIndex).getOrThrow()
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
        val pendingId = op.pendingAppPlaylistId
        val local = findAppPlaylist(pendingId) ?: return Outcome.Applied(null)
        val localServerIds = resolveServerSongIds(local.songIds)
        val sentSongs = local.songIds.mapNotNull(localServerIds::get)
        val createdId = api.createPlaylist(local.name, sentSongs).getOrThrow()
        if (createdId == null) {
            // Created, but the server didn't say under which id: the next sync brings it in.
            Timber.w("JellyfinPlaylists: server did not return the created playlist")
            playlistPreferencesRepository.deletePlaylist(pendingId)
            return Outcome.Applied(null)
        }

        jellyfinDao.insertPlaylist(
            JellyfinPlaylistEntity(
                id = createdId,
                name = local.name,
                songCount = sentSongs.size,
                duration = 0L,
                lastSyncTime = System.currentTimeMillis()
            )
        )
        // Re-key the app playlist to the server id, keeping edits made while the request ran.
        val current = findAppPlaylist(pendingId) ?: local
        playlistPreferencesRepository.updatePlaylist(
            current.copy(id = appPlaylistId(createdId), source = PLAYLIST_SOURCE)
        )
        playlistPreferencesRepository.deletePlaylist(pendingId)
        if (account == acct) {
            val currentServerIds = resolveServerSongIds(current.songIds)
            appendOps(
                navidromePlaylistEditOps(
                    playlistId = createdId,
                    beforeName = local.name,
                    before = sentSongs,
                    afterName = current.name,
                    after = current.songIds.mapNotNull(currentServerIds::get)
                )
            )
        }
        return Outcome.Applied(createdId)
    }

    private suspend fun serverEntries(playlistId: String): List<JellyfinPlaylistEntry> =
        api.getPlaylistEntries(playlistId).getOrThrow()

    private suspend fun findAppPlaylist(appPlaylistId: String): Playlist? =
        playlistPreferencesRepository.getPlaylistsOnce().find { it.id == appPlaylistId }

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

    /** Hashes the account key so the stored keys don't carry the server address or user id. */
    private fun storageIdOf(accountKey: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(accountKey.toByteArray(Charsets.UTF_8))
            .take(STORAGE_ID_BYTES)
            .joinToString("") { "%02x".format(it) }

    private fun isPendingPlaylist(appPlaylistId: String): Boolean = appPlaylistId.startsWith(PENDING_PREFIX)

    private fun serverPlaylistId(appPlaylistId: String): String? =
        appPlaylistId.takeIf { isServerPlaylist(it) && !isPendingPlaylist(it) }?.removePrefix(APP_PLAYLIST_PREFIX)

    companion object {
        /** Same prefix [JellyfinRepository] gives the app copies of server playlists. */
        const val APP_PLAYLIST_PREFIX = "jellyfin_playlist:"
        const val PLAYLIST_SOURCE = "JELLYFIN"
        private const val LOCAL_PLAYLIST_SOURCE = "LOCAL"
        private const val PENDING_PREFIX = "${APP_PLAYLIST_PREFIX}pending-"

        private const val DIRECT_SONG_ID_PREFIX = "jellyfin_"
        private const val CONTENT_URI_PREFIX = "jellyfin://"
        private const val ID_LOOKUP_CHUNK = 500
        private const val STORAGE_ID_BYTES = 16
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404

        fun appPlaylistId(serverPlaylistId: String): String = "$APP_PLAYLIST_PREFIX$serverPlaylistId"
    }
}

/**
 * Whether a failed playlist change may work later (keep it queued) rather than being a refusal
 * (drop it). An expired session (401) is kept: the user can sign in again.
 */
internal fun isRetryableJellyfinWriteBackFailure(error: Throwable): Boolean = when (error) {
    is JellyfinHttpException -> error.statusCode == 401 || error.statusCode == 408 ||
        error.statusCode == 429 || error.statusCode >= 500
    else -> true
}

/**
 * The `Move` calls, as (entry id, new index) pairs in call order, that put the playlist [entries]
 * in the order of [desiredOrder] (song ids, see [mergeServerPlaylistOrder]). Entries that are
 * already in order relative to each other (the longest such run) stay put, so dragging one song
 * costs one call. Each index is the entry's final position, as Jellyfin's `Move` takes it.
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
