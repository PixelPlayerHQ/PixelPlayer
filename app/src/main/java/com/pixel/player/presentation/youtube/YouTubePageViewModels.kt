package com.pixel.player.presentation.youtube

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeRadio
import com.pixel.player.data.youtube.YouTubeStation
import com.pixel.player.data.youtube.YouTubeStations
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeArtistPage
import com.pixel.player.data.youtube.model.YouTubeBrowseTarget
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.collectionRest
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An album or a playlist, as far as it is loaded. */
@Immutable
data class YouTubeCollectionUi(
    val page: YouTubeCollectionPage,
    /** In the order of the collection. A playlist can have a track more than once. */
    val rows: ImmutableList<YouTubeTrackRow>,
    val shelves: ImmutableList<YouTubeShelfUi>,
    /** Leads to further tracks; null once all are there. */
    val continuation: String?,
    /** Why the further tracks could not be loaded. */
    val moreProblem: YouTubeProblem? = null,
) {
    val isComplete: Boolean get() = continuation == null
    val ownFileCount: Int = rows.count { it.isOwnFile }
}

/** An album or a playlist of YouTube Music. */
@HiltViewModel
class YouTubeCollectionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val preferences: YouTubeMusicPreferences,
    private val accounts: dagger.Lazy<YouTubeAccounts>,
) : ViewModel() {
    private val browseId: String = checkNotNull(savedState["browseId"])

    private val _state = MutableStateFlow<YouTubeLoad<YouTubeCollectionUi>>(YouTubeLoad.Loading)
    val state: StateFlow<YouTubeLoad<YouTubeCollectionUi>> = _state.asStateFlow()
    private var loadJob: Job? = null

    /** Held from looking up the songs of tracks until they are shown, so that no row keeps an old one. */
    private val rowsMutex = Mutex()

    /** The ids of the songs that are saved in the library. */
    val savedIds: StateFlow<Set<String>> = library.get().observeSavedIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** How much of an album the user has. Null for a playlist, and while nothing of it or not all songs are there. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val completion: StateFlow<AlbumCompletion?> = state
        .map { load ->
            (load as? YouTubeLoad.Ready)?.value
                ?.takeIf { it.isComplete && it.page.header is YouTubeAlbum }
                ?.rows?.map { it.track }
        }
        .distinctUntilChanged()
        .flatMapLatest { tracks ->
            if (tracks.isNullOrEmpty()) flowOf(null) else library.get().observeCompletion(tracks)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        load()
        // Playlists can be private. Albums are the same for everyone.
        if (!browseId.startsWith(ALBUM_PREFIX)) {
            viewModelScope.launch {
                accounts.get().onChange {
                    loadJob?.cancelAndJoin()
                    // Not while rows are looked up, which would bring the old ones back.
                    rowsMutex.withLock { _state.value = YouTubeLoad.Loading }
                    load()
                }
            }
        }
        viewModelScope.launch {
            preferences.preferOwnFiles.collect {
                updateShown { shown ->
                    shown.copy(
                        rows = library.get().rowsOf(shown.rows.map { it.track }),
                        shelves = library.get().shelvesOf(shown.page.shelves)
                    )
                }
            }
        }
    }

    /** Shows the first tracks as soon as they are there, and goes on until the list is whole. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = YouTubeLoad.Loading
            val first = loadFromYouTube { preferences.whileEnabled { catalog.get().collection(browseId) } }
            when (first) {
                is YouTubeLoad.Ready -> {
                    val page = first.value.let { it.copy(tracks = it.tracks.of(it)) }
                    rowsMutex.withLock {
                        _state.value = YouTubeLoad.Ready(
                            YouTubeCollectionUi(
                                page = page,
                                rows = library.get().rowsOf(page.tracks),
                                shelves = library.get().shelvesOf(page.shelves),
                                continuation = page.continuation
                            )
                        )
                    }
                    loadRest()
                }
                is YouTubeLoad.Failed -> _state.value = first
                YouTubeLoad.Loading -> Unit
            }
        }
    }

    /** Goes on where the last try to load further tracks failed. */
    fun loadMore() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch { loadRest() }
    }

    private suspend fun loadRest() {
        updateShown { it.copy(moreProblem = null) }
        val shown = (_state.value as? YouTubeLoad.Ready)?.value ?: return
        val rest = loadFromYouTube {
            preferences.whileEnabled {
                catalog.get().collectionRest(shown.continuation, shown.rows.size) { page ->
                    updateShown { soFar ->
                        soFar.copy(
                            rows = (soFar.rows + library.get().rowsOf(page.tracks.of(soFar.page))).toImmutableList(),
                            continuation = page.continuation
                        )
                    }
                }
            }
        }
        if (rest is YouTubeLoad.Failed) updateShown { it.copy(moreProblem = rest.problem) }
    }

    private suspend fun updateShown(change: suspend (YouTubeCollectionUi) -> YouTubeCollectionUi) =
        rowsMutex.withLock {
            val shown = (_state.value as? YouTubeLoad.Ready)?.value ?: return@withLock
            _state.value = YouTubeLoad.Ready(change(shown))
        }

    /**
     * The songs of the whole collection, in its order, for everything that is done with all of them.
     * Waits for the ones that are still loading, and asks again for those that could not be loaded.
     */
    suspend fun allSongs(): YouTubeLoad<ImmutableList<Song>> {
        if ((_state.value as? YouTubeLoad.Ready)?.value?.isComplete == false) loadMore()
        loadJob?.join()
        return when (val load = _state.value) {
            is YouTubeLoad.Ready -> {
                val collection = load.value
                if (collection.isComplete) {
                    YouTubeLoad.Ready(collection.songs())
                } else {
                    // Without a problem the page was left, and nobody waits any more.
                    collection.moreProblem?.let { YouTubeLoad.Failed(it) } ?: YouTubeLoad.Loading
                }
            }
            is YouTubeLoad.Failed -> load
            YouTubeLoad.Loading -> YouTubeLoad.Loading
        }
    }

    /**
     * Saves those [songs] that stream. Of an album the ones the user has a file of are left out,
     * also when the page doesn't play the files.
     */
    fun save(songs: List<Song>) {
        val shown = (_state.value as? YouTubeLoad.Ready)?.value
        viewModelScope.launch {
            val files = if (shown?.page?.header is YouTubeAlbum) {
                library.get().ownCopies(shown.rows.map { it.track }).keys
            } else {
                emptySet()
            }
            library.get().save(songs.streamed().filter { YouTubeIds.videoIdOf(it.contentUriString) !in files })
        }
    }

    fun remove(songs: List<Song>) {
        viewModelScope.launch { library.get().remove(songs.streamed().map { it.id }) }
    }

    private companion object {
        const val ALBUM_PREFIX = "MPREb_"
    }
}

