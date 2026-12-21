package com.lostf1sh.pixelplayeross.data.navidrome.playqueue

import androidx.media3.common.MediaItem
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.navidrome.toSong
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** The queue to save: server song ids, the playing entry and its position. */
data class PlayQueueSnapshot(
    val songIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long
) {
    /** Same queue and entry, and a position the server already has closely enough. */
    fun isSameAs(other: PlayQueueSnapshot?): Boolean =
        other != null &&
            currentIndex == other.currentIndex &&
            abs(positionMs - other.positionMs) < POSITION_TOLERANCE_MS &&
            songIds == other.songIds

    private companion object {
        const val POSITION_TOLERANCE_MS = 2_000L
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
 * (debounced) and every 30 s while playing, and only while every entry is a song of the server:
 * a queue with local or other-server songs is left alone, so the server keeps its last queue.
 */
@Singleton
class NavidromePlayQueueSync @Inject constructor(
    private val api: NavidromeApiService,
    private val repository: NavidromeRepository,
    private val musicDao: MusicDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    @AppScope private val appScope: CoroutineScope
) {
    @Volatile
    private var saveEnabled = false
    private var scheduler: PlayQueueSaveScheduler? = null

    /** Whether a server is connected, so its queue can be loaded. */
    val isAvailable: StateFlow<Boolean> = repository.isLoggedInFlow

    val isSaveEnabledFlow: Flow<Boolean> = userPreferencesRepository.navidromeSyncPlayQueueFlow

    init {
        appScope.launch { isSaveEnabledFlow.collect { saveEnabled = it } }
    }

    suspend fun setSaveEnabled(enabled: Boolean) {
        userPreferencesRepository.setNavidromeSyncPlayQueue(enabled)
    }

    /** Starts following [engine]'s queue; MusicService calls this on the main thread. */
    fun attach(serviceScope: CoroutineScope, engine: DualPlayerEngine) {
        scheduler?.cancel()
        scheduler = PlayQueueSaveScheduler(
            scope = serviceScope,
            saveScope = appScope,
            debounceMs = SAVE_DEBOUNCE_MS,
            periodMs = SAVE_PERIOD_MS,
            capture = { if (saveEnabled && repository.isLoggedIn) engine.captureServerPlayQueue() else null },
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

    private suspend fun save(snapshot: PlayQueueSnapshot): Boolean =
        api.savePlayQueueState(snapshot.songIds, snapshot.currentIndex, snapshot.positionMs)
            .onFailure { Timber.w(it, "NavidromePlayQueue: saving the queue failed") }
            .isSuccess

    /**
     * The queue saved on the server, with library copies of its songs where the library has
     * them. Null when the server has no queue.
     */
    suspend fun loadServerQueue(): Result<NavidromeServerPlayQueue?> {
        if (!repository.isLoggedIn) return Result.failure(IllegalStateException("Not logged in"))
        val queue = api.loadPlayQueueState()
            // Servers without a saved queue may answer "not found" instead of an empty one.
            .recoverCatching { error -> if (error is SubsonicException && error.isNotFound) null else throw error }
            .getOrElse { return Result.failure(it) }
            ?: return Result.success(null)
        if (queue.songs.isEmpty()) return Result.success(null)

        val unifiedIds = queue.songs.mapTo(LinkedHashSet()) { repository.unifiedSongIdFor(it.id) }
        val librarySongs = HashMap<String, Song>()
        unifiedIds.chunked(ID_LOOKUP_CHUNK).forEach { chunk ->
            musicDao.getSongsByIdsListSimple(chunk).forEach { entity ->
                NavidromeSongUri.parseId(entity.contentUriString)?.let { librarySongs[it] = entity.toSong() }
            }
        }
        return Result.success(mapServerPlayQueue(queue, librarySongs))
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
    librarySongs: Map<String, Song>
): NavidromeServerPlayQueue? {
    if (queue.songs.isEmpty()) return null
    val songs = queue.songs.map { librarySongs[it.id] ?: it.toSong() }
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
    maxItems: Int = MAX_SAVED_QUEUE_ITEMS
): PlayQueueSnapshot? {
    if (songIds.isEmpty()) return null
    val current = currentIndex.coerceIn(0, songIds.lastIndex)
    if (songIds.size <= maxItems) return PlayQueueSnapshot(songIds, current, positionMs.coerceAtLeast(0L))
    val start = (current - maxItems / 10).coerceIn(0, songIds.size - maxItems)
    return PlayQueueSnapshot(
        songIds = songIds.subList(start, start + maxItems).toList(),
        currentIndex = current - start,
        positionMs = positionMs.coerceAtLeast(0L)
    )
}

private const val MAX_SAVED_QUEUE_ITEMS = 1_000

/** The server song id of [this] media item, or null for any other source. */
fun MediaItem.navidromeSongId(): String? =
    mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_NAVIDROME_ID)
        ?: mediaId.takeIf { it.startsWith("navidrome_") }?.substringAfter("navidrome_")
        ?: mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)?.let(NavidromeSongUri::parseId)

/**
 * The whole queue (not the crossfade window) when every entry is a server song; null otherwise.
 * Main thread.
 */
private fun DualPlayerEngine.captureServerPlayQueue(): PlayQueueSnapshot? {
    val player = masterPlayer
    val windowed = isUsingWindowedQueue()
    val fullQueue = if (windowed) getFullQueue() else null
    val count = fullQueue?.size ?: player.mediaItemCount
    if (count == 0) return null
    val ids = ArrayList<String>(count)
    for (index in 0 until count) {
        val item = fullQueue?.get(index) ?: player.getMediaItemAt(index)
        ids += item.navidromeSongId() ?: return null
    }
    val current = if (windowed) getCurrentAbsoluteIndex() else player.currentMediaItemIndex
    return playQueueSnapshot(ids, current, player.currentPosition)
}

/**
 * Debounces queue saves: [requestSave] waits [debounceMs] for more changes, and while playing a
 * save runs every [periodMs]. [capture] runs in [scope] (the player's thread); saves run one at
 * a time in [saveScope], so a newer request doesn't cancel a request already sent, and a queue
 * the server already has isn't sent again.
 *
 * Nothing is saved until playback starts: the queue restored at start-up would otherwise
 * overwrite a newer one another device saved, before the user can continue from it.
 */
internal class PlayQueueSaveScheduler(
    private val scope: CoroutineScope,
    private val saveScope: CoroutineScope,
    private val debounceMs: Long,
    private val periodMs: Long,
    private val capture: () -> PlayQueueSnapshot?,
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
        val snapshot = capture() ?: return
        saveScope.launch {
            saveMutex.withLock {
                if (snapshot.isSameAs(lastSaved)) return@withLock
                if (save(snapshot)) lastSaved = snapshot
            }
        }
    }
}
