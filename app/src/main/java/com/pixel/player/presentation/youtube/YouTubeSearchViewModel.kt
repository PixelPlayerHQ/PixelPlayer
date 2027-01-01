package com.pixel.player.presentation.youtube

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.library.RecordingTitle
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.utils.artistNameKey
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** An entry of the results. Tracks carry the song they play. */
@Immutable
sealed interface YouTubeResult {
    val key: String

    data class Track(val row: YouTubeTrackRow) : YouTubeResult {
        override val key = "track_${row.track.videoId}"
    }

    data class Other(val item: YouTubeItem) : YouTubeResult {
        override val key = "${item.javaClass.simpleName}_${item.id}"
    }
}

@Immutable
data class YouTubeSearchUi(
    val query: String,
    val filter: YouTubeSearchFilter,
    val topResult: YouTubeResult? = null,
    val results: ImmutableList<YouTubeResult> = persistentListOf(),
    val continuation: String? = null,
) {
    val isEmpty: Boolean get() = topResult == null && results.isEmpty()
}

@Immutable
data class YouTubeDiscoverUi(
    val shelves: ImmutableList<YouTubeShelfUi>,
    val moods: ImmutableList<YouTubeMood>,
    val continuation: String?,
)

/**
 * The YouTube Music side of Search: results while there is a query, otherwise Discover. It asks
 * YouTube only while [isYouTubeScope] is true; what is under way when that ends is cancelled.
 */
