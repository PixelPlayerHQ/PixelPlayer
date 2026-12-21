package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.database.toEntity
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromePlaylist
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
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

/**
 * The playlist half of a sync: `getPlaylists`, then `getPlaylist` only for playlists that are new
 * or whose fingerprint changed, and one transaction for every write.
 */
internal class NavidromePlaylistSync(
    private val accountId: String,
    private val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val stateStore: NavidromeSyncStateStore,
    private val songCacheLock: NavidromeSongCacheLock,
    /** Unsent local edits; playlists they touch keep their local copy until the edits are sent. */
    private val writeBack: NavidromePlaylistWriteBack? = null,
    private val parallelism: Int = PARALLELISM
) {

    data class RefreshedPlaylist(val id: String, val name: String, val songs: List<NavidromeSongEntity>)

    /**
     * @property playlists Every playlist as now cached.
     * @property refreshed Playlists whose songs were fetched and replaced.
     * @property removedIds Playlists gone from the server, removed from the cache.
     * @property failures Playlists whose songs couldn't be fetched; their cached copy is kept.
     */
    data class Outcome(
        val playlists: List<NavidromePlaylistEntity>,
        val refreshed: List<RefreshedPlaylist>,
        val removedIds: List<String>,
        val failures: Map<String, Throwable>
    )

    suspend fun syncAll(
        serverKey: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Outcome {
        // Local edits go first, so the list below already has them. Skip per-playlist reloads here
        // because syncAll is already inside syncMutex and is about to fetch all playlists itself.
        writeBack?.flush(accountId, reloadSyncedPlaylists = false)
        val playlistJsons = api.getPlaylists().getOrThrow()
        val parsed = NavidromeResponseParser.parsePlaylists(playlistJsons).filter { it.id.isNotBlank() }
        if (parsed.isEmpty() && playlistJsons.isNotEmpty()) throw NavidromePlaylistParseException()
        writeBack?.onServerPlaylistsSynced(accountId, parsed)
        // A deletion that couldn't be sent yet must not bring the playlist back.
        val pendingDeletes = writeBack?.pendingDeletes(accountId).orEmpty()
        val remote = if (pendingDeletes.isEmpty()) parsed else parsed.filter { it.id !in pendingDeletes }

        val local = dao.getAllPlaylistsList(accountId)
        if (remote.isEmpty() && local.isNotEmpty()) {
            // Kept from before: an empty answer next to cached playlists is more likely a server
            // problem than the user deleting every playlist.
            Timber.w("$TAG: Server listed no playlists but ${local.size} are cached; keeping them")
            return Outcome(local, emptyList(), emptyList(), emptyMap())
        }

        val localById = local.associateBy { it.id }
        val storedFingerprints = stateStore.read(serverKey).playlistFingerprints
        val toFetch = remote.filter { playlist ->
            val stale = playlist.id !in localById ||
                navidromePlaylistFingerprint(playlist)?.let { it != storedFingerprints[playlist.id] } ?: true
            stale && !(playlist.id in localById && writeBack?.hasPendingChanges(accountId, playlist.id) == true)
        }

        val fetched: MutableMap<String, List<NavidromeSongEntity>> = ConcurrentHashMap()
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
                            fetched[playlist.id] = fetchSongs(playlist.id)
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

        val now = System.currentTimeMillis()
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val removedIds = local.map { it.id }.filter { it !in remoteIds }
        val entities = remote.map { playlist ->
            playlist.toEntity(lastSyncTime = if (playlist.id in fetched) now else localById[playlist.id]?.lastSyncTime ?: now)
        }
        val refreshed = toFetch.mapNotNull { playlist ->
            fetched[playlist.id]?.let { RefreshedPlaylist(playlist.id, playlist.name, it) }
        }

        if (refreshed.isNotEmpty() || removedIds.isNotEmpty()) {
            songCacheLock.write(serverKey) {
                dao.applyPlaylistSync(accountId, entities, removedIds, refreshed.associate { it.id to it.songs })
            }
        } else if (entities.any { it != localById[it.id] }) {
            // Only playlist details changed; no cached song moved, so the unified library stays current.
            songCacheLock.writeMetadata(serverKey) { dao.insertPlaylists(entities) }
        }

        if (songCacheLock.isCurrentAccount(serverKey)) {
            stateStore.update(serverKey) { state ->
                state.copy(
                    playlistFingerprints = buildMap {
                        remote.forEach { playlist ->
                            val fingerprint = when (playlist.id) {
                                in fetched -> navidromePlaylistFingerprint(playlist)
                                in failures -> null
                                else -> state.playlistFingerprints[playlist.id]
                            }
                            fingerprint?.let { put(playlist.id, it) }
                        }
                    }
                )
            }
        }
        return Outcome(entities, refreshed, removedIds, failures.toMap())
    }

    /** Fetches and replaces one playlist regardless of its fingerprint. */
    suspend fun syncOne(serverKey: String, playlistId: String): RefreshedPlaylist {
        val (playlistJson, songJsons) = api.getPlaylist(playlistId).getOrThrow()
        val playlist = NavidromeResponseParser.parsePlaylist(playlistJson).takeIf { it.id == playlistId }
        val songs = NavidromeResponseParser.parseSongs(songJsons).map { it.toEntity(accountId, playlistId) }
        val cached = dao.getPlaylistById(accountId, playlistId)
        val entity = playlist?.toEntity(System.currentTimeMillis())
        songCacheLock.write(serverKey) {
            dao.applyPlaylistSync(accountId, listOfNotNull(entity), emptyList(), mapOf(playlistId to songs))
        }
        if (songCacheLock.isCurrentAccount(serverKey)) {
            stateStore.update(serverKey) { state ->
                val fingerprint = playlist?.let(::navidromePlaylistFingerprint)
                state.copy(
                    playlistFingerprints = if (fingerprint != null) {
                        state.playlistFingerprints + (playlistId to fingerprint)
                    } else {
                        state.playlistFingerprints - playlistId
                    }
                )
            }
        }
        return RefreshedPlaylist(playlistId, playlist?.name ?: cached?.name.orEmpty(), songs)
    }

    private suspend fun fetchSongs(playlistId: String): List<NavidromeSongEntity> {
        val (_, songJsons) = api.getPlaylist(playlistId).getOrThrow()
        return NavidromeResponseParser.parseSongs(songJsons).map { it.toEntity(accountId, playlistId) }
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
