package com.pixel.player.presentation.youtube

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.wholeCollection
import com.pixel.player.presentation.components.scrolledTopFade
import com.pixel.player.presentation.components.ConnectedToggleButtonRow
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.ShimmerBox
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateToTopLevelSafely
import com.pixel.player.presentation.screens.SearchFilterRow
import com.pixel.player.presentation.screens.albumCardBackground
import com.pixel.player.presentation.screens.rememberAlbumCardColors
import com.pixel.player.presentation.screens.searchListPadding
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.ui.theme.cachedGflexFont
import com.pixel.player.ui.theme.withTitleFont
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

private const val KEY_OPEN_DISCOVER = "open_youtube_discover"

/** YouTube Music's red, for its mark only. */
private val BrandRed = Color(0xFFFF4E45)

/**
 * Opens the Search tab on Discover. The tab comes back as it was left, so it is told what to show
 * through its entry; [YouTubeDiscoverRequests] picks that up.
 */
internal fun NavController.openYouTubeDiscover() {
    if (!navigateToTopLevelSafely(Screen.Search.route)) return
    // The tab may have been left with a page open on top of Search.
    popBackStack(Screen.Search.route, inclusive = false)
    currentBackStackEntry
        ?.takeIf { it.destination.route == Screen.Search.route }
        ?.savedStateHandle
        ?.set(KEY_OPEN_DISCOVER, true)
}

/** Calls [onOpen] once for every [openYouTubeDiscover]. Belongs on the Search screen. */
@Composable
internal fun YouTubeDiscoverRequests(onOpen: () -> Unit) {
    val entry = LocalLifecycleOwner.current as? NavBackStackEntry ?: return
    val currentOnOpen by rememberUpdatedState(onOpen)
    LaunchedEffect(entry) {
        entry.savedStateHandle.getStateFlow(KEY_OPEN_DISCOVER, false).collect { isRequested ->
            if (isRequested) {
                entry.savedStateHandle[KEY_OPEN_DISCOVER] = false
                currentOnOpen()
            }
        }
    }
}

