package com.pixel.player.presentation.youtube

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.screens.SearchFilterRow
import com.pixel.player.presentation.viewmodel.PlayerViewModel

private val NoSideMargins = PaddingValues(0.dp)

/** The playlists, albums and artists of the account that is signed in to YouTube Music. */
@Composable
fun YouTubeAccountLibraryScreen(
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    viewModel: YouTubeAccountLibraryViewModel = hiltViewModel()
) {
    val kind by viewModel.kind.collectAsStateWithLifecycle()
    val list by viewModel.list.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    // There are no songs here, so nothing opens their menu.
    val actions = rememberYouTubeActions(navController, playerViewModel, onSongOptions = {})

    CollapsibleTopBarScreen(
        title = stringResource(R.string.youtube_account_library),
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState
    ) { topBar ->
        val load = list
        if (load is YouTubeLoad.Failed && load.problem == YouTubeProblem.SIGNED_OUT) {
            Box(Modifier.fillMaxSize().padding(topBar.padding), contentAlignment = Alignment.Center) {
                YouTubeProblemState(load.problem, onRetry = viewModel::load)
            }
            return@CollapsibleTopBarScreen
        }
        val shown = (load as? YouTubeLoad.Ready)?.value
        YouTubeLoadMoreEffect(
            listState = lazyListState,
            continuation = shown?.continuation?.takeUnless { shown.hasMoreFailed },
            onLoadMore = viewModel::loadMore
        )
        ShimmerHost {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = screenContentPadding(topBar = topBar, top = 8.dp, bottom = miniPlayerClearance())
            ) {
                item(key = "kinds", contentType = "kinds") {
                    // The list keeps the margins of a wide window already.
                    CompositionLocalProvider(LocalScreenSideMargins provides NoSideMargins) {
                        SearchFilterRow(
                            filters = YouTubeLibraryKind.entries,
                            currentFilter = kind,
                            labelRes = YouTubeLibraryKind::labelRes,
                            onFilterChange = { chosen ->
                                viewModel.setKind(chosen)
                                lazyListState.requestScrollToItem(0)
                            },
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                }
                if (kind == YouTubeLibraryKind.PLAYLISTS) {
                    item(key = "liked_songs", contentType = "youtube_item") {
                        val likedSongs = rememberLikedSongsItem()
                        YouTubeItemRow(item = likedSongs, onClick = { actions.open(likedSongs) })
                    }
                }
                when (load) {
                    YouTubeLoad.Loading -> item(key = "loading", contentType = "youtube_loading_tracks") {
                        YouTubeTracksPlaceholder(count = 6)
                    }
                    is YouTubeLoad.Failed -> item(key = "problem", contentType = "youtube_problem") {
                        YouTubeProblemState(load.problem, onRetry = viewModel::load, scrollable = false)
                    }
                    is YouTubeLoad.Ready -> accountItems(kind, load.value, actions, onRetryMore = viewModel::loadMore)
                }
            }
        }
    }
}

private fun LazyListScope.accountItems(
    kind: YouTubeLibraryKind,
    list: YouTubeAccountList,
    actions: YouTubeActions,
    onRetryMore: () -> Unit,
) {
    items(
        items = list.items,
        key = { "${kind.name}_${it.kindRes}_${it.id}" },
        contentType = { "youtube_item" }
    ) { item ->
        YouTubeItemRow(item = item, onClick = { actions.open(item) })
    }
    when {
        list.hasMoreFailed -> item(key = "more_failed", contentType = "youtube_notice") {
            YouTubeNotice(
                icon = Icons.Rounded.WifiOff,
                text = stringResource(R.string.youtube_account_more_failed),
                actionLabel = stringResource(R.string.youtube_retry),
                onAction = onRetryMore
            )
        }
        list.continuation != null -> item(key = "more", contentType = "youtube_loading_tracks") {
            YouTubeTracksPlaceholder(count = 2)
        }
        list.items.isEmpty() -> item(key = "empty", contentType = "youtube_empty") { NothingOfKind(kind) }
    }
}

@Composable
private fun NothingOfKind(kind: YouTubeLibraryKind) {
    val (icon, title, message) = when (kind) {
        YouTubeLibraryKind.PLAYLISTS -> Triple(
            Icons.AutoMirrored.Rounded.PlaylistPlay,
            R.string.youtube_account_no_playlists,
            R.string.youtube_account_no_playlists_message
        )
        YouTubeLibraryKind.ALBUMS -> Triple(
            Icons.Rounded.Album,
            R.string.youtube_account_no_albums,
            R.string.youtube_account_no_albums_message
        )
        YouTubeLibraryKind.ARTISTS -> Triple(
            Icons.Rounded.Person,
            R.string.youtube_account_no_artists,
            R.string.youtube_account_no_artists_message
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = rememberVectorPainter(icon),
            title = stringResource(title),
            body = stringResource(message),
            scrollable = false
        )
    }
}

@get:StringRes
private val YouTubeLibraryKind.labelRes: Int
    get() = when (this) {
        YouTubeLibraryKind.PLAYLISTS -> R.string.youtube_filter_playlists
        YouTubeLibraryKind.ALBUMS -> R.string.youtube_filter_albums
        YouTubeLibraryKind.ARTISTS -> R.string.youtube_filter_artists
    }
