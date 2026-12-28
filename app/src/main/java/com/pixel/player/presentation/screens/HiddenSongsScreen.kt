package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SmartImageListTargetSize
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.viewmodel.HiddenSongsViewModel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel

/** The songs the user hid from the library, to bring them back. */
@Composable
fun HiddenSongsScreen(
    navController: NavController,
    viewModel: HiddenSongsViewModel = hiltViewModel()
) {
    val hiddenSongs by viewModel.songs.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.hidden_songs_title),
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState
    ) { topBar ->
        val songs = hiddenSongs ?: return@CollapsibleTopBarScreen
        if (songs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(topBar.padding), contentAlignment = Alignment.Center) {
                ExpressiveEmptyState(
                    icon = rememberVectorPainter(Icons.Rounded.VisibilityOff),
                    title = stringResource(R.string.hidden_songs_empty_title),
                    body = stringResource(R.string.hidden_songs_empty_body)
                )
            }
            return@CollapsibleTopBarScreen
        }
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = miniPlayerClearance()
            )
        ) {
            item(key = "summary", contentType = "summary") {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(
                        text = stringResource(R.string.hidden_songs_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (songs.size > 1) {
                        FilledTonalButton(
                            onClick = { viewModel.showAgain(songs) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            Text(stringResource(R.string.hidden_songs_show_all))
                        }
                    }
                }
            }
            items(songs, key = Song::id, contentType = { "hidden_song" }) { song ->
                HiddenSongRow(
                    song = song,
                    onShowAgain = { viewModel.showAgain(listOf(song)) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun HiddenSongRow(song: Song, onShowAgain: () -> Unit, modifier: Modifier = Modifier) {
    val title = titleLabel(song.title)
    val showDescription = stringResource(R.string.cd_hidden_songs_show, title)
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SmartImage(
            model = song.albumArtUriString,
            contentDescription = null,
            shape = RoundedCornerShape(12.dp),
            targetSize = SmartImageListTargetSize,
            modifier = Modifier.size(48.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artistLabel(song.artist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(
            onClick = onShowAgain,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.semantics { contentDescription = showDescription }
        ) {
            Text(stringResource(R.string.hidden_songs_show))
        }
    }
}
