package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SortOption
import com.lostf1sh.pixelplayeross.data.model.StorageFilter
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.shuffle.RuleBasedShuffle
import com.lostf1sh.pixelplayeross.data.shuffle.ShuffleRules
import com.lostf1sh.pixelplayeross.data.shuffle.ShuffleRulesSource
import com.lostf1sh.pixelplayeross.utils.QueueUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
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
         * many songs. The queue is attached in batches and the crossfade window is spliced back
         * after each swap, so large queues stay intact; the bound keeps the queue snapshot and
         * the session timeline from growing without limit on extreme libraries.
         */
        const val SHUFFLE_ALL_SONG_LIMIT = 10_000
    }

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
     * The songs a whole-library shuffle mixes, in library order, always holding [currentSong].
     * Samples song ids first so large libraries never materialize all [Song] rows in memory.
     * Bounded by [SHUFFLE_ALL_SONG_LIMIT].
     */
    suspend fun libraryShuffleSource(currentSong: Song): List<Song> {
        val sortedIds = musicRepository.getSongIdsSorted(
            SortOption.SongDefaultOrder,
            StorageFilter.ALL
        )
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
