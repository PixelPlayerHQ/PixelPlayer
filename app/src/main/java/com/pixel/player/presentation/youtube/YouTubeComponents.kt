package com.pixel.player.presentation.youtube

import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubeBrowseTarget
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeShelf
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.presentation.components.ShimmerBox
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.components.subcomps.ExplicitBadge
import com.pixel.player.presentation.navigation.MusicPage
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.open
import com.pixel.player.presentation.screens.LibraryPlaybackAwareSongItem
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.ui.theme.ShapeCache
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatDuration
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.filter

/** How many items before the end of a list the next page is asked for. */
private const val LOAD_MORE_DISTANCE = 6

/** Songs of a shelf shown before "Show all", on a page with several shelves. */
private const val COLLAPSED_SHELF_TRACKS = 5

private val ShelfCardWidth = 148.dp
private val TrackArtworkSize = 52.dp

/** What is left of a supporting line before "On this device" moves to a line of its own. */
private val MinTrackDetailsWidth = 88.dp

/** Puts the artwork of a plain row in line with the headings; the row itself adds 13dp. */
private val PlainRowInset = 7.dp

/** What the lists and shelves of YouTube Music can do. Make it with [rememberYouTubeActions]. */
@Stable
class YouTubeActions internal constructor(
    private val navController: NavController,
    private val playerViewModel: PlayerViewModel,
    private val stationsViewModel: YouTubeStationsViewModel,
    /** What swiping a row does, or null while the setting turns it off. */
    val swipeToQueue: ((Song) -> Unit)?,
    private val expandedShelves: SnapshotStateList<String>,
    private val onSongOptions: (Song) -> Unit,
) {
    /** Plays [rows] from [row], or does what the song tap setting says instead. */
    fun play(row: YouTubeTrackRow, rows: List<YouTubeTrackRow>, queueName: String) {
        playerViewModel.onSongListTapPlaySongs(
            // Two uploads of a song can stand for the same own file.
            songsToPlay = rows.map { it.song }.distinctBy { it.id },
            startSong = row.song,
            queueName = queueName,
            mixWithLibrary = false
        )
    }

    /** Opens the page of an album, a playlist or an artist. A track starts a radio. */
    fun open(item: YouTubeItem) {
        when (item) {
            is YouTubeTrack -> stationsViewModel.start(item)
            is YouTubeAlbum, is YouTubePlaylist -> navController.open(MusicPage.youTubeCollection(item.id))
            is YouTubeArtist -> navController.open(MusicPage.youTubeArtist(item.browseId))
        }
    }

    fun openMore(shelf: YouTubeShelf) {
        shelf.more?.let { openTarget(it, shelf.title) }
    }

    fun openMood(mood: YouTubeMood) = openTarget(mood.target, mood.title)

    /** Opens [target] with the page made for it. Everything else is a page of shelves. */
    fun openTarget(target: YouTubeBrowseTarget, title: String) {
        val id = target.browseId
        when {
            id.startsWith("VL") || id.startsWith("MPREb_") -> navController.open(MusicPage.youTubeCollection(id))
            id.startsWith("UC") && target.params == null -> navController.open(MusicPage.youTubeArtist(id))
            else -> openShelves(target, title)
        }
    }

    fun options(song: Song) = onSongOptions(song)

    internal fun isExpanded(shelf: YouTubeShelf): Boolean = shelf.title in expandedShelves

    internal fun expand(shelf: YouTubeShelf) {
        if (!isExpanded(shelf)) expandedShelves += shelf.title
    }

    /**
     * A mood leads to further pages of shelves, and Back to the mood again, so these open on top of
     * each other. A second tap while one slides in must not open it twice.
     */
    private fun openShelves(target: YouTubeBrowseTarget, title: String) {
        val shown = navController.currentBackStackEntry?.arguments
        val isShown = shown?.getString("browseId") == target.browseId &&
            shown?.getString("params").orEmpty() == target.params.orEmpty()
        if (isShown) return
        navController.navigateSafely(Screen.YouTubeBrowse.createRoute(target.browseId, target.params, title)) {
            launchSingleTop = false
        }
    }
}