/** Where Search looks: in the library or on YouTube Music. */
@Composable
internal fun YouTubeScopeSwitch(
    isYouTubeScope: Boolean,
    onScopeChange: (youTube: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val library = stringResource(R.string.youtube_scope_library)
    val youTubeMusic = stringResource(R.string.youtube_music)
    ConnectedToggleButtonRow(
        labels = remember(library, youTubeMusic) { persistentListOf(library, youTubeMusic) },
        selectedIndex = if (isYouTubeScope) 1 else 0,
        onSelect = { onScopeChange(it == 1) },
        modifier = modifier,
        leadingIcon = { index ->
            if (index == 1) {
                Icon(
                    painter = painterResource(R.drawable.ic_youtube_music),
                    contentDescription = null,
                    tint = BrandRed,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(18.dp)
                )
            }
        }
    )
}

private enum class YouTubeSearchMode { DISCOVER, RECENT_SEARCHES, RESULTS }

/**
 * Search in the YouTube Music scope: results for [query], and Discover without one. While
 * [recentSearches] are given, they show instead of Discover. [discoverListState] comes from outside,
 * so neither a search nor a look into the library loses the place in Discover.
 */
@Composable
internal fun YouTubeSearchContent(
    query: String,
    viewModel: YouTubeSearchViewModel,
    playerViewModel: PlayerViewModel,
    navController: NavController,
    playbackHighlightState: State<PlaybackHighlightState>,
    discoverListState: LazyListState,
    recentSearches: (@Composable () -> Unit)?,
    onSongOptions: (Song) -> Unit,
    onResultSelected: () -> Unit,
) {
    val actions = rememberYouTubeActions(navController, playerViewModel, onSongOptions)
    LaunchedEffect(viewModel, query) { viewModel.setQuery(query) }
    val mode = when {
        query.isNotBlank() -> YouTubeSearchMode.RESULTS
        recentSearches != null -> YouTubeSearchMode.RECENT_SEARCHES
        else -> YouTubeSearchMode.DISCOVER
    }
    ShimmerHost {
        Crossfade(
            targetState = mode,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            modifier = Modifier.fillMaxSize(),
            label = "youtube_search_mode"
        ) { shownMode ->
            when (shownMode) {
                YouTubeSearchMode.RESULTS -> YouTubeResults(
                    viewModel = viewModel,
                    playerViewModel = playerViewModel,
                    actions = actions,
                    playbackHighlightState = playbackHighlightState,
                    onResultSelected = onResultSelected
                )
                YouTubeSearchMode.RECENT_SEARCHES -> {
                    val shownSearches: (@Composable () -> Unit)? = rememberLastShown(recentSearches)
                    shownSearches?.invoke()
                }
                YouTubeSearchMode.DISCOVER -> YouTubeDiscover(
                    viewModel = viewModel,
                    playerViewModel = playerViewModel,
                    navController = navController,
                    actions = actions,
                    playbackHighlightState = playbackHighlightState,
                    listState = discoverListState
                )
            }
        }
    }
}

@Composable
private fun YouTubeDiscover(
    viewModel: YouTubeSearchViewModel,
    playerViewModel: PlayerViewModel,
    navController: NavController,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    listState: LazyListState,
) {
    // Leaving the scope cancels the request, also when the user is back before this has faded out.
    val isYouTubeScope by viewModel.isYouTubeScope.collectAsStateWithLifecycle()
    val accountChanges by viewModel.accountChanges.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, isYouTubeScope, accountChanges) { viewModel.loadDiscover() }
    // Another account's Discover starts at the top. The first account is no change.
    var shownAccount by rememberSaveable { mutableIntStateOf(accountChanges) }
    LaunchedEffect(accountChanges) {
        if (shownAccount > 0 && shownAccount != accountChanges) listState.scrollToItem(0)
        shownAccount = accountChanges
    }
    val discover by viewModel.discover.collectAsStateWithLifecycle()
    val accountSection by viewModel.accountSection.collectAsStateWithLifecycle()
    val isSignInHintShown by viewModel.isSignInHintShown.collectAsStateWithLifecycle()
    val openSignIn: () -> Unit = { navController.navigateSafely(Screen.YouTubeSignIn.route) }
    // The same instance that `actions` uses, which also plays what is started here.
    val stationsViewModel: YouTubeStationsViewModel = hiltViewModel()
    val stations by stationsViewModel.stations.collectAsStateWithLifecycle()
    val startingArtistId by stationsViewModel.startingArtistId.collectAsStateWithLifecycle()
    val playingQueueName by rememberPlayingQueueName(playerViewModel)

    YouTubeLoadMoreEffect(
        listState = listState,
        continuation = (discover as? YouTubeLoad.Ready)?.value?.continuation,
        onLoadMore = viewModel::loadMoreDiscover
    )
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .scrolledTopFade(listState, MaterialTheme.colorScheme.background),
        contentPadding = searchListPadding(top = 12.dp)
    ) {
        item(key = "discover_title", contentType = "discover_title") { DiscoverTitle() }
        // Stations need the network as much as the rest, so a failure shows alone.
        if (discover !is YouTubeLoad.Failed && stations.isNotEmpty()) {
            item(key = "discover_stations", contentType = "discover_stations") {
                YouTubeStationsSection(
                    stations = stations,
                    startingArtistId = startingArtistId,
                    onStart = stationsViewModel::start,
                    playingQueueName = playingQueueName
                )
            }
        }
        // What did load stays useful when the feed failed. Two problems would be one too many.
        if (discover !is YouTubeLoad.Failed || accountSection is YouTubeAccountSection.Ready) {
            youTubeAccountSection(
                section = accountSection,
                actions = actions,
                onShowAll = { navController.navigateSafely(Screen.YouTubeAccountLibrary.route) },
                onSignIn = openSignIn,
                onRetry = viewModel::loadDiscover
            )
        }
        when (val load = discover) {
            YouTubeLoad.Loading -> {
                item(key = "discover_loading_moods", contentType = "discover_loading_moods") { MoodsPlaceholder() }
                item(key = "discover_loading_songs", contentType = "discover_loading_songs") {
                    YouTubeTitlePlaceholder()
                    YouTubeTracksPlaceholder(count = 4)
                }
                item(key = "discover_loading_cards", contentType = "youtube_loading_cards") { YouTubeCardsPlaceholder() }
            }
            is YouTubeLoad.Failed -> item(key = "discover_problem", contentType = "youtube_problem") {
                YouTubeProblemState(problem = load.problem, onRetry = viewModel::loadDiscover, scrollable = false)
            }
            is YouTubeLoad.Ready -> {
                if (load.value.moods.isNotEmpty()) {
                    item(key = "discover_moods", contentType = "discover_moods") {
                        YouTubeMoods(moods = load.value.moods, onOpen = actions::openMood)
                    }
                }
                youTubeShelves(
                    shelves = load.value.shelves,
                    actions = actions,
                    playbackHighlightState = playbackHighlightState,
                    keyPrefix = "discover"
                )
                if (load.value.continuation != null) {
                    item(key = "discover_more", contentType = "youtube_loading_cards") {
                        YouTubeCardsPlaceholder(Modifier.padding(top = 12.dp))
                    }
                } else if (isSignInHintShown) {
                    item(key = "sign_in_hint", contentType = "youtube_notice") {
                        YouTubeNotice(
                            icon = Icons.Rounded.AccountCircle,
                            text = stringResource(R.string.youtube_account_hint),
                            actionLabel = stringResource(R.string.youtube_account_sign_in),
                            onAction = openSignIn,
                            onDismiss = viewModel::dismissSignInHint,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverTitle() {
    val base = MaterialTheme.typography.headlineLarge
    val style = remember(base) {
        base.copy(fontFamily = cachedGflexFont(weight = 700, width = 118f), fontWeight = FontWeight(700))
    }.withTitleFont()
    Text(
        text = stringResource(R.string.youtube_discover_title),
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics { heading() }
    )
}

@Composable
private fun YouTubeMoods(moods: ImmutableList<YouTubeMood>, onOpen: (YouTubeMood) -> Unit) {
    Column(modifier = Modifier.padding(top = 12.dp)) {
        YouTubeSectionHeader(title = stringResource(R.string.youtube_moods_title))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Keyed by their place: the list never changes while it is shown.
            items(items = moods, contentType = { "youtube_mood" }) { mood ->
                MoodPill(mood = mood, onClick = { onOpen(mood) })
            }
        }
    }
}

@Composable
private fun MoodPill(mood: YouTubeMood, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(MoodShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(
                onClickLabel = stringResource(R.string.youtube_open_item, mood.title),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(mood.colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary, CircleShape)
        )
        Text(
            text = mood.title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

private val MoodShape = RoundedCornerShape(16.dp)

@Composable
private fun MoodsPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .youTubeLoading()
    ) {
        YouTubeTitlePlaceholder()
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(4) {
                ShimmerBox(Modifier.weight(1f).height(48.dp).clip(MoodShape))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** What is under the filter chips. A search that is not done yet shows [LOADING], never [EMPTY]. */
private enum class YouTubeResultsPhase { LOADING, PROBLEM, EMPTY, LIST }

private val YouTubeLoad<YouTubeSearchUi>.phase: YouTubeResultsPhase
    get() = when (this) {
        YouTubeLoad.Loading -> YouTubeResultsPhase.LOADING
        is YouTubeLoad.Failed -> YouTubeResultsPhase.PROBLEM
        is YouTubeLoad.Ready -> if (value.isEmpty) YouTubeResultsPhase.EMPTY else YouTubeResultsPhase.LIST
    }

@Composable
private fun YouTubeResults(
    viewModel: YouTubeSearchViewModel,
    playerViewModel: PlayerViewModel,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    onResultSelected: () -> Unit,
) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    // Null before the first answer, and again once the query is cleared and the results fade out.
    val load: YouTubeLoad<YouTubeSearchUi> = rememberLastShown(search) ?: YouTubeLoad.Loading
    Column(modifier = Modifier.fillMaxSize()) {
        SearchFilterRow(
            filters = YouTubeSearchFilter.entries,
            currentFilter = filter,
            labelRes = YouTubeSearchFilter::labelRes,
            onFilterChange = viewModel::setFilter
        )
        Crossfade(
            targetState = load.phase,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            modifier = Modifier.fillMaxSize(),
            label = "youtube_results_fade"
        ) { phase ->
            // What fades out stays as it was.
            when (val shown = rememberLastShown(load.takeIf { it.phase == phase })) {
                null -> Unit
                YouTubeLoad.Loading -> ResultsPlaceholder(hasTopResult = filter == YouTubeSearchFilter.ALL)
                is YouTubeLoad.Failed -> YouTubeProblemState(problem = shown.problem, onRetry = viewModel::retrySearch)
                is YouTubeLoad.Ready -> if (phase == YouTubeResultsPhase.EMPTY) {
                    NothingFound(query = shown.value.query)
                } else {
                    YouTubeResultList(
                        search = shown.value,
                        playerViewModel = playerViewModel,
                        actions = actions,
                        playbackHighlightState = playbackHighlightState,
                        onFilterChange = viewModel::setFilter,
                        onLoadMore = viewModel::loadMoreResults,
                        onResultSelected = onResultSelected
                    )
                }
            }
        }
    }
}

/** The results of one kind. */
@Immutable
private class ResultSection(
    val key: String,
    @param:StringRes val titleRes: Int,
    /** Shows only this kind. Null for videos, which have no filter. */
    val filter: YouTubeSearchFilter?,
    val tracks: ImmutableList<YouTubeTrackRow>,
    val others: ImmutableList<YouTubeItem>,
)

/**
 * One section for each kind: songs first, then the others in the order YouTube Music brings them
 * up. Videos come last and apart from the songs: many are remakes and uploads by others, which
 * would bury the recordings.
 */
private fun sectionsOf(results: List<YouTubeResult>): List<ResultSection> = results
    .groupBy { result ->
        when (result) {
            is YouTubeResult.Track -> YouTubeSearchFilter.SONGS.takeUnless { result.row.track.isVideo }
            is YouTubeResult.Other -> when (result.item) {
                is YouTubeTrack -> YouTubeSearchFilter.SONGS.takeUnless { result.item.isVideo }
                is YouTubeAlbum -> YouTubeSearchFilter.ALBUMS
                is YouTubeArtist -> YouTubeSearchFilter.ARTISTS
                is YouTubePlaylist -> YouTubeSearchFilter.PLAYLISTS
            }
        }
    }
    .map { (filter, ofKind) ->
        ResultSection(
            key = filter?.name ?: "VIDEOS",
            titleRes = filter?.labelRes ?: R.string.youtube_videos,
            filter = filter,
            tracks = ofKind.mapNotNull { (it as? YouTubeResult.Track)?.row }.toImmutableList(),
            others = ofKind.mapNotNull { (it as? YouTubeResult.Other)?.item }.toImmutableList()
        )
    }
    .sortedBy { section ->
        when (section.filter) {
            YouTubeSearchFilter.SONGS -> 0
            null -> 2
            else -> 1
        }
    }

@Composable
private fun YouTubeResultList(
    search: YouTubeSearchUi,
    playerViewModel: PlayerViewModel,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    onFilterChange: (YouTubeSearchFilter) -> Unit,
    onLoadMore: () -> Unit,
    onResultSelected: () -> Unit,
) {
    val sections = remember(search.results) { sectionsOf(search.results) }
    // A tapped song plays on through all the songs found, the top result first.
    val queue = remember(search.topResult, sections) {
        listOfNotNull((search.topResult as? YouTubeResult.Track)?.row) + sections.flatMap { it.tracks }
    }
    val queueName = stringResource(R.string.search_queue_name, search.query)
    // Other results open at the top, where the best match is.
    val listState = rememberSaveable(search.query, search.filter, saver = LazyListState.Saver) { LazyListState() }
    val openItem: (YouTubeItem) -> Unit = { item ->
        actions.open(item)
        onResultSelected()
    }

    val itemPlayer = rememberYouTubeItemPlayer(playerViewModel, onPlayed = onResultSelected)

    YouTubeLoadMoreEffect(listState = listState, continuation = search.continuation, onLoadMore = onLoadMore)
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .scrolledTopFade(listState, MaterialTheme.colorScheme.background),
        contentPadding = searchListPadding(top = 4.dp)
    ) {
        search.topResult?.let { top ->
            item(key = "top_result_title", contentType = "youtube_section_title") {
                YouTubeSectionHeader(title = stringResource(R.string.youtube_top_result))
            }
            item(key = "top_result", contentType = "youtube_top_result") {
                TopResultCard(
                    result = top,
                    playerViewModel = playerViewModel,
                    itemPlayer = itemPlayer,
                    onPlayTrack = { row ->
                        actions.play(row, queue, queueName)
                        onResultSelected()
                    },
                    onOpen = openItem
                )
            }
        }
        sections.forEach { section ->
            // With a filter there is only one kind, and the chip above names it.
            val isFiltered = search.filter != YouTubeSearchFilter.ALL
            val key = section.key
            if (!isFiltered) {
                item(key = "${key}_title", contentType = "youtube_section_title") {
                    YouTubeSectionHeader(
                        title = stringResource(section.titleRes),
                        onShowAll = section.filter?.let { filter -> { onFilterChange(filter) } },
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
            youTubeTracks(
                rows = section.tracks,
                queue = queue,
                queueName = queueName,
                actions = actions,
                playbackHighlightState = playbackHighlightState,
                keyPrefix = key,
                onPlayed = onResultSelected
            )
            if (section.others.isNotEmpty() && !isFiltered) {
                item(key = "${key}_cards", contentType = "youtube_cards") {
                    YouTubeCardRow(items = section.others, onItemClick = openItem)
                }
            } else {
                items(
                    items = section.others,
                    key = { "${key}_${it.id}" },
                    contentType = { "youtube_item" }
                ) { item ->
                    YouTubeItemRow(item = item, onClick = { openItem(item) })
                }
            }
        }
        if (search.continuation != null) {
            item(key = "more_results", contentType = "youtube_loading_tracks") { YouTubeTracksPlaceholder(count = 2) }
        }
    }
}

/** The songs behind a result that is not a song itself, for its play button. */
@HiltViewModel
class YouTubeItemSongsViewModel @Inject constructor(
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val preferences: YouTubeMusicPreferences,
) : ViewModel() {
    /** All tracks of an album or a playlist, or the top songs of an artist. */
    suspend fun songsOf(item: YouTubeItem): YouTubeLoad<List<Song>> = loadFromYouTube {
        val tracks = preferences.whileEnabled {
            when (item) {
                is YouTubeTrack -> listOf(item)
                is YouTubeAlbum -> catalog.get().wholeCollection(item.browseId).tracks
                is YouTubePlaylist -> catalog.get().wholeCollection(item.browseId).tracks
                is YouTubeArtist -> catalog.get().artist(item.browseId).topTracks
            }
        }
        library.get().playable(tracks)
    }
}

/**
 * Plays albums, playlists and artists without opening them. It gives up when the results leave the
 * screen or the user plays something else; scrolling the card away does not stop it.
 */
@Stable
private class YouTubeItemPlayer(
    private val scope: CoroutineScope,
    private val songsViewModel: YouTubeItemSongsViewModel,
    private val playerViewModel: PlayerViewModel,
    private val resources: Resources,
    private val onPlayed: () -> Unit,
) {
    /** The item whose songs are on their way. */
    var preparing: YouTubeItem? by mutableStateOf(null)
        private set

    fun play(item: YouTubeItem) {
        if (preparing == item) return
        playerViewModel.playWhenLoaded(load = { songsOf(item) }) { load ->
            when (load) {
                is YouTubeLoad.Ready -> if (load.value.isEmpty()) {
                    tell(YouTubeProblem.UNAVAILABLE)
                } else {
                    playerViewModel.playSongs(
                        songsToPlay = load.value,
                        startSong = load.value.first(),
                        queueName = item.title,
                        startUnshuffled = true,
                        mixWithLibrary = false,
                        // A playlist can hold its first song again further down.
                        startIndex = 0
                    )
                    onPlayed()
                }
                is YouTubeLoad.Failed -> tell(load.problem)
                YouTubeLoad.Loading -> Unit
            }
        }
    }

    /** Runs in [scope], so it ends with the results, and with its caller. */
    private suspend fun songsOf(item: YouTubeItem): YouTubeLoad<List<Song>> {
        preparing = item
        val songs = scope.async { songsViewModel.songsOf(item) }
        try {
            return songs.await()
        } finally {
            songs.cancel()
            if (preparing == item) preparing = null
        }
    }

    private fun tell(problem: YouTubeProblem) = playerViewModel.sendToast(resources.getString(problem.messageRes))
}

@Composable
private fun rememberYouTubeItemPlayer(playerViewModel: PlayerViewModel, onPlayed: () -> Unit): YouTubeItemPlayer {
    val songsViewModel: YouTubeItemSongsViewModel = hiltViewModel()
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val currentOnPlayed by rememberUpdatedState(onPlayed)
    return remember(playerViewModel, songsViewModel, scope, resources) {
        YouTubeItemPlayer(scope, songsViewModel, playerViewModel, resources, onPlayed = { currentOnPlayed() })
    }
}

/** The best match, in the colors of its picture. Its button plays it, wherever it leads otherwise. */
@Composable
private fun TopResultCard(
    result: YouTubeResult,
    playerViewModel: PlayerViewModel,
    itemPlayer: YouTubeItemPlayer,
    onPlayTrack: (YouTubeTrackRow) -> Unit,
    onOpen: (YouTubeItem) -> Unit,
) {
    val row = (result as? YouTubeResult.Track)?.row
    val item: YouTubeItem = when (result) {
        is YouTubeResult.Track -> result.row.track
        is YouTubeResult.Other -> result.item
    }
    val artworkUri = item.thumbnailUrl.orEmpty()
    val themeStateHolder = playerViewModel.themeStateHolder
    val coverColors = remember(artworkUri, themeStateHolder) {
        themeStateHolder.getAlbumColorSchemeFlow(artworkUri, eager = false)
    }
    // Stops with the card, so that typing on does not make colors for every result on the way.
    LaunchedEffect(artworkUri, themeStateHolder) { themeStateHolder.loadAlbumColorScheme(artworkUri) }
    val colors = rememberAlbumCardColors(coverColors)

    val play: () -> Unit = { if (row != null) onPlayTrack(row) else itemPlayer.play(item) }

    val shape = appCornerShape(24.dp)
    // Lets the picture and the button carry the color; the card itself only hints at it.
    val veil = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)
    val playLabel = stringResource(R.string.youtube_play_item, item.title)
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(shape)
            .albumCardBackground(colors, shape)
            .background(veil)
            .clickable(
                onClickLabel = if (row != null) playLabel else item.openLabel(),
                role = Role.Button,
                onClick = { if (row != null) play() else onOpen(item) }
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YouTubeArtwork(item = item, size = 96.dp, cornerRadius = 16.dp)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = { colors.content },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.longDescription(),
                style = MaterialTheme.typography.bodyMedium,
                color = { colors.content.copy(alpha = 0.8f) },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .drawBehind { drawCircle(colors.content) }
                .clickable(role = Role.Button, onClick = play),
            contentAlignment = Alignment.Center
        ) {
            if (itemPlayer.preparing == item) {
                PreparingIndicator(color = colors.container)
            } else {
                Icon(
                    painter = rememberVectorPainter(Icons.Rounded.PlayArrow),
                    tint = { colors.container },
                    contentDescription = playLabel,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PreparingIndicator(color: Color) {
    LoadingIndicator(
        color = color,
        modifier = Modifier
            .size(36.dp)
            .youTubeLoading()
    )
}

@Composable
private fun ResultsPlaceholder(hasTopResult: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(LocalScreenSideMargins.current)
            .padding(top = 4.dp)
    ) {
        if (hasTopResult) {
            YouTubeTitlePlaceholder()
            ShimmerBox(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .fillMaxWidth()
                    .height(128.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(Modifier.height(12.dp))
            YouTubeTitlePlaceholder()
        }
        YouTubeTracksPlaceholder(count = 6)
    }
}

@Composable
private fun NothingFound(query: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = rememberVectorPainter(Icons.Rounded.Search),
            title = stringResource(R.string.youtube_search_empty_title, query),
            body = stringResource(R.string.youtube_search_empty_message)
        )
    }
}

@get:StringRes
private val YouTubeSearchFilter.labelRes: Int
    get() = when (this) {
        YouTubeSearchFilter.ALL -> R.string.youtube_filter_all
        YouTubeSearchFilter.SONGS -> R.string.youtube_filter_songs
        YouTubeSearchFilter.ALBUMS -> R.string.youtube_filter_albums
        YouTubeSearchFilter.ARTISTS -> R.string.youtube_filter_artists
        YouTubeSearchFilter.PLAYLISTS -> R.string.youtube_filter_playlists
    }
