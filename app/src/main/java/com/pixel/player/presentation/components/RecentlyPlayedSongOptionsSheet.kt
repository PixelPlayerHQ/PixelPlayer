package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Song options for the songs on Home: a "Recently played" pill, a "Your Mix" cover, a Daily Mix
 * row. Playing from here keeps the section's queue, the same as tapping the song.
 *
 * Belongs at screen level: a list item is rebuilt when the window is resized, which would close
 * the sheet and lose an edit in progress.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RecentlyPlayedSongOptionsSheet(
    song: Song,
    queueSongs: ImmutableList<Song>,
    queueName: String,
    playFromLibrary: Boolean = false,
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit,
    onNavigateToAlbum: (Song) -> Unit,
    onNavigateToArtist: (artistId: Long) -> Unit,
    onNavigateToGenre: (Song) -> Unit
) {
    val addedToQueueMessage = stringResource(R.string.toast_added_to_queue)
    val playingNextMessage = stringResource(R.string.toast_playing_next)
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val favoriteSongIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    var showPlaylistBottomSheet by remember(song.id) { mutableStateOf(false) }

    // Selecting the song loads the library copy, which also follows metadata edits made from
    // this sheet; show Home's copy until it arrives.
    LaunchedEffect(song.id) {
        playerViewModel.selectSongForInfo(song)
    }
    val sheetSong = selectedSongForInfo?.takeIf { it.id == song.id } ?: song

    SongInfoBottomSheet(
        song = sheetSong,
        isFavorite = favoriteSongIds.contains(sheetSong.id),
        onToggleFavorite = { playerViewModel.toggleFavoriteSpecificSong(sheetSong) },
        onDismiss = {
            showPlaylistBottomSheet = false
            onDismiss()
        },
        onPlaySong = {
            if (playFromLibrary) {
                playerViewModel.showAndPlaySongFromLibrary(sheetSong, queueName = queueName)
            } else if (queueSongs.any { it.id == sheetSong.id }) {
                playerViewModel.playSongs(
                    songsToPlay = queueSongs,
                    startSong = sheetSong,
                    queueName = queueName
                )
            } else {
                playerViewModel.showAndPlaySong(sheetSong)
            }
            onDismiss()
        },
        onAddToQueue = {
            playerViewModel.addSongToQueue(sheetSong)
            playerViewModel.sendToast(addedToQueueMessage)
            onDismiss()
        },
        onAddNextToQueue = {
            playerViewModel.addSongNextToQueue(sheetSong)
            playerViewModel.sendToast(playingNextMessage)
            onDismiss()
        },
        onAddToPlayList = {
            showPlaylistBottomSheet = true
        },
        onDeleteFromDevice = playerViewModel::deleteFromDevice,
        onNavigateToAlbum = {
            onNavigateToAlbum(sheetSong)
            onDismiss()
        },
        onNavigateToArtist = {
            onNavigateToArtist(sheetSong.artistId)
            onDismiss()
        },
        onNavigateToArtistById = { artistId ->
            onNavigateToArtist(artistId)
            onDismiss()
        },
        onNavigateToGenre = {
            onNavigateToGenre(sheetSong)
            onDismiss()
        },
        onEditSong = { newTitle, newArtist, newAlbum, newAlbumArtist, newComposer, newGenre, newLyrics, newTrackNumber, newDiscNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate, customMetadataChanges ->
            playerViewModel.editSongMetadata(
                sheetSong,
                newTitle,
                newArtist,
                newAlbum,
                newAlbumArtist,
                newComposer,
                newGenre,
                newLyrics,
                newTrackNumber,
                newDiscNumber,
                replayGainTrackGainDb,
                replayGainAlbumGainDb,
                coverArtUpdate,
                customMetadataChanges
            )
        },
        removeFromListTrigger = {}
    )

    if (showPlaylistBottomSheet) {
        val playlistViewModel: PlaylistViewModel = hiltViewModel()
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
        val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val useNavigationRail = currentWindowAdaptiveInfoV2().windowSizeClass
            .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = persistentListOf(sheetSong),
            onDismiss = { showPlaylistBottomSheet = false },
            bottomBarHeight = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode, useNavigationRail),
            playerViewModel = playerViewModel,
            playlistViewModel = playlistViewModel
        )
    }
}