private val ExpandedShelvesSaver = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableStateList() }
)

/** The [YouTubeActions] of a screen. Radios started through them play by themselves. */
@Composable
fun rememberYouTubeActions(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    onSongOptions: (Song) -> Unit,
): YouTubeActions {
    val stationsViewModel: YouTubeStationsViewModel = hiltViewModel()
    YouTubeStationEvents(stationsViewModel, playerViewModel)
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val expandedShelves = rememberSaveable(saver = ExpandedShelvesSaver) { mutableStateListOf() }
    val currentOnSongOptions by rememberUpdatedState(onSongOptions)
    return remember(navController, playerViewModel, stationsViewModel, swipeToQueue, expandedShelves) {
        YouTubeActions(
            navController = navController,
            playerViewModel = playerViewModel,
            stationsViewModel = stationsViewModel,
            swipeToQueue = swipeToQueue,
            expandedShelves = expandedShelves,
            onSongOptions = { currentOnSongOptions(it) }
        )
    }
}

/**
 * Shelves below each other: songs as rows, everything else as a row of cards. Among other shelves
 * one with many songs opens with "Show all"; on its own it shows them at once.
 */
fun LazyListScope.youTubeShelves(
    shelves: ImmutableList<YouTubeShelfUi>,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    keyPrefix: String = "shelf",
) {
    shelves.forEachIndexed { index, shelfUi ->
        val shelf = shelfUi.shelf
        val key = "${keyPrefix}_$index"
        if (shelf.title.isNotBlank()) {
            item(key = "${key}_title", contentType = "youtube_section_title") {
                YouTubeSectionHeader(
                    title = shelf.title,
                    onShowAll = if (shelf.more != null) ({ actions.openMore(shelf) }) else null,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
        if (shelfUi.isTrackShelf) {
            val isCut = shelves.size > 1 && shelfUi.tracks.size > COLLAPSED_SHELF_TRACKS && !actions.isExpanded(shelf)
            youTubeTracks(
                rows = if (isCut) shelfUi.tracks.subList(0, COLLAPSED_SHELF_TRACKS) else shelfUi.tracks,
                queue = shelfUi.tracks,
                queueName = shelf.title,
                actions = actions,
                playbackHighlightState = playbackHighlightState,
                keyPrefix = key
            )
            // With a page of its own behind the title, the rest is found there.
            if (isCut && shelf.more == null) {
                item(key = "${key}_show_all", contentType = "youtube_show_all") {
                    TextButton(
                        onClick = { actions.expand(shelf) },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(stringResource(R.string.youtube_show_all))
                    }
                }
            }
        } else {
            item(key = "${key}_cards", contentType = "youtube_cards") {
                YouTubeCardRow(items = shelfUi.items, onItemClick = actions::open)
            }
        }
    }
}

/** Plain rows that play [queue] from the tapped song. */
internal fun LazyListScope.youTubeTracks(
    rows: List<YouTubeTrackRow>,
    queue: List<YouTubeTrackRow>,
    queueName: String,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    keyPrefix: String,
    onPlayed: () -> Unit = {},
) {
    items(
        items = rows,
        key = { "${keyPrefix}_track_${it.track.videoId}" },
        contentType = { "youtube_track" }
    ) { row ->
        YouTubeTrackItem(
            row = row,
            playbackHighlightState = playbackHighlightState,
            shape = null,
            onClick = {
                actions.play(row, queue, queueName)
                onPlayed()
            },
            onMoreClick = actions::options,
            onSwipeToQueue = actions.swipeToQueue
        )
    }
}

/** The title of a section. With [onShowAll] the title opens everything in it, as its arrow shows. */
@Composable
internal fun YouTubeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    onShowAll: (() -> Unit)? = null,
) {
    val showAllLabel = stringResource(R.string.youtube_show_all)
    Box(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(
            modifier = Modifier
                .then(
                    if (onShowAll != null) {
                        Modifier
                            .clip(CircleShape)
                            .clickable(onClickLabel = showAllLabel, role = Role.Button, onClick = onShowAll)
                    } else {
                        Modifier
                    }
                )
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics { heading() }
            )
            if (onShowAll != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(24.dp)
                )
            }
        }
    }
}

