package com.pixel.player.presentation.youtube

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.presentation.components.CloseRemovedDetailPage
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** A mood, a chart or everything behind a shelf's title. */
@Composable
fun YouTubeBrowseScreen(
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    viewModel: YouTubeBrowseViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isClosed by viewModel.isClosed.collectAsStateWithLifecycle()
    val goBack = rememberBackAction(navController)
    CloseRemovedDetailPage(isClosed, goBack)
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    val actions = rememberYouTubeActions(navController, playerViewModel, onSongOptions = { songForOptions = it })

    CollapsibleTopBarScreen(
        title = viewModel.title,
        onBackClick = goBack,
        lazyListState = lazyListState
    ) { topBar ->
        val load = state
        val problem = when {
            load is YouTubeLoad.Failed -> load.problem
            load is YouTubeLoad.Ready && load.value.isEmpty() -> YouTubeProblem.UNAVAILABLE
            else -> null
        }
        if (problem != null) {
            Box(Modifier.fillMaxSize().padding(topBar.padding), contentAlignment = Alignment.Center) {
                YouTubeProblemState(problem, onRetry = viewModel::load)
            }
            return@CollapsibleTopBarScreen
        }
        val shelves: ImmutableList<YouTubeShelfUi>? = (load as? YouTubeLoad.Ready)?.value
        ShimmerHost {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = screenContentPadding(topBar = topBar, top = 8.dp, bottom = miniPlayerClearance())
            ) {
                if (shelves == null) {
                    items(count = 3, key = { "placeholder_$it" }, contentType = { "placeholder" }) {
                        YouTubeCardsPlaceholder(Modifier.padding(bottom = 12.dp))
                    }
                } else {
                    youTubeShelves(shelves, actions, playbackHighlightState)
                }
            }
        }
    }

    songForOptions?.let { song ->
        YouTubeSongOptionsSheet(
            song = song,
            queue = persistentListOf(song),
            queueName = viewModel.title,
            songPages = songPages,
            navController = navController,
            playerViewModel = playerViewModel,
            onDismiss = { songForOptions = null }
        )
    }
}
