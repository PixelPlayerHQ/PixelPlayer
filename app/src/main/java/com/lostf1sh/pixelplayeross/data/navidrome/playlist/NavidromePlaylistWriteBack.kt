package com.lostf1sh.pixelplayeross.data.navidrome.playlist

import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountKey
import com.lostf1sh.pixelplayeross.data.model.Playlist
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

/** Schedules [NavidromePlaylistWriteBack.flush] for later, once the network is available. */
interface NavidromePlaylistRetryScheduler {
    fun scheduleRetry()
    fun cancel()
}

/**
 * Sends the user's playlist edits on Navidrome/Subsonic playlists to the server.
 *
 * Every edit is first applied to the app playlist, then queued per account as a
 * [NavidromePlaylistOp] and sent in order. A failure the server may get over (no network,
 * HTTP 5xx/429, rejected credentials) keeps the op queued and schedules a retry; a refusal
 * (read-only playlist, unknown id, unsupported endpoint) drops it, and the playlist is reloaded
 * from the server so the app shows what the server has.
 *
 * Playlists the account doesn't own or that the server reports read-only (smart playlists)
 * can't be edited: [canEdit] is false and their ops are never queued.
 */
@Singleton
class NavidromePlaylistWriteBack @Inject constructor(
    private val api: NavidromeApiService,
    private val navidromeDao: NavidromeDao,
    private val musicDao: MusicDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val repository: Lazy<NavidromeRepository>,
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
     * The logged-in account. [storageId] keys the stored state; [username] is blank for API-key
     * logins (LMS), which have no user name to compare playlist owners with.
     */
    private data class Account(val storageId: String, val username: String) {
        /** Whether [owner], a playlist's `owner`, is this account's user. Unknown owners count as ours. */
        fun owns(owner: String?): Boolean =
            owner.isNullOrBlank() || username.isBlank() || owner.equals(username, ignoreCase = true)
    }

    @Volatile
    private var account: Account? = null
    private val _isAvailable = MutableStateFlow(false)
    private val _readOnlyPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    private val queueMutex = Mutex()
    private val flushMutex = Mutex()

    /** Whether a server account is connected, so server playlists can be created. */
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    /** App playlist ids of the server playlists this account can't edit. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = _readOnlyPlaylistIds.asStateFlow()

    /** Called by [NavidromeRepository] on start-up and after a login. */
    fun onLoggedIn(serverUrl: String?, username: String?) {
        val newAccount = serverKey(serverUrl, username)
            ?.let { Account(storageIdOf(it), username?.trim().orEmpty()) }
        account = newAccount
        _isAvailable.value = newAccount != null
        _readOnlyPlaylistIds.value = newAccount
            ?.let { store.readOnlyPlaylistIds(it.storageId).mapTo(HashSet(), ::appPlaylistId) }
            .orEmpty()
        if (newAccount != null && store.ops(newAccount.storageId).isNotEmpty()) retryScheduler.scheduleRetry()
    }

    /** Forgets the account's queued changes and removes app playlists that never reached its server. */
    suspend fun onLoggedOut() {
        val loggedOut = account ?: return
        account = null
        _isAvailable.value = false
        _readOnlyPlaylistIds.value = emptySet()
        retryScheduler.cancel()
        queueMutex.withLock { store.clear(loggedOut.storageId) }
        playlistPreferencesRepository.getPlaylistsOnce()
            .filter { isPendingPlaylist(it.id) }
            .forEach { playlistPreferencesRepository.deletePlaylist(it.id) }
    }

    fun isServerPlaylist(appPlaylistId: String): Boolean = appPlaylistId.startsWith(APP_PLAYLIST_PREFIX)

    /** False for server playlists the account can't change; true for every other playlist. */
    fun canEdit(appPlaylistId: String): Boolean = appPlaylistId !in _readOnlyPlaylistIds.value

    /** Id for a new app playlist that [enqueueCreate] then creates on the server. */
    fun newPendingPlaylistId(): String = "$PENDING_PREFIX${UUID.randomUUID()}"

    /** Queues the server creation of the app playlist [pendingAppPlaylistId] (from [newPendingPlaylistId]). */
    suspend fun enqueueCreate(pendingAppPlaylistId: String) {
        require(isPendingPlaylist(pendingAppPlaylistId))
        enqueue(listOf(NavidromePlaylistOp.Create(pendingAppPlaylistId)))
    }

    /** The subset of [appSongIds] that are songs of the server, in order. */
    suspend fun serverSongsOnly(appSongIds: List<String>): List<String> {
        val serverIds = resolveServerSongIds(appSongIds)
        return appSongIds.filter { it in serverIds }
    }

    /**
     * Runs [edit], a change to app playlists, and queues the matching server ops for the
     * server playlists among [appPlaylistIds] (every server playlist when null).
     *
     * Songs that aren't on the server can't be in a server playlist: the ones [edit] added are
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
     * Deletes the server playlist behind [appPlaylistId] here and on the server.
     *
     * @return false when the playlist is read-only for this account, so nothing was deleted.
     */
    suspend fun deletePlaylist(appPlaylistId: String): Boolean {
        if (isPendingPlaylist(appPlaylistId)) {
            account?.let { acct ->
                queueMutex.withLock {
                    store.setOps(acct.storageId, store.ops(acct.storageId).filterNot {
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
     * Queues the server deletion of [serverPlaylistId]; [NavidromeRepository.deletePlaylist]
     * calls this before deleting its copy.
     *
     * @return false when the playlist is read-only for this account and must stay.
     */
    suspend fun enqueueDelete(serverPlaylistId: String): Boolean {
        if (!canEdit(appPlaylistId(serverPlaylistId))) return false
        enqueue(listOf(NavidromePlaylistOp.Delete(serverPlaylistId)))
        return true
    }

    /** Records which of the server's [playlists] this account can't edit. */
    fun onServerPlaylistsSynced(playlists: List<NavidromePlaylist>) {
        val acct = account ?: return
        val readOnly = playlists.filter { it.readOnly || !acct.owns(it.owner) }.mapTo(HashSet()) { it.id }
        store.setReadOnlyPlaylistIds(acct.storageId, readOnly)
        _readOnlyPlaylistIds.value = readOnly.mapTo(HashSet(), ::appPlaylistId)
    }

    /** Whether changes to [serverPlaylistId] still wait to be sent; a sync must not overwrite them. */
    fun hasPendingChanges(serverPlaylistId: String): Boolean =
        account?.let { acct -> store.ops(acct.storageId).any { it.playlistId == serverPlaylistId } } == true

    /** Server playlists deleted here whose deletion hasn't reached the server; a sync must not bring them back. */
    fun pendingDeletes(): Set<String> = account
        ?.let { acct -> store.ops(acct.storageId).filterIsInstance<NavidromePlaylistOp.Delete>().mapTo(HashSet()) { it.playlistId } }
        .orEmpty()

    /**
     * Sends every queued op, in order, stopping at the first one to retry later.
     *
     * @param reloadAfterFlush Reload touched playlists from the server once flushed. Callers that
     *   already run under [NavidromeRepository]'s sync lock and are about to fetch playlists
     *   themselves must pass `false` to avoid deadlocking on the non-reentrant sync lock.
     */
    suspend fun flush(reloadAfterFlush: Boolean = true): FlushResult {
        val (result, toReload) = flushMutex.withLock {
            val acct = account ?: return@withLock FlushResult.DONE to emptyList<String>()
            val reload = LinkedHashSet<String>()
            val deleted = HashSet<String>()
            while (account == acct) {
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
                        return@withLock FlushResult.RETRY to emptyList<String>()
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
            val pendingReloads = if (reloadAfterFlush) {
                reload.filterNot { it in deleted || hasPendingChanges(it) }
            } else {
                emptyList()
            }
            FlushResult.DONE to pendingReloads
        }
        toReload.forEach { playlistId ->
            repository.get().syncPlaylistSongs(playlistId)
        }
        return result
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
            api.updatePlaylist(op.playlistId, name = op.name).getOrThrow()
            navidromeDao.getPlaylistById(op.playlistId)?.let { navidromeDao.insertPlaylist(it.copy(name = op.name)) }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.AddSongs -> {
            api.updatePlaylist(op.playlistId, songIdsToAdd = op.songIds).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.RemoveSongs -> {
            val indexes = navidromeRemovalIndexes(serverSongIds(op.playlistId), op.songIds)
            if (indexes.isNotEmpty()) {
                api.updatePlaylist(op.playlistId, songIndexesToRemove = indexes).getOrThrow()
            }
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Reorder -> {
            val current = serverSongIds(op.playlistId)
            val reordered = mergeServerPlaylistOrder(current, op.songIds)
            if (reordered != current) api.replacePlaylistSongs(op.playlistId, reordered).getOrThrow()
            Outcome.Applied(op.playlistId)
        }
        is NavidromePlaylistOp.Delete -> {
            api.deletePlaylist(op.playlistId).onFailure { error ->
                if (!(error is SubsonicException && error.isNotFound)) throw error
            }
            Outcome.Deleted(op.playlistId)
        }
    }

    private suspend fun create(acct: Account, op: NavidromePlaylistOp.Create): Outcome {
        val pendingId = op.pendingAppPlaylistId
        val local = findAppPlaylist(pendingId) ?: return Outcome.Dropped(null, null)
        val localServerIds = resolveServerSongIds(local.songIds)
        val sentSongs = local.songIds.mapNotNull(localServerIds::get)
        val created = api.createPlaylist(local.name, sentSongs).getOrThrow()
            ?: findCreatedPlaylist(acct, local.name)
        if (created == null) {
            // Created, but the server didn't say under which id: the next sync brings it in.
            Timber.w("NavidromePlaylists: server did not return the created playlist")
            playlistPreferencesRepository.deletePlaylist(pendingId)
            return Outcome.Dropped(null, null)
        }

        navidromeDao.insertPlaylist(
            NavidromePlaylistEntity(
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
            current.copy(id = appPlaylistId(created.id), source = PLAYLIST_SOURCE)
        )
        playlistPreferencesRepository.deletePlaylist(pendingId)
        val currentServerIds = resolveServerSongIds(current.songIds)
        appendOps(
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
        api.getPlaylists().getOrNull()
            ?.let(NavidromeResponseParser::parsePlaylists)
            ?.filter { it.name == name && acct.owns(it.owner) }
            ?.maxByOrNull { it.created }

    private suspend fun serverSongIds(playlistId: String): List<String> =
        api.getPlaylist(playlistId).getOrThrow().second.map { it.optString("id") }

    private suspend fun findAppPlaylist(appPlaylistId: String): Playlist? =
        playlistPreferencesRepository.getPlaylistsOnce().find { it.id == appPlaylistId }

    /** App song id → server song id, for the [appSongIds] that are server songs. */
    private suspend fun resolveServerSongIds(appSongIds: Collection<String>): Map<String, String> {
        val result = HashMap<String, String>()
        val unifiedIds = LinkedHashSet<Long>()
        appSongIds.forEach { appId ->
            if (appId.startsWith(DIRECT_SONG_ID_PREFIX)) {
                result[appId] = appId.removePrefix(DIRECT_SONG_ID_PREFIX)
            } else {
                // Server songs have negative unified ids; MediaStore songs are never looked up.
                appId.toLongOrNull()?.takeIf { it < 0 }?.let(unifiedIds::add)
            }
        }
        unifiedIds.chunked(ID_LOOKUP_CHUNK).forEach { chunk ->
            musicDao.getSongsByIdsListSimple(chunk).forEach { song ->
                NavidromeSongUri.parseId(song.contentUriString)?.let { result[song.id.toString()] = it }
            }
        }
        return result
    }

    /**
     * The per-server key: normalized server URL plus trimmed user name. Kept in this one function
     * so the multi-server account key can replace it.
     */
    private fun serverKey(serverUrl: String?, username: String?): String? {
        val url = serverUrl?.takeIf { it.isNotBlank() } ?: return null
        return NavidromeAccountKey.of(url, username.orEmpty()).value
    }

    /** Hashes [serverKey] so the stored keys don't carry the server address or user name. */
    private fun storageIdOf(serverKey: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(serverKey.toByteArray(Charsets.UTF_8))
            .take(STORAGE_ID_BYTES)
            .joinToString("") { "%02x".format(it) }

    private fun isPendingPlaylist(appPlaylistId: String): Boolean = appPlaylistId.startsWith(PENDING_PREFIX)

    private fun serverPlaylistId(appPlaylistId: String): String? =
        appPlaylistId.takeIf { isServerPlaylist(it) && !isPendingPlaylist(it) }?.removePrefix(APP_PLAYLIST_PREFIX)

    companion object {
        /** Same prefix [NavidromeRepository] gives the app copies of server playlists. */
        const val APP_PLAYLIST_PREFIX = "navidrome_playlist:"
        const val PLAYLIST_SOURCE = "NAVIDROME"
        private const val PENDING_PREFIX = "${APP_PLAYLIST_PREFIX}pending-"

        /** Server songs that aren't in the unified library are played as `navidrome_<id>`. */
        private const val DIRECT_SONG_ID_PREFIX = "navidrome_"
        private const val ID_LOOKUP_CHUNK = 500
        private const val STORAGE_ID_BYTES = 16

        fun appPlaylistId(serverPlaylistId: String): String = "$APP_PLAYLIST_PREFIX$serverPlaylistId"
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
