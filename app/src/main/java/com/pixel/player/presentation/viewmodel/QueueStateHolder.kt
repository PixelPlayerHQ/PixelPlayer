package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.shuffle.RuleBasedShuffle
import com.pixel.player.data.shuffle.ShuffleRules
import com.pixel.player.data.shuffle.ShuffleRulesSource
import com.pixel.player.utils.QueueUtils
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

/** The order shuffle off goes back to, with the playlist of each entry when known. */
internal class RestoredQueueOrder(val songs: List<Song>, val playlistIds: List<String?>?)

/**
 * [original], the order from before shuffle was turned on, brought up to date with what is
 * [queued] now, as (media id, playlist id) in player order. Songs removed since stay removed, and
 * songs added since follow at the end. A song queued more than once is matched copy by copy, by
 * its playlist first. [songAt] is the song of a queued entry, or null when it is unknown.
 */
internal fun restoredQueueOrder(
    original: List<Song>,
    originalPlaylistIds: List<String?>?,
    queued: List<Pair<String, String?>>,
    songAt: (Int) -> Song?,
): RestoredQueueOrder {
    val unclaimed = HashMap<String, MutableList<Int>>(queued.size)
    queued.forEachIndexed { index, (mediaId, _) -> unclaimed.getOrPut(mediaId) { ArrayList(1) }.add(index) }
    val kept = BooleanArray(original.size)
    val claimed = BooleanArray(queued.size)

    fun claim(originalIndex: Int, matches: (Int) -> Boolean) {
        val copies = unclaimed[original[originalIndex].id] ?: return
        val position = copies.indexOfFirst(matches)
        if (position < 0) return
        claimed[copies.removeAt(position)] = true
        kept[originalIndex] = true
    }

    if (originalPlaylistIds != null) {
        for (index in original.indices) {
            claim(index) { queuedIndex -> queued[queuedIndex].second == originalPlaylistIds[index] }
        }
    }
    for (index in original.indices) if (!kept[index]) claim(index) { true }
    if (kept.all { it } && claimed.all { it }) return RestoredQueueOrder(original, originalPlaylistIds)

    val songs = ArrayList<Song>(queued.size)
    val playlistIds = originalPlaylistIds?.let { ArrayList<String?>(queued.size) }
    for (index in original.indices) {
        if (!kept[index]) continue
        songs += original[index]
        playlistIds?.add(originalPlaylistIds[index])
    }
    for (index in queued.indices) {
        if (claimed[index]) continue
        val song = songAt(index) ?: continue
        songs += song
        playlistIds?.add(queued[index].second)
    }
    return RestoredQueueOrder(songs, playlistIds)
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