/**
 * A song of YouTube Music in the app's song row. [shape] is that of a row in a group; null makes it
 * a plain row without a container, already in line with the section titles.
 */
@Composable
fun YouTubeTrackItem(
    row: YouTubeTrackRow,
    playbackHighlightState: State<PlaybackHighlightState>,
    shape: Shape?,
    onClick: () -> Unit,
    onMoreClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    trackNumber: Int? = null,
    showArtwork: Boolean = true,
    onSwipeToQueue: ((Song) -> Unit)? = null,
) {
    val song = row.song
    // Transparent, in the color the playing row fades into.
    val plainContainer = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0f)
    LibraryPlaybackAwareSongItem(
        song = song,
        playbackHighlightState = playbackHighlightState,
        modifier = if (shape == null) modifier.padding(horizontal = PlainRowInset) else modifier,
        albumArtSize = TrackArtworkSize,
        customShape = shape,
        showAlbumArt = showArtwork,
        trackNumber = trackNumber,
        containerColorOverride = if (shape == null) plainContainer else null,
        supportingContent = { color -> TrackSupportingLine(row, color) },
        onLongPress = { onMoreClick(song) },
        onSwipeToQueue = onSwipeToQueue?.let { { it(song) } },
        onMoreOptionsClick = onMoreClick,
        onClick = onClick
    )
}

/**
 * Artist, duration and, for the user's own file, "On this device". A long artist is what gets cut.
 * With a large font, where the mark leaves no room for them, it goes on a second line.
 */
@Composable
private fun TrackSupportingLine(row: YouTubeTrackRow, color: ColorProducer) {
    val song = row.song
    val durationMs = row.track.durationMs.takeIf { it > 0L } ?: song.duration
    val artist = artistLabel(song.displayArtist)
    val details: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (song.isExplicit) ExplicitBadge(tint = color)
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyMedium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (durationMs > 0L) {
                Text(
                    text = SEPARATOR + formatDuration(durationMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = color,
                    maxLines = 1
                )
            }
        }
    }
    if (!row.isOwnFile) {
        details()
        return
    }
    Layout(
        content = {
            details()
            Text(text = SEPARATOR, style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1)
            OnThisDeviceMark()
        }
    ) { (detailsMeasurable, separatorMeasurable, markMeasurable), constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val mark = markMeasurable.measure(loose)
        val separator = separatorMeasurable.measure(loose)
        val room = constraints.maxWidth - mark.width - separator.width
        val fitsOneLine = room >= MinTrackDetailsWidth.roundToPx() ||
            room >= detailsMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val line = detailsMeasurable.measure(if (fitsOneLine) Constraints(maxWidth = room) else loose)
        if (fitsOneLine) {
            val height = maxOf(line.height, separator.height, mark.height)
            layout(line.width + separator.width + mark.width, height) {
                line.placeRelative(0, (height - line.height) / 2)
                separator.placeRelative(line.width, (height - separator.height) / 2)
                mark.placeRelative(line.width + separator.width, (height - mark.height) / 2)
            }
        } else {
            layout(maxOf(line.width, mark.width), line.height + mark.height) {
                line.placeRelative(0, 0)
                mark.placeRelative(0, line.height)
            }
        }
    }
}

@Composable
private fun OnThisDeviceMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.PhoneAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(end = 3.dp)
                .size(14.dp)
        )
        Text(
            text = stringResource(R.string.youtube_on_this_device),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun YouTubeCardRow(
    items: ImmutableList<YouTubeItem>,
    onItemClick: (YouTubeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = items,
            key = { "${it.kindRes}_${it.id}" },
            contentType = { "youtube_card" }
        ) { item ->
            YouTubeCard(item = item, onClick = { onItemClick(item) })
        }
    }
}

