package com.pixel.player.data.navidrome.sync

import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.database.NavidromeSongEntity
import com.pixel.player.data.navidrome.model.NavidromePlaylist
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.NavidromeResponseParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** `getPlaylists` answered with entries none of which could be read. */
internal class NavidromePlaylistParseException : Exception("Could not read the server's playlists")

/**
 * What identifies the cached copy of a playlist: its `changed` time and song count. Null when the
 * server reports no `changed` time, so such playlists are fetched on every sync.
 */
internal fun navidromePlaylistFingerprint(playlist: NavidromePlaylist): String? =
    playlist.changed.takeIf { it > 0L }?.let { "$it|${playlist.songCount}" }

/** The app's own copies of one account's server playlists, by server playlist id. */
internal interface NavidromeAppPlaylists {
    suspend fun serverPlaylistIds(): Set<String>

    /** Whether the app copy has songs that [playlist], as fetched from the server, lacks. */
    suspend fun hasSongsMissingFrom(playlist: NavidromePlaylistSync.RefreshedPlaylist): Boolean

    /** @return false when the app copy was edited since [playlist] was read, which then stays. */
    suspend fun save(playlist: NavidromePlaylistSync.RefreshedPlaylist): Boolean

    suspend fun delete(serverPlaylistId: String)
}

/**
 * The playlist half of a sync: `getPlaylists`, then `getPlaylist` only for playlists that are new,
 * whose fingerprint changed or whose app copy is gone, and one transaction for every cached row.
 *
 * The app copies are written under the same lock, before the fingerprints are stored: a sync cut
 * short in between fetches those playlists again.
 */
