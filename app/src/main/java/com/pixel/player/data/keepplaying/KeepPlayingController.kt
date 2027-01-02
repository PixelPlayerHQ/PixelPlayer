package com.pixel.player.data.keepplaying

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.pixel.player.data.media.cloudUri
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.presentation.viewmodel.QueueStateHolder
import com.pixel.player.utils.MediaItemBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keep playing and Start radio: adds similar songs when the queue is about to end.
 *
 * MusicService attaches it to the player engine and calls [onPlaybackChanged] when the queue,
 * the current song, play/pause, the repeat mode or a crossfade changes. When Keep playing is on,
 * or the queue was started with [beginRadio], and one of the last two songs is playing (with no
 * repeat or circular playback), one job at a time asks [KeepPlayingEngine] for a batch and
 * appends it. Everything here runs on the main thread.
 */
@Singleton
class KeepPlayingController @Inject constructor(
    private val keepPlayingEngine: KeepPlayingEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val queueStateHolder: QueueStateHolder,
) {
    private val _addedMediaIds = MutableStateFlow<Set<String>>(emptySet())

    /** Queued songs that Keep playing or a radio added; the queue labels them. */
    val addedMediaIds: StateFlow<Set<String>> = _addedMediaIds.asStateFlow()

    /** Why each song of [addedMediaIds] was added; read on demand by "Why this song?". */
    @Volatile
    private var addedReasons: Map<String, List<MixReason>> = emptyMap()

    private var playerEngine: DualPlayerEngine? = null
    private var scope: CoroutineScope? = null
    private var preferenceJob: Job? = null
    private val fetch = SingleFlight()
    private var enabled = false

    /** First song of a queue started with Start radio; that queue continues even with Keep playing off. */
    private var radioSeedId: String? = null

    /** Whether the radio queue has reached the player; a queue without its seed afterwards ends the radio. */
    private var radioQueueSeen = false

    /** Last song of the queue whose added songs the user cleared: nothing more until the queue's end changes. */
    private var dismissedTailId: String? = null

    /** End of the queue (last song, queue length) a batch came back empty for; not asked again. */
    private var exhaustedTail: Pair<String, Int>? = null

    /** A batch for the end of the queue it names, appended once no crossfade runs and music plays. */
    private var pendingBatch: Pair<Pair<String, Int>, List<KeepPlayingPick>>? = null

    /** Waits for the queue to settle before deciding to add songs. */
    private var settleJob: Job? = null

    /** Songs added in this process, oldest first, so later batches do not bring them back. */
    private val sessionAddedIds = LinkedHashSet<String>()

    fun attach(engine: DualPlayerEngine, scope: CoroutineScope) {
        playerEngine = engine
        this.scope = scope
        preferenceJob?.cancel()
        preferenceJob = scope.launch {
            userPreferencesRepository.keepPlayingSimilarSongsFlow.collect { isEnabled ->
                enabled = isEnabled
                onPlaybackChanged()
            }
        }
    }

    fun detach() {
        preferenceJob?.cancel()
        preferenceJob = null
        fetch.cancel()
        settleJob?.cancel()
        settleJob = null
        pendingBatch = null
        playerEngine = null
        scope = null
    }

    /** Why Keep playing added [songId], or null when it did not add it. */
    fun reasonsFor(songId: String): List<MixReason>? =
        addedReasons[songId]?.takeIf { songId in _addedMediaIds.value }

    /** The next queue that starts with [seedSongId] is a radio: it keeps getting similar songs. */
    fun beginRadio(seedSongId: String) {
        radioSeedId = seedSongId
        radioQueueSeen = false
        dismissedTailId = null
        exhaustedTail = null
    }

    /** The seed to save with the queue of [player] when it is a radio. */
    fun radioSeedOf(player: Player): String? = radioSeedId?.takeIf { seed ->
        radioQueueSeen || (player.mediaItemCount > 0 && player.getMediaItemAt(0).mediaId == seed)
    }

    /** The saved queue that is being restored was a radio that started with [seedSongId]. */
    fun restoreRadio(seedSongId: String) {
        beginRadio(seedSongId)
        radioQueueSeen = true
    }

    /**
     * Removes the upcoming songs Keep playing added. Nothing more is added to this queue until
     * its last song changes (a new queue, or songs the user adds).
     */
    fun clearAddedSongs() {
        // During a crossfade the user sees, and edits, the incoming player's queue.
        val player = playerEngine?.presentedPlayer ?: return
        val added = _addedMediaIds.value
        if (added.isEmpty()) return
        val toRemove = upcomingAddedIndicesDescending(
            timeline = player.currentTimeline,
            currentIndex = player.currentMediaItemIndex,
            shuffleModeEnabled = player.shuffleModeEnabled
        ) { index -> player.getMediaItemAt(index).mediaId in added }
        // Remove contiguous runs from highest index downwards so earlier indices stay valid.
        var cursor = 0
        while (cursor < toRemove.size) {
            val end = toRemove[cursor] + 1
            var start = toRemove[cursor]
            while (cursor + 1 < toRemove.size && toRemove[cursor + 1] == start - 1) {
                cursor++
                start = toRemove[cursor]
            }
            player.removeMediaItems(start, end)
            cursor++
        }
        dismissedTailId = lastIdInPlayOrder(player)
        pendingBatch = null
        pruneAddedIds(player)
    }

    /** The queue, the current song, play/pause, the repeat mode, a crossfade or the setting changed. */
    fun onPlaybackChanged() {
        val engine = playerEngine ?: return
        val player = engine.masterPlayer
        if (_addedMediaIds.value.isNotEmpty()) pruneAddedIds(player)
        if (!engine.isTransitionRunning() && player.playWhenReady) {
            pendingBatch?.let { (tail, songs) ->
                pendingBatch = null
                append(engine, tail, songs)
            }
        }
        settleJob?.cancel()
        settleJob = null
        if (fetch.isRunning || queueTailToExtend(engine, player) == null) return
        val launchScope = scope ?: return
        // Playback sets the first song alone and attaches the rest of a long queue later, so the
        // end of the queue is only known once it is whole.
        settleJob = launchScope.launch {
            delay(QUEUE_SETTLE_MS)
            queueStateHolder.awaitRestoredQueue()
            startFetch()
        }
    }

    /** The end of the queue (last song, queue length) when it should get more songs now. */
    private fun queueTailToExtend(engine: DualPlayerEngine, player: Player): Pair<String, Int>? {
        val state = KeepPlayingQueueState(
            itemCount = player.mediaItemCount,
            remainingAfterCurrent = remainingAfterCurrent(player, limit = KeepPlayingPolicy.TRIGGER_TAIL),
            repeatMode = player.repeatMode,
            circularQueuePlayback = engine.circularQueuePlayback,
            queueInTransition = engine.isTransitionRunning(),
            playWhenReady = player.playWhenReady,
        )
        if (!KeepPlayingPolicy.shouldExtend(isActive(player), state)) return null
        val lastId = lastIdInPlayOrder(player) ?: return null
        // A live station never ends, and similar songs mean nothing after one.
        if (RadioStationMedia.isStation(lastId)) return null
        if (lastId == dismissedTailId) return null
        return (lastId to player.mediaItemCount).takeIf { it != exhaustedTail }
    }

    private fun startFetch() {
        val engine = playerEngine ?: return
        val player = engine.masterPlayer
        if (fetch.isRunning) return
        val tail = queueTailToExtend(engine, player) ?: return
        val tailIds = tailIdsInPlayOrder(player, KeepPlayingPolicy.SEED_COUNT)
        val excludedIds = HashSet<String>(player.mediaItemCount + sessionAddedIds.size).apply {
            for (i in 0 until player.mediaItemCount) add(player.getMediaItemAt(i).mediaId)
            addAll(sessionAddedIds)
        }
        val youTubeTail = youTubeTail(player)
        val launchScope = scope ?: return
        fetch.launch(launchScope) {
            val picks = try {
                if (youTubeTail != null) {
                    keepPlayingEngine.youTubeContinuationFor(youTubeTail, excludedIds, KeepPlayingPolicy.BATCH_SIZE)
                } else {
                    keepPlayingEngine.continuationFor(tailIds, excludedIds, KeepPlayingPolicy.BATCH_SIZE)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag(TAG).w(e, "Could not choose songs to keep playing")
                // Without a connection nothing is known about this end of the queue: the next change asks again.
                if (e is YouTubeException && e.problem == YouTubeProblem.OFFLINE) return@launch
                emptyList()
            }
            pendingBatch = tail to picks
            // Once this job has finished: appends the batch, or looks at what changed meanwhile.
            launchScope.launch { onPlaybackChanged() }
        }
    }

    /**
     * The last song when YouTube Music goes on from it: a song from there, or in a station from
     * there a file of the user's own that took the place of one. That one has the address of the
     * last song from there, for a station that has to be started anew. A queue without any song
     * from YouTube Music never gets one.
     */
    private fun youTubeTail(player: Player): Song? {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val lastIndex = timeline.getLastWindowIndex(player.shuffleModeEnabled)
        if (lastIndex == C.INDEX_UNSET) return null
        val last = player.getMediaItemAt(lastIndex)
        var youTubeItem = last
        if (!YouTubeIds.isSongId(last.mediaId)) {
            if (!isRadioQueue(player)) return null
            var index = lastIndex
            while (!YouTubeIds.isSongId(youTubeItem.mediaId)) {
                index = timeline.getPreviousWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
                if (index == C.INDEX_UNSET) return null
                youTubeItem = player.getMediaItemAt(index)
            }
            val isStation = radioSeedId?.let(YouTubeIds::isSongId) == true ||
                keepPlayingEngine.isFromYouTubeStation(last.mediaId)
            if (!isStation) return null
        }
        return Song.emptySong().copy(
            id = last.mediaId,
            title = last.mediaMetadata.title?.toString().orEmpty(),
            artist = last.mediaMetadata.artist?.toString().orEmpty(),
            contentUriString = youTubeItem.cloudUri().orEmpty(),
        )
    }

    private fun append(engine: DualPlayerEngine, tail: Pair<String, Int>, picks: List<KeepPlayingPick>) {
        val player = engine.masterPlayer
        if (picks.isEmpty()) {
            exhaustedTail = tail
            return
        }
        // Something changed while the songs were chosen: a new queue, which may hold just its first
        // song yet, an edit, a skip back, the repeat mode, or Keep playing is off.
        if (queueStateHolder.isQueueIncomplete || queueTailToExtend(engine, player) != tail) return
        val queuedIds = HashSet<String>(player.mediaItemCount).apply {
            for (i in 0 until player.mediaItemCount) add(player.getMediaItemAt(i).mediaId)
        }
        val fresh = picks.filter { it.song.id !in queuedIds }
        if (fresh.isEmpty()) {
            exhaustedTail = tail
            return
        }
        val endedAtLastSong = player.playbackState == Player.STATE_ENDED
        val firstNewIndex = player.mediaItemCount
        player.addMediaItems(fresh.map { MediaItemBuilder.build(it.song) })
        if (endedAtLastSong && player.playWhenReady) player.seekTo(firstNewIndex, 0L)

        for (pick in fresh) sessionAddedIds += pick.song.id
        while (sessionAddedIds.size > MAX_SESSION_ADDED) sessionAddedIds.remove(sessionAddedIds.first())
        // Reasons are only ever read for queued added songs, so stale entries are pruned with them.
        addedReasons = addedReasons.filterKeys { it in _addedMediaIds.value } + fresh.associate { it.song.id to it.reasons }
        _addedMediaIds.value = _addedMediaIds.value + fresh.map { it.song.id }
        exhaustedTail = null
        Timber.tag(TAG).d("Added %d songs to keep playing", fresh.size)
    }

    private fun isActive(player: Player): Boolean = enabled || isRadioQueue(player)

    /**
     * A radio starts with its seed as the first song and lasts while the seed is anywhere in the
     * queue: turning shuffle on puts the playing song in front of it.
     */
    private fun isRadioQueue(player: Player): Boolean {
        val seed = radioSeedId ?: return false
        val count = player.mediaItemCount
        if (!radioQueueSeen) {
            radioQueueSeen = count > 0 && player.getMediaItemAt(0).mediaId == seed
            return radioQueueSeen
        }
        for (index in 0 until count) {
            if (player.getMediaItemAt(index).mediaId == seed) return true
        }
        // The seed can be among the songs still missing. Nothing is added before the queue is whole.
        if (count == 0 || queueStateHolder.isQueueIncomplete) return count > 0
        radioSeedId = null
        radioQueueSeen = false
        return false
    }

    private fun pruneAddedIds(player: Player) {
        val added = _addedMediaIds.value
        if (added.isEmpty()) return
        val queued = HashSet<String>(player.mediaItemCount)
        for (i in 0 until player.mediaItemCount) {
            val id = player.getMediaItemAt(i).mediaId
            if (id in added) queued += id
        }
        if (queued.size != added.size) _addedMediaIds.value = queued
    }

    private fun remainingAfterCurrent(player: Player, limit: Int): Int {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return 0
        var index = player.currentMediaItemIndex
        var remaining = 0
        while (remaining < limit) {
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET) break
            remaining++
        }
        return remaining
    }

    private fun lastIdInPlayOrder(player: Player): String? {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val last = timeline.getLastWindowIndex(player.shuffleModeEnabled)
        return if (last == C.INDEX_UNSET) null else player.getMediaItemAt(last).mediaId
    }

    /** Up to [count] ids from the end of the queue in play order, the last song last. */
    private fun tailIdsInPlayOrder(player: Player, count: Int): List<String> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val ids = ArrayList<String>(count)
        var index = timeline.getLastWindowIndex(player.shuffleModeEnabled)
        while (index != C.INDEX_UNSET && ids.size < count) {
            ids += player.getMediaItemAt(index).mediaId
            index = timeline.getPreviousWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        ids.reverse()
        return ids
    }

    private companion object {
        const val TAG = "KeepPlaying"
        const val MAX_SESSION_ADDED = 500
        const val QUEUE_SETTLE_MS = 3_000L
    }
}

/**
 * Raw timeline indices of upcoming songs (in play order after [currentIndex], respecting
 * [shuffleModeEnabled]) matching [isAdded], sorted descending for safe removal.
 */
internal fun upcomingAddedIndicesDescending(
    timeline: Timeline,
    currentIndex: Int,
    shuffleModeEnabled: Boolean,
    isAdded: (Int) -> Boolean
): List<Int> {
    if (timeline.isEmpty || currentIndex !in 0 until timeline.windowCount) return emptyList()
    val indices = ArrayList<Int>()
    var index = timeline.getNextWindowIndex(currentIndex, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    var visited = 0
    while (index != C.INDEX_UNSET && visited < timeline.windowCount) {
        if (isAdded(index)) indices += index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
        visited++
    }
    indices.sortDescending()
    return indices
}