@Composable
private fun YouTubeCard(item: YouTubeItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(ShelfCardWidth)
            .clip(appCornerShape(24.dp))
            .clickable(onClickLabel = item.openLabel(), role = Role.Button, onClick = onClick)
    ) {
        YouTubeArtwork(item = item, size = ShelfCardWidth, cornerRadius = 24.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Text(
            text = item.shortDescription(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
        )
    }
}

/** An album, playlist or artist as a plain row, in line with the rows of songs. */
@Composable
internal fun YouTubeItemRow(item: YouTubeItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(horizontal = PlainRowInset)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClickLabel = item.openLabel(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YouTubeArtwork(item = item, size = 56.dp, cornerRadius = 12.dp)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.longDescription(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The picture of [item]: artists in the app's cookie, a playlist with a second cover behind it, and
 * a heart for the account's liked songs.
 */
@Composable
internal fun YouTubeArtwork(
    item: YouTubeItem,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val cornerShape = appCornerShape(cornerRadius)
    if (item.id == YouTubeAccounts.LIKED_SONGS) {
        Box(
            modifier = modifier
                .size(size)
                .background(MaterialTheme.colorScheme.primaryContainer, cornerShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.4f)
            )
        }
        return
    }
    val shape = if (item is YouTubeArtist) ShapeCache.expressiveAvatar else cornerShape
    val stackedEdge = if (item is YouTubePlaylist) size / 24 else 0.dp
    Box(modifier = modifier.size(size)) {
        if (item is YouTubePlaylist) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = stackedEdge * 2, end = stackedEdge * 2, bottom = stackedEdge)
                    .background(MaterialTheme.colorScheme.outlineVariant, cornerShape)
            )
        }
        SmartImage(
            model = item.thumbnailUrl,
            contentDescription = null,
            shape = shape,
            placeholderResId = if (item is YouTubeArtist) R.drawable.rounded_artist_24 else R.drawable.ic_music_placeholder,
            errorResId = if (item is YouTubeArtist) R.drawable.rounded_artist_24 else R.drawable.ic_music_placeholder,
            targetSize = rememberArtworkTargetSize(size),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = stackedEdge)
        )
    }
}

/** Calls [onLoadMore] when the end of the list comes near, once for each [continuation]. */
@Composable
internal fun YouTubeLoadMoreEffect(listState: LazyListState, continuation: String?, onLoadMore: () -> Unit) {
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState, continuation) {
        if (continuation == null) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index
            lastVisible != null && lastVisible >= layout.totalItemsCount - LOAD_MORE_DISTANCE
        }.filter { it }.collect { currentOnLoadMore() }
    }
}

internal class YouTubeProblemAction(val label: String, val onClick: () -> Unit)

/** What helps against [problem]: trying again, or signing in, which tries again once the user is back. */
@Composable
internal fun rememberYouTubeProblemAction(problem: YouTubeProblem, onRetry: () -> Unit): YouTubeProblemAction {
    val openSignIn = LocalOpenYouTubeSignIn.current
    val currentOnRetry by rememberUpdatedState(onRetry)
    var isSigningIn by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (isSigningIn) {
            isSigningIn = false
            currentOnRetry()
        }
        onPauseOrDispose {}
    }
    val isSignedOut = problem == YouTubeProblem.SIGNED_OUT
    val label = stringResource(if (isSignedOut) R.string.youtube_account_sign_in else R.string.youtube_retry)
    return remember(label, isSignedOut, openSignIn) {
        YouTubeProblemAction(label) {
            if (isSignedOut) {
                isSigningIn = true
                openSignIn()
            } else {
                currentOnRetry()
            }
        }
    }
}