internal class NavidromePlaylistSync(
    private val accountId: String,
    private val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val stateStore: NavidromeSyncStateStore,
    private val songCacheLock: NavidromeSongCacheLock,
    private val appPlaylists: NavidromeAppPlaylists,
    /** Unsent local edits; playlists they touch keep their local copy until the edits are sent. */
    private val writeBack: NavidromePlaylistWriteBack? = null,
    private val parallelism: Int = PARALLELISM
) {

    /** @property editRevision The playlist's [NavidromePlaylistWriteBack.editRevision] from before it was read. */
    data class RefreshedPlaylist(
        val id: String,
        val name: String,
        val songs: List<NavidromeSongEntity>,
        val editRevision: Long = 0L
    )

    /**
     * @property playlists Every playlist as now cached.
     * @property refreshed Playlists whose songs were fetched and replaced.
     * @property removedIds Playlists gone from the server, removed here too.
     * @property failures Playlists whose songs couldn't be fetched or saved; they are fetched again
     *   on the next sync.
     */
    data class Outcome(
        val playlists: List<NavidromePlaylistEntity>,
        val refreshed: List<RefreshedPlaylist>,
        val removedIds: List<String>,
        val failures: Map<String, Throwable>
    )

    /** @property details What the server says about the playlist, if it named it. */
    private class Fetched(val details: NavidromePlaylist?, val playlist: RefreshedPlaylist)

    /** Playlists deleted on this device since the running sync started, whose answers may still list them. */
    private val deletedHere: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun syncAll(
        serverKey: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Outcome {
        deletedHere.clear()
        // Local edits go first, so the list below already has them. Skip per-playlist reloads here
        // because syncAll is already inside syncMutex and is about to fetch all playlists itself.
        writeBack?.flush(accountId, reloadSyncedPlaylists = false)
        // Read on both sides of the request: a deletion sent meanwhile is still in the answer.
        val unsentDeletes = writeBack?.pendingDeletes(accountId).orEmpty()
        val playlistJsons = api.getPlaylists().getOrThrow()
        val parsed = NavidromeResponseParser.parsePlaylists(playlistJsons).filter { it.id.isNotBlank() }
        if (parsed.isEmpty() && playlistJsons.isNotEmpty()) throw NavidromePlaylistParseException()
        writeBack?.onServerPlaylistsSynced(accountId, parsed)
        // A deletion that couldn't be sent yet must not bring the playlist back.
        val pendingDeletes = unsentDeletes + writeBack?.pendingDeletes(accountId).orEmpty()
        val remote = if (pendingDeletes.isEmpty()) parsed else parsed.filter { it.id !in pendingDeletes }

        val local = dao.getAllPlaylistsList(accountId)
        val appPlaylistIds = appPlaylists.serverPlaylistIds()
        if (remote.isEmpty() && (local.isNotEmpty() || appPlaylistIds.isNotEmpty())) {
            // Kept from before: an empty answer next to cached playlists is more likely a server
            // problem than the user deleting every playlist.
            Timber.w("$TAG: Server listed no playlists but ${local.size} are cached; keeping them")
            return Outcome(local, emptyList(), emptyList(), emptyMap())
        }

        val localById = local.associateBy { it.id }
        val storedFingerprints = stateStore.read(serverKey).playlistFingerprints
        val toFetch = remote.filter { playlist ->
            if (playlist.id in appPlaylistIds && hasPendingChanges(playlist.id)) return@filter false
            playlist.id !in localById || playlist.id !in appPlaylistIds ||
                navidromePlaylistFingerprint(playlist).let { it == null || it != storedFingerprints[playlist.id] }
        }

        val fetched: MutableMap<String, RefreshedPlaylist> = ConcurrentHashMap()
        val failures: MutableMap<String, Throwable> = ConcurrentHashMap()
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        coroutineScope {
            repeat(parallelism.coerceAtMost(toFetch.size)) {
                launch {
                    while (true) {
                        val index = next.getAndIncrement()
                        if (index >= toFetch.size) break
                        val playlist = toFetch[index]
                        try {
                            fetchUnlessScanning(serverKey, playlist.id)
                                ?.let { fetched[playlist.id] = it.playlist.copy(name = playlist.name) }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Timber.w(e, "$TAG: Could not fetch playlist ${playlist.id}")
                            failures[playlist.id] = e
                        }
                        onProgress(done.incrementAndGet(), toFetch.size)
                    }
                }
            }
        }

        return songCacheLock.write(serverKey) {
            val now = System.currentTimeMillis()
            // Edited or deleted here while the answers were on their way: those edits win.
            val current = remote.filter { it.id !in deletedHere }
            val refreshed = current.mapNotNull { fetched[it.id] }
                .filterNot { it.id in appPlaylistIds && wasEditedSince(it) }
            val refreshedIds = refreshed.mapTo(HashSet()) { it.id }
            val entities = current.map { playlist ->
                val cached = localById[playlist.id]
                if (cached != null && hasPendingChanges(playlist.id)) return@map cached
                playlist.toEntity(lastSyncTime = if (playlist.id in refreshedIds) now else cached?.lastSyncTime ?: now)
            }
            val currentIds = current.mapTo(HashSet()) { it.id }
            val removedIds = (localById.keys + appPlaylistIds)
                .filter { it !in currentIds && !hasPendingChanges(it) }

            if (refreshed.isNotEmpty() || removedIds.isNotEmpty()) {
                markUnifiedSongsChanged(serverKey, refreshedIds + removedIds, refreshed.flatMap { it.songs })
                dao.applyPlaylistSync(accountId, entities, removedIds, refreshed.associate { it.id to it.songs })
            } else if (entities.any { it != localById[it.id] }) {
                dao.insertPlaylists(entities)
            }
            removedIds.forEach { appPlaylists.delete(it) }
            val editedMeanwhile = HashSet<String>()
            refreshed.forEach { playlist ->
                try {
                    if (!appPlaylists.save(playlist)) editedMeanwhile += playlist.id
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "$TAG: Could not save playlist ${playlist.id}")
                    failures[playlist.id] = e
                }
            }

            val fetchAgain = toFetch.mapTo(HashSet()) { it.id }.apply {
                removeAll(refreshedIds)
                addAll(failures.keys)
                addAll(editedMeanwhile)
            }
            stateStore.update(serverKey) { state ->
                state.copy(
                    playlistFingerprints = buildMap {
                        current.forEach { playlist ->
                            val fingerprint = when (playlist.id) {
                                in fetchAgain -> null
                                in refreshedIds -> navidromePlaylistFingerprint(playlist)
                                else -> state.playlistFingerprints[playlist.id]
                            }
                            fingerprint?.let { put(playlist.id, it) }
                        }
                    }
                )
            }
            Outcome(entities, refreshed, removedIds, failures.toMap())
        }
    }

    /**
     * Fetches and replaces one playlist regardless of its fingerprint.
     *
     * @return the playlist, or null when its copy was kept: the server was scanning and left songs
     *   out, or the playlist was edited or deleted here meanwhile.
     */
    suspend fun syncOne(serverKey: String, playlistId: String): RefreshedPlaylist? {
        deletedHere.clear()
        val fetched = fetchUnlessScanning(serverKey, playlistId)
        return songCacheLock.write(serverKey) {
            var refreshed: RefreshedPlaylist? = null
            var fingerprint: String? = null
            if (fetched != null && playlistId !in deletedHere && !wasEditedSince(fetched.playlist)) {
                val details = fetched.details
                val playlist = if (details != null) {
                    fetched.playlist
                } else {
                    fetched.playlist.copy(name = dao.getPlaylistById(accountId, playlistId)?.name.orEmpty())
                }
                markUnifiedSongsChanged(serverKey, listOf(playlistId), playlist.songs)
                dao.applyPlaylistSync(
                    accountId,
                    listOfNotNull(details?.toEntity(System.currentTimeMillis())),
                    emptyList(),
                    mapOf(playlistId to playlist.songs)
                )
                if (appPlaylists.save(playlist)) {
                    refreshed = playlist
                    fingerprint = details?.let(::navidromePlaylistFingerprint)
                }
            }
            stateStore.update(serverKey) { state ->
                state.copy(
                    playlistFingerprints = fingerprint
                        ?.let { state.playlistFingerprints + (playlistId to it) }
                        ?: (state.playlistFingerprints - playlistId)
                )
            }
            refreshed
        }
    }

    /** Removes the copies of playlists the user deleted; a sync under way won't bring them back. */
    suspend fun deleteHere(serverKey: String, playlistIds: List<String>) = songCacheLock.write(serverKey) {
        deletedHere += playlistIds
        markUnifiedSongsChanged(serverKey, playlistIds, emptyList())
        dao.applyPlaylistSync(accountId, emptyList(), playlistIds, emptyMap())
        playlistIds.forEach { appPlaylists.delete(it) }
        stateStore.update(serverKey) { it.copy(playlistFingerprints = it.playlistFingerprints - playlistIds.toSet()) }
    }

    /** Makes the next [syncAll] fetch [playlistId], whose copy here isn't what the server has. */
    fun forgetFingerprint(serverKey: String, playlistId: String) {
        stateStore.update(serverKey) { it.copy(playlistFingerprints = it.playlistFingerprints - playlistId) }
    }

    /**
     * Marks the unified library as outdated when replacing the songs of [playlistIds] with
     * [newSongs] adds, changes or drops one of its songs. It takes a song in the cached library
     * from there, so only songs that aren't matter.
     */
    private suspend fun markUnifiedSongsChanged(
        serverKey: String,
        playlistIds: Collection<String>,
        newSongs: Collection<NavidromeSongEntity>
    ) {
        val changed = playlistIds.chunked(ID_BATCH_SIZE).any { dao.hasSongsOutsideLibrary(accountId, it) } ||
            newSongs.mapTo(LinkedHashSet()) { it.navidromeId }.chunked(ID_BATCH_SIZE)
                .any { dao.countLibrarySongs(accountId, it) < it.size }
        if (changed) songCacheLock.markSongsChanged(serverKey)
    }

    private fun hasPendingChanges(playlistId: String): Boolean =
        writeBack?.hasPendingChanges(accountId, playlistId) == true

    private fun editRevision(playlistId: String): Long = writeBack?.editRevision(accountId, playlistId) ?: 0L

    /** Whether [playlist] may lack an edit made here, still waiting or sent while it was read. */
    private fun wasEditedSince(playlist: RefreshedPlaylist): Boolean =
        hasPendingChanges(playlist.id) || editRevision(playlist.id) != playlist.editRevision

    /**
     * [fetch], or null while the server may be scanning and leaves songs out that the app copy has.
     * Navidrome hides moved and renamed files for the length of a scan, so a shorter list only
     * counts when it was read between two answers that rule a scan out.
     */
    private suspend fun fetchUnlessScanning(serverKey: String, playlistId: String): Fetched? {
        val fetched = fetch(playlistId)
        if (stateStore.read(serverKey).ignoresScanFlag || !appPlaylists.hasSongsMissingFrom(fetched.playlist)) {
            return fetched
        }
        val scanBefore = api.getScanStatus()
        if (!mayBeScanning(scanBefore)) {
            val fetchedAgain = fetch(playlistId)
            if (!appPlaylists.hasSongsMissingFrom(fetchedAgain.playlist) ||
                !mayHaveScannedBetween(scanBefore, api.getScanStatus())
            ) {
                return fetchedAgain
            }
        }
        Timber.i("$TAG: Playlist $playlistId may lack songs because of a server scan, keeping the local copy")
        return null
    }

    private suspend fun fetch(playlistId: String): Fetched {
        val editRevision = editRevision(playlistId)
        val (playlistJson, songJsons) = api.getPlaylist(playlistId).getOrThrow()
        val details = NavidromeResponseParser.parsePlaylist(playlistJson).takeIf { it.id == playlistId }
        // An answer about nothing must not empty the playlist here.
        if (details == null && songJsons.isEmpty()) throw NavidromePlaylistParseException()
        val songs = dao.cacheRows(accountId, playlistId, NavidromeResponseParser.parseSongs(songJsons))
        return Fetched(details, RefreshedPlaylist(playlistId, details?.name.orEmpty(), songs, editRevision))
    }

    private fun NavidromePlaylist.toEntity(lastSyncTime: Long) = NavidromePlaylistEntity(
        accountId = accountId,
        id = id,
        name = name,
        comment = comment,
        owner = owner,
        coverArtId = coverArt,
        songCount = songCount,
        duration = duration,
        public = public,
        lastSyncTime = lastSyncTime
    )

    private companion object {
        const val TAG = "NavidromePlaylistSync"
        const val PARALLELISM = 3
    }
}