/** These tracks of [page] with its album, which decides the album in the library that they belong to. */
private fun List<YouTubeTrack>.of(page: YouTubeCollectionPage): List<YouTubeTrack> {
    val album = page.albumRef() ?: return this
    return map { it.copy(album = album) }
}

internal fun YouTubeCollectionUi.songs(): ImmutableList<Song> = rows.map { it.song }.toImmutableList()

/** The songs of YouTube Music among these, each once. */
internal fun List<Song>.streamed(): List<Song> =
    filter { YouTubeIds.isSongUri(it.contentUriString) }.distinctBy { it.id }

@Immutable
data class YouTubeArtistUi(
    val page: YouTubeArtistPage,
    val topTracks: ImmutableList<YouTubeTrackRow>,
    val shelves: ImmutableList<YouTubeShelfUi>,
)

@HiltViewModel
class YouTubeArtistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val preferences: YouTubeMusicPreferences,
) : ViewModel() {
    private val browseId: String = checkNotNull(savedState["browseId"])

    private val page = MutableStateFlow<YouTubeLoad<YouTubeArtistPage>>(YouTubeLoad.Loading)
    val state: StateFlow<YouTubeLoad<YouTubeArtistUi>> = page
        .withSongsOf(preferences) { page ->
            YouTubeArtistUi(
                page = page,
                topTracks = library.get().rowsOf(page.topTracks.distinctBy { it.videoId }),
                shelves = library.get().shelvesOf(page.shelves)
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, YouTubeLoad.Loading)
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            page.value = YouTubeLoad.Loading
            page.value = loadFromYouTube { preferences.whileEnabled { catalog.get().artist(browseId) } }
        }
    }
}