@HiltViewModel
class YouTubeSearchViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    preferences: YouTubeMusicPreferences,
) : ViewModel() {

    /** Null until the setting is read. */
    val isEnabled: StateFlow<Boolean?> = preferences.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val wantsYouTube = savedState.getStateFlow(KEY_SCOPE, false)

    /** Whether Search looks on YouTube Music instead of in the library. */
    val isYouTubeScope: StateFlow<Boolean> = combine(preferences.enabled, wantsYouTube) { on, wanted -> on && wanted }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setYouTubeScope(youTube: Boolean) {
        savedState[KEY_SCOPE] = youTube
    }

    val filter: StateFlow<YouTubeSearchFilter> = savedState.getStateFlow(KEY_FILTER, YouTubeSearchFilter.ALL)

    fun setFilter(filter: YouTubeSearchFilter) {
        savedState[KEY_FILTER] = filter
    }

    private data class Request(val query: String, val filter: YouTubeSearchFilter, val attempt: Int)

    private val query = MutableStateFlow("")
    private val attempt = MutableStateFlow(0)
    private val _search = MutableStateFlow<YouTubeLoad<YouTubeSearchUi>?>(null)

    /** Null without a query. */
    val search: StateFlow<YouTubeLoad<YouTubeSearchUi>?> = _search.asStateFlow()
    private var searchJob: Job? = null
    private var moreJob: Job? = null

    /** The last request YouTube was asked. */
    private var sentRequest: Request? = null

    /** The request whose results [search] holds. */
    private var answeredRequest: Request? = null

    fun setQuery(text: String) {
        query.value = text.trim()
    }

    fun retrySearch() {
        attempt.value++
    }

    /** [request] is null while Search looks in the library. */
    private fun onRequest(request: Request?) {
        searchJob?.cancel()
        moreJob?.cancel()
        // The results are still there when the user comes back to them.
        if (request == null || request == answeredRequest) return
        answeredRequest = null
        if (request.query.isEmpty()) {
            sentRequest = null
            _search.value = null
            return
        }
        _search.value = YouTubeLoad.Loading
        searchJob = viewModelScope.launch {
            // Only typing waits for the next letter. Another filter or a retry searches at once.
            if (sentRequest?.query != request.query) delay(TYPING_PAUSE_MS)
            sentRequest = request
            val load = loadFromYouTube {
                catalog.get().search(request.query, request.filter).toUi(request.query, request.filter)
            }
            if (load is YouTubeLoad.Ready) answeredRequest = request
            _search.value = load
        }
    }

    fun loadMoreResults() {
        val shown = (_search.value as? YouTubeLoad.Ready)?.value ?: return
        val continuation = shown.continuation ?: return
        if (!isYouTubeScope.value || moreJob?.isActive == true) return
        moreJob = viewModelScope.launch {
            val page = loadFromYouTube {
                catalog.get().searchMore(continuation, shown.filter).toUi(shown.query, shown.filter)
            }
            // Read again: the songs may have been looked up anew in the meantime.
            val before = (_search.value as? YouTubeLoad.Ready)?.value ?: return@launch
            _search.value = YouTubeLoad.Ready(
                if (page is YouTubeLoad.Ready) {
                    before.copy(
                        results = (before.results + page.value.results).distinctBy { it.key }.toImmutableList(),
                        continuation = page.value.continuation
                    )
                } else {
                    // What is there stays. Scrolling to the end of it again does not ask forever.
                    before.copy(continuation = null)
                }
            )
        }
    }

    /** The same results with the songs the current settings play for them. */
    private suspend fun YouTubeSearchUi.withSongsAgain(): YouTubeSearchUi {
        val tracks = (listOfNotNull(topResult) + results).mapNotNull { (it as? YouTubeResult.Track)?.row?.track }
        val rows = library.get().rowsOf(tracks).associateBy { it.track.videoId }
        fun again(result: YouTubeResult): YouTubeResult =
            if (result is YouTubeResult.Track) YouTubeResult.Track(rows.getValue(result.row.track.videoId)) else result
        return copy(topResult = topResult?.let(::again), results = results.map(::again).toImmutableList())
    }

    /** YouTube Music likes to put the video of a song first. The song itself is what people play. */
    private fun YouTubeItem.asRecordingAmong(items: List<YouTubeItem>): YouTubeItem {
        if (this !is YouTubeTrack || !isVideo) return this
        val title = RecordingTitle.keyOf(title)
        val artistNames = artists.mapTo(HashSet()) { artistNameKey(it.name) }
        return items.firstOrNull { item ->
            item is YouTubeTrack && !item.isVideo && RecordingTitle.keyOf(item.title) == title &&
                item.artists.any { artistNameKey(it.name) in artistNames }
        } ?: this
    }

    private suspend fun YouTubeSearchPage.toUi(query: String, filter: YouTubeSearchFilter): YouTubeSearchUi {
        val topResult = topResult?.asRecordingAmong(items)
        val all = listOfNotNull(topResult) + items
        val rows = library.get().rowsOf(all.filterIsInstance<YouTubeTrack>()).associateBy { it.track.videoId }
        fun resultOf(item: YouTubeItem): YouTubeResult =
            (item as? YouTubeTrack)?.let { rows[it.videoId] }?.let(YouTubeResult::Track) ?: YouTubeResult.Other(item)

        val top = topResult?.let(::resultOf)
        return YouTubeSearchUi(
            query = query,
            filter = filter,
            topResult = top,
            results = items.map(::resultOf).distinctBy { it.key }.filter { it.key != top?.key }.toImmutableList(),
            continuation = continuation
        )
    }

    private val _discover = MutableStateFlow<YouTubeLoad<YouTubeDiscoverUi>>(YouTubeLoad.Loading)
    val discover: StateFlow<YouTubeLoad<YouTubeDiscoverUi>> = _discover.asStateFlow()
    private var discoverJob: Job? = null

    /** Called when Discover comes on screen. Loads it once, and again after a failure. */
    fun loadDiscover() {
        if (!isYouTubeScope.value || discoverJob?.isActive == true || _discover.value is YouTubeLoad.Ready) return
        discoverJob = viewModelScope.launch {
            _discover.value = YouTubeLoad.Loading
            _discover.value = loadFromYouTube {
                val feed = catalog.get().home()
                // Discover is useful without them.
                val moods = (loadFromYouTube { catalog.get().moods() } as? YouTubeLoad.Ready)?.value.orEmpty()
                YouTubeDiscoverUi(library.get().shelvesOf(feed.shelves), moods.toImmutableList(), feed.continuation)
            }
        }
    }

    fun loadMoreDiscover() {
        val shown = (_discover.value as? YouTubeLoad.Ready)?.value ?: return
        val continuation = shown.continuation ?: return
        if (!isYouTubeScope.value || discoverJob?.isActive == true) return
        discoverJob = viewModelScope.launch {
            val page = loadFromYouTube {
                val feed = catalog.get().homeMore(continuation)
                library.get().shelvesOf(feed.shelves) to feed.continuation
            }
            // Read again: the songs may have been looked up anew in the meantime.
            val before = (_discover.value as? YouTubeLoad.Ready)?.value ?: return@launch
            _discover.value = YouTubeLoad.Ready(
                if (page is YouTubeLoad.Ready) {
                    val (added, next) = page.value
                    before.copy(
                        shelves = (before.shelves + added).distinctBy { it.shelf.title }.toImmutableList(),
                        continuation = next
                    )
                } else {
                    before.copy(continuation = null)
                }
            )
        }
    }

    /** Looks up again which songs are the user's own files. YouTube is not asked for it. */
    private suspend fun refreshSongs() {
        // What is still loading may have read the setting before it changed.
        listOfNotNull(searchJob, moreJob, discoverJob).joinAll()
        // Starts over when a further page arrived while the songs were looked up.
        _search.update { load ->
            if (load is YouTubeLoad.Ready) YouTubeLoad.Ready(load.value.withSongsAgain()) else load
        }
        _discover.update { load ->
            if (load is YouTubeLoad.Ready) {
                val shelves = library.get().shelvesOf(load.value.shelves.map { it.shelf })
                YouTubeLoad.Ready(load.value.copy(shelves = shelves))
            } else {
                load
            }
        }
    }

    // Last, because it uses the properties above.
    init {
        viewModelScope.launch {
            isYouTubeScope.collect { isYouTube -> if (!isYouTube) discoverJob?.cancel() }
        }
        viewModelScope.launch {
            combine(isYouTubeScope, query, filter, attempt) { isYouTube, query, filter, attempt ->
                if (isYouTube) Request(query, filter, attempt) else null
            }.distinctUntilChanged().collect { onRequest(it) }
        }
        viewModelScope.launch {
            preferences.preferOwnFiles.distinctUntilChanged().drop(1).collectLatest { refreshSongs() }
        }
    }

    private companion object {
        const val KEY_SCOPE = "youtube_scope"
        const val KEY_FILTER = "youtube_filter"
        const val TYPING_PAUSE_MS = 450L
    }
}
