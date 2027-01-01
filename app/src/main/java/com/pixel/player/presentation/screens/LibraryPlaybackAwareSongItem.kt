package com.pixel.player.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState

@Immutable
internal data class LibrarySongPlaybackUiState(
    val isCurrentSong: Boolean = false,
    val isPlaying: Boolean = false
)

@Composable
internal fun LibraryPlaybackAwareSongItem(
    song: Song,
    playbackHighlightState: State<PlaybackHighlightState>,
    modifier: Modifier = Modifier,
    albumArtSize: Dp = 50.dp,
    customShape: Shape? = null,
    showAlbumArt: Boolean = true,
    trackNumber: Int? = null,
    containerColorOverride: Color? = null,
    supportingContent: (@Composable (color: ColorProducer) -> Unit)? = null,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    isSelectionMode: Boolean = false,
    onLongPress: () -> Unit = {},
    onSwipeToQueue: (() -> Unit)? = null,
    onMoreOptionsClick: (Song) -> Unit,
    onClick: () -> Unit
) {
    val playbackUiState by remember(song.id, playbackHighlightState) {
        derivedStateOf {
            val state = playbackHighlightState.value
            val isCurrentSong = state.currentSongId == song.id
            LibrarySongPlaybackUiState(
                isCurrentSong = isCurrentSong,
                isPlaying = isCurrentSong && state.isPlaying
            )
        }
    }

    EnhancedSongListItem(
        modifier = modifier,
        song = song,
        customShape = customShape,
        isPlaying = playbackUiState.isPlaying,
        isCurrentSong = playbackUiState.isCurrentSong,
        isLoading = false,
        albumArtSize = albumArtSize,
        showAlbumArt = showAlbumArt,
        trackNumber = trackNumber,
        containerColorOverride = containerColorOverride,
        supportingContent = supportingContent,
        isSelected = isSelected,
        selectionIndex = selectionIndex,
        isSelectionMode = isSelectionMode,
        onLongPress = onLongPress,
        onSwipeToQueue = onSwipeToQueue,
        onMoreOptionsClick = onMoreOptionsClick,
        onClick = onClick
    )
}