/** A mood, a chart or everything behind "More". */
@HiltViewModel
class YouTubeBrowseViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val preferences: YouTubeMusicPreferences,
    private val accounts: dagger.Lazy<YouTubeAccounts>,
) : ViewModel() {
    private val target = YouTubeBrowseTarget(
        browseId = checkNotNull(savedState["browseId"]),
        params = savedState.get<String>("params")?.takeIf { it.isNotEmpty() }
    )
    val title: String = savedState.get<String>("title").orEmpty()

    private val feed = MutableStateFlow<YouTubeLoad<YouTubeFeed>>(YouTubeLoad.Loading)
    val state: StateFlow<YouTubeLoad<ImmutableList<YouTubeShelfUi>>> = feed
        .withSongsOf(preferences) { library.get().shelvesOf(it.shelves) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, YouTubeLoad.Loading)
    private var loadJob: Job? = null

    private val _isClosed = MutableStateFlow(false)

    /** The page came from the recommendations of an account that isn't there any more. */
    val isClosed: StateFlow<Boolean> = _isClosed.asStateFlow()

    init {
        load()
        if (target.isPersonal) viewModelScope.launch { followAccount() }
    }

    /**
     * Another person must not see what was recommended to the one before, not even the title. The
     * same one only has to sign in again when YouTube asks for it, and then goes on here.
     */
    private suspend fun followAccount() {
        var owner: YouTubeAccount? = null
        accounts.get().account.withIndex().takeWhile { !_isClosed.value }.collect { (index, account) ->
            if (index == 0) {
                owner = account
                return@collect
            }
            if (account != null && account.name == owner?.name && account.handle == owner?.handle) {
                load()
                // YouTube may not have this page for the new sign-in.
                loadJob?.invokeOnCompletion {
                    if (feed.value == YouTubeLoad.Failed(YouTubeProblem.UNAVAILABLE)) _isClosed.value = true
                }
            } else {
                loadJob?.cancel()
                feed.value = YouTubeLoad.Loading
                _isClosed.value = true
            }
        }
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            feed.value = YouTubeLoad.Loading
            feed.value = loadFromYouTube { preferences.whileEnabled { catalog.get().browse(target) } }
        }
    }
}

/** Runs [action] when the user signs in or out, or the sign-in expires. Nothing personal may stay on a page then. */
private suspend fun YouTubeAccounts.onChange(action: suspend () -> Unit): Unit = account.drop(1).collect { action() }

/** What is loaded, with the songs its tracks play: again when the user wants their own files or not. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun <T, R> Flow<YouTubeLoad<T>>.withSongsOf(
    preferences: YouTubeMusicPreferences,
    resolve: suspend (T) -> R
): Flow<YouTubeLoad<R>> = combine(this, preferences.preferOwnFiles) { load, _ -> load }
    .mapLatest { load ->
        when (load) {
            is YouTubeLoad.Ready -> YouTubeLoad.Ready(resolve(load.value))
            is YouTubeLoad.Failed -> load
            YouTubeLoad.Loading -> YouTubeLoad.Loading
        }
    }

/** Starts stations, for Home and Discover. */
@HiltViewModel
class YouTubeStationsViewModel @Inject constructor(
    private val source: YouTubeStations,
    private val radio: dagger.Lazy<YouTubeRadio>,
    private val preferences: YouTubeMusicPreferences,
) : ViewModel() {

    /** A station that was asked for. It plays once its [songs] are there; the queue goes on by itself after them. */
    class Start internal constructor(val name: String, private val songs: Deferred<YouTubeLoad<List<Song>>>) {
        /** Gives the station up when the caller does. */
        suspend fun awaitSongs(): YouTubeLoad<List<Song>> = try {
            songs.await()
        } finally {
            songs.cancel()
        }
    }

    val stations: StateFlow<ImmutableList<YouTubeStation>> = source.stations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentListOf())

    private val _startingArtistId = MutableStateFlow<Long?>(null)

    /** The station whose songs are on their way. */
    val startingArtistId: StateFlow<Long?> = _startingArtistId.asStateFlow()

    private val _starts = Channel<Start>(Channel.CONFLATED)
    val starts = _starts.receiveAsFlow()
    private var startJob: Job? = null

    fun start(station: YouTubeStation) = start(station.artistName, station.artistId) { source.songsOf(station) }

    fun start(track: YouTubeTrack) = start(track.title, artistId = null) { radio.get().start(track) }

    /** Gives up a start that is under way, so that it does not play after its screen was left. */
    fun cancelStart() {
        startJob?.cancel()
        _startingArtistId.value = null
        while (_starts.tryReceive().isSuccess) Unit
    }

    /** The last tap wins. */
    private fun start(name: String, artistId: Long?, load: suspend () -> List<Song>) {
        startJob?.cancel()
        _startingArtistId.value = artistId
        val songs = viewModelScope.async { loadFromYouTube { preferences.whileEnabled(load) } }
        startJob = songs
        songs.invokeOnCompletion { if (startJob === songs) _startingArtistId.value = null }
        _starts.trySend(Start(name, songs))
    }
}
