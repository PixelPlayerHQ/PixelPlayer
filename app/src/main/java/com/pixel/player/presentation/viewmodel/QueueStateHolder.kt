package com.pixel.player.presentation.viewmodel

import androidx.media3.common.MediaItem
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.shuffle.RuleBasedShuffle
import com.pixel.player.data.shuffle.ShuffleRules
import com.pixel.player.data.shuffle.ShuffleRulesSource
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.QueueUtils
import com.pixel.player.utils.orderBeforeShuffle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * O(1)-memory immutable list for queues whose entries all share the same playlist id (including null),
 * avoiding N-element array allocations on large (up to 10,000-track) shuffles.
 */
private class UniformPlaylistIdList(
    override val size: Int,
    private val value: String?
) : AbstractList<String?>(), RandomAccess {
    override fun get(index: Int): String? {
        if (index !in 0 until size) {
            throw IndexOutOfBoundsException("Index: $index, Size: $size")
        }
        return value
    }
}

/**
 * Where each entry [queued] now, as (media id, playlist id), was in [original], the order from
 * before shuffle was turned on; null for songs added since. A song queued more than once is
 * matched copy by copy: by [savedPositions], the position an entry was tagged with if any, then
 * by its playlist. Copies [queuedByHand] are matched after the others, whose place it more likely is.
 */
internal fun originalPositions(
    original: List<Song>,
    originalPlaylistIds: List<String?>?,
    queued: List<Pair<String, String?>>,
    savedPositions: List<Int?>? = null,
    queuedByHand: List<Boolean>? = null,
): List<Int?> {
    val unclaimed = HashMap<String, MutableList<Int>>(queued.size)
    fun offer(index: Int) {
        unclaimed.getOrPut(queued[index].first) { ArrayList(1) }.add(index)
    }
    for (index in queued.indices) if (queuedByHand?.get(index) != true) offer(index)
    if (queuedByHand != null) for (index in queued.indices) if (queuedByHand[index]) offer(index)
    val kept = BooleanArray(original.size)
    val positions = arrayOfNulls<Int>(queued.size)

    fun claim(originalIndex: Int, matches: (Int) -> Boolean) {
        val copies = unclaimed[original[originalIndex].id] ?: return
        val position = copies.indexOfFirst(matches)
        if (position < 0) return
        positions[copies.removeAt(position)] = originalIndex
        kept[originalIndex] = true
    }

    savedPositions?.forEachIndexed { queuedIndex, position ->
        // An order set since then can have another entry there.
        if (position == null || position !in original.indices || kept[position]) return@forEachIndexed
        if (originalPlaylistIds != null && originalPlaylistIds[position] != queued[queuedIndex].second) {
            return@forEachIndexed
        }
        claim(position) { it == queuedIndex }
    }
    if (originalPlaylistIds != null) {
        for (index in original.indices) {
            if (kept[index]) continue
            claim(index) { queuedIndex -> queued[queuedIndex].second == originalPlaylistIds[index] }
        }
    }
    for (index in original.indices) if (!kept[index]) claim(index) { true }
    return positions.asList()
}

/**
 * Manages queue shuffle state.
 * Extracted from PlayerViewModel to improve modularity.
 *
 * This class handles the original queue order for shuffle/unshuffle operations.
 */
