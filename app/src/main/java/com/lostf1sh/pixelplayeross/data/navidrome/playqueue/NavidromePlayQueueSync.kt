package com.lostf1sh.pixelplayeross.data.navidrome.playqueue

import androidx.media3.common.MediaItem
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountKey
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountsLoader
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongRef
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.navidrome.toSong
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicPlayQueue
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import com.lostf1sh.pixelplayeross.di.AppScope
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** The queue to save on [accountId]'s server: its song ids, the playing entry and its position. */
data class PlayQueueSnapshot(
    val songIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val accountId: String = ""
) {
    /** Same queue and entry, and a position the server already has closely enough. */
    fun isSameAs(other: PlayQueueSnapshot?): Boolean =
        other != null &&
            accountId == other.accountId &&
            currentIndex == other.currentIndex &&
            abs(positionMs - other.positionMs) < POSITION_TOLERANCE_MS &&
            songIds == other.songIds

    private companion object {
        const val POSITION_TOLERANCE_MS = 2_000L
    }
}

/**
 * The player's queue as read on its thread, all server songs. The accounts its songs belong to
 * are looked up later, in the background: they may still be opening when the queue is read.
 */
internal class CapturedPlayQueue(
    private val songs: List<NavidromeSongRef>,
    private val currentIndex: Int,
    private val positionMs: Long
) {
    /** The queue to save, or null unless every song belongs to one account ([accountOf]). */
    fun toSnapshot(accountOf: (NavidromeSongRef) -> String?): PlayQueueSnapshot? {
        val accountId = accountOf(songs.firstOrNull() ?: return null) ?: return null
        if (songs.any { accountOf(it) != accountId }) return null
        return playQueueSnapshot(songs.map { it.songId }, currentIndex, positionMs, accountId = accountId)
    }
}

/** A queue loaded from the server, ready to play. */
data class NavidromeServerPlayQueue(
    val songs: List<Song>,
    val startIndex: Int,
    val positionMs: Long
)

/**
 * Keeps the server's play queue in step with the player, and loads it back ("Continue from
 * server"), with `savePlayQueueByIndex`/`getPlayQueueByIndex` where the server has
 * `indexBasedQueue` and `savePlayQueue`/`getPlayQueue` otherwise (see
 * [NavidromeApiService.savePlayQueueState]).
 *
 * Saving is off by default. When on, the queue is saved after a pause or track change
 * (debounced) and every 30 s while playing, to the server of its songs, and only while every
 * entry is a song of that one account: a queue with local or other-server songs is left alone,
 * so each server keeps its last queue.
 */