/** Why there is nothing to see, and a way to try again. Inside a list [scrollable] has to be false. */
@Composable
fun YouTubeProblemState(
    problem: YouTubeProblem,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    val action = rememberYouTubeProblemAction(problem, onRetry)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = rememberVectorPainter(
                when (problem) {
                    YouTubeProblem.OFFLINE -> Icons.Rounded.WifiOff
                    YouTubeProblem.BLOCKED -> Icons.Rounded.Block
                    YouTubeProblem.UNAVAILABLE -> Icons.Rounded.MusicOff
                    YouTubeProblem.CHANGED -> Icons.Rounded.SystemUpdate
                    YouTubeProblem.SIGNED_OUT -> Icons.Rounded.AccountCircle
                }
            ),
            title = stringResource(problem.titleRes),
            body = stringResource(problem.messageRes),
            actionLabel = action.label,
            onAction = action.onClick,
            scrollable = scrollable
        )
    }
}

/** Stands in for [count] plain rows that load. It only shimmers inside a `ShimmerHost`. */
@Composable
internal fun YouTubeTracksPlaceholder(count: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().youTubeLoading()) {
        repeat(count) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerBox(Modifier.size(TrackArtworkSize).clip(RoundedCornerShape(10.dp)))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShimmerBox(Modifier.fillMaxWidth(0.7f).height(16.dp).clip(RoundedCornerShape(4.dp)))
                    ShimmerBox(Modifier.fillMaxWidth(0.45f).height(12.dp).clip(RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

/** Stands in for a shelf of cards that loads, with its title. */
@Composable
internal fun YouTubeCardsPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().youTubeLoading()) {
        YouTubeTitlePlaceholder()
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(3) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(Modifier.size(ShelfCardWidth).clip(RoundedCornerShape(24.dp)))
                    ShimmerBox(Modifier.width(ShelfCardWidth * 0.7f).height(16.dp).clip(RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
internal fun YouTubeTitlePlaceholder(modifier: Modifier = Modifier) {
    ShimmerBox(
        modifier
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .size(width = 148.dp, height = 24.dp)
            .clip(RoundedCornerShape(6.dp))
    )
}

@Composable
internal fun Modifier.youTubeLoading(): Modifier {
    val description = stringResource(R.string.youtube_loading)
    return semantics { contentDescription = description }
}

internal const val SEPARATOR = " \u00B7 "

@get:StringRes
internal val YouTubeItem.kindRes: Int
    get() = when (this) {
        is YouTubeTrack -> if (isVideo) R.string.youtube_video_kind else R.string.youtube_song_kind
        is YouTubeAlbum -> R.string.youtube_album_kind
        is YouTubeArtist -> R.string.youtube_artist_kind
        is YouTubePlaylist -> R.string.youtube_playlist_kind
    }

/** What a tap on a card or row of this item does, for TalkBack. */
@Composable
internal fun YouTubeItem.openLabel(): String =
    if (this is YouTubeTrack) stringResource(R.string.youtube_start_radio) else stringResource(R.string.youtube_open_item, title)

/** One thing worth knowing, for a card: who made it, else what it is. */
@Composable
private fun YouTubeItem.shortDescription(): String = when (this) {
    is YouTubeTrack -> artistCredit
    is YouTubeAlbum -> artists.joinToString { it.name }.ifEmpty { typeAndYear() }
    is YouTubeArtist -> subtitle ?: stringResource(kindRes)
    is YouTubePlaylist -> subtitle ?: stringResource(kindRes)
}

/** What it is and who made it, for a row or the top result. */
@Composable
internal fun YouTubeItem.longDescription(): String = when (this) {
    is YouTubeTrack -> joined(stringResource(kindRes), artistCredit)
    is YouTubeAlbum -> joined(typeLabel ?: stringResource(kindRes), artists.joinToString { it.name }, year?.toString())
    is YouTubeArtist -> joined(stringResource(kindRes), subtitle)
    is YouTubePlaylist -> joined(stringResource(kindRes), subtitle)
}

@Composable
private fun YouTubeAlbum.typeAndYear(): String = joined(typeLabel ?: stringResource(kindRes), year?.toString())

private fun joined(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(SEPARATOR)