@Singleton
class QueueStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val shuffleRulesSource: ShuffleRulesSource
) {

    companion object {
        /**
         * Shuffle All, the shuffle tile, play-random and whole-library shuffle queue up to this
         * many songs. The queue is attached in batches and the crossfade window is completed
         * before each swap, so large queues stay intact; the bound keeps the queue snapshot and
         * the session timeline from growing without limit on extreme libraries.
         */
        const val SHUFFLE_ALL_SONG_LIMIT = 10_000
    }

    private val _queueOrigin = MutableStateFlow(QueueOrigin())

    /**
     * Kept here because the queue outlives the activity that started it, and can be started without
     * one or from the window that opens a file. Whoever starts another queue sets it.
     */
    val queueOrigin: StateFlow<QueueOrigin> = _queueOrigin.asStateFlow()

    fun updateQueueOrigin(change: (QueueOrigin) -> QueueOrigin) = _queueOrigin.update(change)

    private var _originalQueueOrder: List<Song> = emptyList()
    val originalQueueOrder: List<Song> get() = _originalQueueOrder

    private var _originalQueuePlaylistIds: List<String?>? = null

    /**
     * The playlist each entry of [originalQueueOrder] was queued from, by position, with null for
     * an entry that has none. Null when that is not known. Kept by position because the order can
     * hold a song twice, once from a playlist and once added by hand, and only the place of each
     * copy tells them apart.
     */
    val originalQueuePlaylistIds: List<String?>? get() = _originalQueuePlaylistIds

    /**
     * Set original queue order (for updates during playback), with the playlist of each entry
     * when known. [playlistIds] that do not line up with [queue] are dropped.
     */
    fun setOriginalQueueOrder(queue: List<Song>, playlistIds: List<String?>? = null) {
        _originalQueueOrder = if (queue is ImmutableList<Song>) {
            queue
        } else {
            queue.toPersistentList()
        }
        _originalQueuePlaylistIds = playlistIds
            ?.takeIf { it.size == queue.size }
            ?.let { ids ->
                when (ids) {
                    is UniformPlaylistIdList,
                    is ImmutableList<*> -> ids
                    else -> {
                        if (ids.isEmpty()) {
                            emptyList()
                        } else {
                            val first = ids[0]
                            if (ids.all { it == first }) {
                                UniformPlaylistIdList(ids.size, first)
                            } else {
                                ids.toPersistentList()
                            }
                        }
                    }
                }
            }
    }

    /**
     * Check if original queue is empty.
     */
    fun hasOriginalQueue(): Boolean = _originalQueueOrder.isNotEmpty()

    /**
     * The indices of [queued], the entries of the queue now, in the order from before shuffle was
     * turned on. Songs added since follow at the end, or stay behind the song they follow when
     * they were queued by hand. Removed ones stay removed.
     */
    suspend fun unshuffledOrder(queued: List<MediaItem>): List<Int> {
        val original = _originalQueueOrder
        val originalPlaylistIds = _originalQueuePlaylistIds
        return withContext(Dispatchers.Default) {
            val queuedByHand = queued.map(MediaItemBuilder::isQueuedByHand)
            val positions = originalPositions(
                original = original,
                originalPlaylistIds = originalPlaylistIds,
                queued = queued.map { it.mediaId to MediaItemBuilder.playlistIdOf(it) },
                savedPositions = queued.map(MediaItemBuilder::originalPositionOf),
                queuedByHand = queuedByHand
            )
            orderBeforeShuffle(positions, queuedByHand)
        }
    }

    @Volatile
    private var queueRestoreJob: Job? = null

    /**
     * While [job] runs, the saved queue is on its way back into the player, which holds none of it
     * at first and then only the songs around the current one.
     */
    fun trackQueueRestore(job: Job) {
        queueRestoreJob = job
    }

    private var restoringQueueSource: (() -> suspend (List<MediaItem>) -> List<MediaItem>)? = null

    /**
     * While the player holds only part of the restored queue: completes the raw items of the
     * presented player with the songs still missing. Read it together with those items; it can be
     * called later, also after the player was cleared.
     */
    val restoringQueue: (suspend (held: List<MediaItem>) -> List<MediaItem>)?
        get() = restoringQueueSource?.invoke()

    /** Sets what [restoringQueue] is read from, or null once nothing is missing any more. */
    fun setRestoringQueue(source: (() -> suspend (List<MediaItem>) -> List<MediaItem>)?) {
        restoringQueueSource = source
    }

    @Volatile
    private var queueAttachJob: Job? = null

    /**
     * While [job] runs, the player holds only part of a queue that was just started: the first
     * song plays at once and the rest is loaded and attached around it. The job belongs to the
     * playback, so it goes on without the screen that started it until [cancelQueueAttach].
     */
    fun trackQueueAttach(job: Job) {
        queueAttachJob = job
    }

    /** Stops attaching a queue that another one replaces or that was closed. */
    fun cancelQueueAttach() {
        queueAttachJob?.cancel()
        queueAttachJob = null
    }

    /** Whether songs of the queue are still missing from the player. */
    val isQueueIncomplete: Boolean
        get() = queueAttachJob?.isActive == true || queueRestoreJob?.isActive == true

    /**
     * Waits until the player holds all of a restored or just started queue; reading or editing it
     * earlier would lose the songs still missing. Returns whether there was anything to wait for.
     */
    suspend fun awaitRestoredQueue(): Boolean {
        var waited = false
        while (true) {
            val job = queueAttachJob?.takeIf { it.isActive }
                ?: queueRestoreJob?.takeIf { it.isActive }
                ?: return waited
            waited = true
            job.join()
        }
    }

    /**
     * The songs a whole-library shuffle mixes, in library order, always holding [currentSong].
     * [storageFilter] is the one the Library shows its songs with, so a shuffle never plays songs
     * the user has filtered out. Samples song ids first so large libraries never materialize all
     * [Song] rows in memory. Bounded by [SHUFFLE_ALL_SONG_LIMIT].
     */
    suspend fun libraryShuffleSource(
        currentSong: Song,
        storageFilter: StorageFilter = StorageFilter.ALL
    ): List<Song> {
        val sortedIds = musicRepository.getSongIdsSorted(SortOption.SongDefaultOrder, storageFilter)
        val selectedIds = withContext(Dispatchers.Default) {
            QueueUtils.sampleLibraryIds(
                sortedIds = sortedIds.map(Long::toString),
                currentSongId = currentSong.id,
                limit = SHUFFLE_ALL_SONG_LIMIT
            )
        }
        val idsToFetch = selectedIds.filter { it != currentSong.id }
        val songsById = if (idsToFetch.isEmpty()) {
            emptyMap()
        } else {
            musicRepository.getSongsByIdsOnce(idsToFetch).associateBy { it.id }
        }
        return withContext(Dispatchers.Default) {
            val result = ArrayList<Song>(selectedIds.size)
            for (id in selectedIds) {
                if (id == currentSong.id) {
                    result.add(currentSong)
                } else {
                    songsById[id]?.let(result::add)
                }
            }
            result
        }
    }

    /** The shuffle rules from Playback settings, applied by every shuffle. */
    suspend fun shuffleRules(): ShuffleRules = shuffleRulesSource.load()

    /**
     * Prepares a list for shuffled playback.
     * 1. Saves original queue, with every entry queued from [playlistId].
     * 2. Starts with [startSong], or a random song when it is null or not in [songs]; with
     *    active shuffle rules that random song is the first the rules pick.
     * 3. Creates a shuffled list starting with that song.
     * Runs the heavy shuffle computation on Default dispatcher to avoid UI stalls.
     */
    suspend fun prepareShuffledQueueSuspending(
        songs: List<Song>,
        startAtZero: Boolean = false,
        playlistId: String? = null,
        startSong: Song? = null
    ): Pair<List<Song>, Song>? {
        if (songs.isEmpty()) return null

        val rules = shuffleRules()
        val requestedIndex = startSong
            ?.let { start -> songs.indexOfFirst { it.id == start.id } }
            ?.takeIf { it >= 0 }
        setOriginalQueueOrder(songs, UniformPlaylistIdList(songs.size, playlistId))

        if (requestedIndex == null && rules.isActive) {
            val ordered = withContext(Dispatchers.Default) { RuleBasedShuffle.songs(songs, rules) }
            return Pair(ordered, ordered.first())
        }
        val startIndex = requestedIndex ?: songs.indices.random()
        val shuffledQueue = withContext(Dispatchers.Default) {
            QueueUtils.buildAnchoredShuffleQueueSuspending(songs, startIndex, startAtZero, rules = rules)
        }
        return Pair(shuffledQueue, songs[startIndex])
    }
}