@Singleton
class NavidromePlayQueueSync @Inject constructor(
    private val accountsLoader: NavidromeAccountsLoader,
    private val musicDao: MusicDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    @AppScope private val appScope: CoroutineScope
) {
    @Volatile
    private var saveEnabled = false
    private var scheduler: PlayQueueSaveScheduler? = null

    /** Whether a server is connected, so its queue can be loaded. */
    val isAvailable: StateFlow<Boolean> = accountsLoader.observe(false) { it.hasEnabledAccountFlow }
        .stateIn(appScope, SharingStarted.Eagerly, false)

    val isSaveEnabledFlow: Flow<Boolean> = userPreferencesRepository.navidromeSyncPlayQueueFlow

    init {
        appScope.launch { isSaveEnabledFlow.collect { saveEnabled = it } }
    }

    suspend fun setSaveEnabled(enabled: Boolean) {
        userPreferencesRepository.setNavidromeSyncPlayQueue(enabled)
    }

    /**
     * Starts following [engine]'s queue; MusicService calls this on the main thread when it starts.
     * That is also when the accounts begin to open in the background.
     */
    fun attach(serviceScope: CoroutineScope, engine: DualPlayerEngine) {
        accountsLoader.start()
        scheduler?.cancel()
        scheduler = PlayQueueSaveScheduler(
            scope = serviceScope,
            saveScope = appScope,
            debounceMs = SAVE_DEBOUNCE_MS,
            periodMs = SAVE_PERIOD_MS,
            capture = { if (saveEnabled) engine.captureServerPlayQueue() else null },
            resolve = { captured ->
                val accounts = accountsLoader.await()
                captured.toSnapshot(accounts::accountIdOf)
            },
            save = ::save
        )
    }

    /** The queue, the playing track or the position (seek) changed. */
    fun onQueueChanged() {
        scheduler?.requestSave()
    }

    fun onIsPlayingChanged(isPlaying: Boolean) {
        scheduler?.onPlayingChanged(isPlaying)
    }

    /** Saves right away and stops following the player; called while the player still exists. */
    fun detach() {
        scheduler?.let { current ->
            current.saveNow()
            current.cancel()
        }
        scheduler = null
    }

    private suspend fun save(snapshot: PlayQueueSnapshot): Boolean {
        val repository = accountsLoader.await().get(snapshot.accountId)?.takeIf { it.isLoggedIn } ?: return false
        return repository.api.savePlayQueueState(snapshot.songIds, snapshot.currentIndex, snapshot.positionMs)
            .onFailure { Timber.w(it, "NavidromePlayQueue: saving the queue failed") }
            .isSuccess
    }

    /**
     * The newest queue saved on any switched-on server, with library copies of its songs where
     * the library has them. Null when no server has a queue; fails only when every server failed.
     */
    suspend fun loadServerQueue(): Result<NavidromeServerPlayQueue?> {
        val accounts = accountsLoader.await()
        val repositories = accounts.enabledRepositories.value
        if (repositories.isEmpty()) return Result.failure(IllegalStateException("Not logged in"))
        var firstError: Throwable? = null
        val queues = repositories.mapNotNull { repository ->
            repository.api.loadPlayQueueState()
                // Servers without a saved queue may answer "not found" instead of an empty one.
                .recoverCatching { error -> if (error is SubsonicException && error.isNotFound) null else throw error }
                .onFailure { if (firstError == null) firstError = it }
                .getOrNull()
                ?.takeIf { it.songs.isNotEmpty() }
                ?.let { repository to it }
        }
        if (queues.isEmpty()) return firstError?.let { Result.failure(it) } ?: Result.success(null)
        val (repository, queue) = queues.maxBy { (_, queue) -> queue.changed }

        val unifiedIds = repository.unifiedSongIds(queue.songs.mapTo(LinkedHashSet()) { it.id }).values
        val librarySongs = HashMap<String, Song>()
        unifiedIds.chunked(ID_LOOKUP_CHUNK).forEach { chunk ->
            musicDao.getSongsByIdsListSimple(chunk).forEach { entity ->
                val ref = NavidromeSongUri.parse(entity.contentUriString) ?: return@forEach
                if (accounts.accountIdOf(ref) == repository.accountId) librarySongs[ref.songId] = entity.toSong()
            }
        }
        return Result.success(mapServerPlayQueue(queue, librarySongs, repository.accountId))
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 3_000L
        const val SAVE_PERIOD_MS = 30_000L
        const val ID_LOOKUP_CHUNK = 500
    }
}

/**
 * [queue] as songs to play: the library copy of each entry where [librarySongs] (by server id)
 * has one, else the server's own metadata. The position only applies to a known current entry.
 */
internal fun mapServerPlayQueue(
    queue: SubsonicPlayQueue,
    librarySongs: Map<String, Song>,
    accountId: String
): NavidromeServerPlayQueue? {
    if (queue.songs.isEmpty()) return null
    val songs = queue.songs.map { librarySongs[it.id] ?: it.toSong(accountId) }
    val current = queue.currentIndex?.takeIf { it in songs.indices }
    return NavidromeServerPlayQueue(
        songs = songs,
        startIndex = current ?: 0,
        positionMs = if (current != null) queue.positionMs.coerceAtLeast(0L) else 0L
    )
}

/**
 * The queue to send for [songIds] playing [currentIndex]. Queues longer than [maxItems] are cut
 * to a window around the current entry, mostly ahead of it, to keep requests reasonable.
 */
internal fun playQueueSnapshot(
    songIds: List<String>,
    currentIndex: Int,
    positionMs: Long,
    maxItems: Int = MAX_SAVED_QUEUE_ITEMS,
    accountId: String = ""
): PlayQueueSnapshot? {
    if (songIds.isEmpty()) return null
    val current = currentIndex.coerceIn(0, songIds.lastIndex)
    if (songIds.size <= maxItems) return PlayQueueSnapshot(songIds, current, positionMs.coerceAtLeast(0L), accountId)
    val start = (current - maxItems / 10).coerceIn(0, songIds.size - maxItems)
    return PlayQueueSnapshot(
        songIds = songIds.subList(start, start + maxItems).toList(),
        currentIndex = current - start,
        positionMs = positionMs.coerceAtLeast(0L),
        accountId = accountId
    )
}

