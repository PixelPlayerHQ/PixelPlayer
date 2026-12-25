package com.pixel.player.presentation.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.library.DuplicateFinder
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.viewmodel.DuplicateSongsViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.titleLabel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DuplicateSongsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: DuplicateSongsViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val duplicatesQueueName = stringResource(R.string.duplicates_title)

    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = duplicatesQueueName,
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState
    ) { topBar ->
        when {
            uiState.isLoading -> {
                Box(Modifier.fillMaxSize().padding(topBar.padding), contentAlignment = Alignment.Center) {
                    ContainedLoadingIndicator()
                }
            }

            uiState.groups.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(topBar.padding), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.duplicates_none),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = screenContentPadding(
                        topBar = topBar,
                        top = 8.dp,
                        bottom = MiniPlayerHeight +
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        Text(
                            text = stringResource(
                                R.string.duplicates_summary,
                                uiState.groups.size,
                                uiState.totalDuplicates
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    items(uiState.groups, key = { it.title + "|" + it.artist + "|" + it.songs.first().id }, contentType = { "duplicate_group" }) { group ->
                        DuplicateGroupCard(
                            group = group,
                            onSongClick = { song ->
                                playerViewModel.playSongs(group.songs, song, queueName = duplicatesQueueName)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateFinder.DuplicateGroup,
    onSongClick: (Song) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            text = stringResource(R.string.duplicates_group_title_format, group.title, group.artist),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.duplicates_group_count, group.songs.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        group.songs.forEach { song ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSongClick(song) }
                    .padding(vertical = 6.dp)
            ) {
                Text(
                    text = albumLabel(song.album).ifBlank { titleLabel(song.title) },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