private const val MAX_SAVED_QUEUE_ITEMS = 1_000

/**
 * The server song of [this] media item, from the song URI it plays, or null for any other source.
 * Items without a Navidrome URI but a server id (older queues) count as the migrated account's.
 */
fun MediaItem.navidromeSongRef(): NavidromeSongRef? {
    val extras = mediaMetadata.extras
    extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)?.let(NavidromeSongUri::parse)?.let { return it }
    localConfiguration?.uri?.toString()?.let(NavidromeSongUri::parse)?.let { return it }
    val directId = mediaId.takeIf { it.startsWith("navidrome_") }?.substringAfter("navidrome_")
    if (directId != null) {
        val colon = directId.indexOf(':')
        if (colon > 0 && NavidromeAccountKey.isAccountId(directId.substring(0, colon))) {
            val songId = directId.substring(colon + 1)
            if (songId.isNotEmpty()) return NavidromeSongRef(directId.substring(0, colon), songId)
        }
    }
    val songId = extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_NAVIDROME_ID) ?: directId
    return songId?.let { NavidromeSongRef(null, it) }
}

/** The server song id of [this] media item, or null for any other source. */
fun MediaItem.navidromeSongId(): String? = navidromeSongRef()?.songId

/** The whole queue (not the crossfade window) when every entry is a server song; null otherwise. Main thread. */
private fun DualPlayerEngine.captureServerPlayQueue(): CapturedPlayQueue? {
    val player = masterPlayer
    val windowed = isUsingWindowedQueue()
    val fullQueue = if (windowed) getFullQueue() else null
    val count = fullQueue?.size ?: player.mediaItemCount
    if (count == 0) return null
    val songs = ArrayList<NavidromeSongRef>(count)
    for (index in 0 until count) {
        val item = fullQueue?.get(index) ?: player.getMediaItemAt(index)
        songs += item.navidromeSongRef() ?: return null
    }
    val current = if (windowed) getCurrentAbsoluteIndex() else player.currentMediaItemIndex
    return CapturedPlayQueue(songs, current, player.currentPosition)
}

/**
 * Debounces queue saves: [requestSave] waits [debounceMs] for more changes, and while playing a
 * save runs every [periodMs]. [capture] runs in [scope] (the player's thread); [resolve] and [save]
 * run one at a time in [saveScope], so a newer request doesn't cancel a request already sent, and
 * a queue the server already has isn't sent again.
 *
 * Nothing is saved until playback starts: the queue restored at start-up would otherwise
 * overwrite a newer one another device saved, before the user can continue from it.
 */
internal class PlayQueueSaveScheduler(
    private val scope: CoroutineScope,
    private val saveScope: CoroutineScope,
    private val debounceMs: Long,
    private val periodMs: Long,
    private val capture: () -> CapturedPlayQueue?,
    private val resolve: suspend (CapturedPlayQueue) -> PlayQueueSnapshot?,
    private val save: suspend (PlayQueueSnapshot) -> Boolean
) {
    private var debounceJob: Job? = null
    private var periodicJob: Job? = null
    private val saveMutex = Mutex()
    private var lastSaved: PlayQueueSnapshot? = null
    private var hasPlayed = false

    fun requestSave() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            captureAndSave()
        }
    }

    fun onPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) hasPlayed = true
        periodicJob?.cancel()
        periodicJob = if (isPlaying) {
            scope.launch {
                while (true) {
                    delay(periodMs)
                    captureAndSave()
                }
            }
        } else {
            null
        }
        requestSave()
    }

    /** Captures and saves now, skipping the debounce. */
    fun saveNow() {
        debounceJob?.cancel()
        captureAndSave()
    }

    fun cancel() {
        debounceJob?.cancel()
        periodicJob?.cancel()
    }

    private fun captureAndSave() {
        if (!hasPlayed) return
        val captured = capture() ?: return
        saveScope.launch {
            saveMutex.withLock {
                val snapshot = resolve(captured) ?: return@withLock
                if (snapshot.isSameAs(lastSaved)) return@withLock
                if (save(snapshot)) lastSaved = snapshot
            }
        }
    }
}
