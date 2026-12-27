package com.pixel.player.presentation.components.scoped

import com.pixel.player.presentation.navigation.navigateSafely

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafelyReplacing
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class SheetActionHandlers(
    val openQueueSheet: () -> Unit,
    val animateQueueSheet: (Boolean) -> Unit,
    val beginQueueDrag: () -> Unit,
    val dragQueueBy: (Float) -> Unit,
    val endQueueDrag: (Float, Float) -> Unit,
    val onSelectedSongForInfoChange: (song: Song?, queueIndex: Int?) -> Unit,
    val onLaunchSaveQueueOverlay: (List<Song>, String, (String, List<String>) -> Unit) -> Unit,
    val onNavigateToAlbum: (Song) -> Unit,
    val onNavigateToArtist: (Song) -> Unit,
    val onNavigateToArtistById: (Long) -> Unit,
    val onNavigateToGenre: (Song) -> Unit,
    val onNavigateToEqualizer: () -> Unit,
    val onNavigateToVisualizer: () -> Unit,
    val onNavigateToQueueSource: (PlaybackQueueSource) -> Unit
)

@OptIn(UnstableApi::class)
@Composable
internal fun rememberSheetActionHandlers(
    scope: CoroutineScope,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    queueSheetController: QueueSheetController,
    sheetModalOverlayController: SheetModalOverlayController
): SheetActionHandlers {
    val queueSheetControllerState = rememberUpdatedState(queueSheetController)
    val sheetModalOverlayControllerState = rememberUpdatedState(sheetModalOverlayController)
    val playerViewModelState = rememberUpdatedState(playerViewModel)

    val openQueueSheet = remember {
        { queueSheetControllerState.value.animate(true) }
    }
    val animateQueueSheet = remember {
        { expanded: Boolean -> queueSheetControllerState.value.animate(expanded) }
    }
    val beginQueueDrag = remember {
        { queueSheetControllerState.value.beginDrag() }
    }
    val dragQueueBy = remember {
        { dragAmount: Float -> queueSheetControllerState.value.dragBy(dragAmount) }
    }
    val endQueueDrag = remember {
        { totalDrag: Float, velocity: Float ->
            queueSheetControllerState.value.endDrag(totalDrag, velocity)
        }
    }
    val onSelectedSongForInfoChange = remember {
        { song: Song?, queueIndex: Int? ->
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(song, queueIndex)
        }
    }
    val onLaunchSaveQueueOverlay = remember {
        { songs: List<Song>, defaultName: String, onConfirm: (String, List<String>) -> Unit ->
            sheetModalOverlayControllerState.value.launchSaveQueueOverlay(
                songs = songs,
                defaultName = defaultName,
                onConfirm = onConfirm
            )
        }
    }
    // The player slides down while the page opens behind it.
    val leavePlayer: () -> Unit = remember {
        {
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
        }
    }
    // The album is looked up first: the player stays where it is when there is no page to open.
    val openAlbum: (Long, String?) -> Unit = remember(scope, navController) {
        { storedAlbumId: Long, songId: String? ->
            scope.launch {
                val albumId = playerViewModelState.value.resolveIndexedAlbumId(storedAlbumId, songId)
                if (albumId != -1L) {
                    leavePlayer()
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                }
            }
        }
    }
    val onNavigateToAlbum: (Song) -> Unit = remember(openAlbum) {
        { song: Song -> openAlbum(song.albumId, song.id) }
    }
    val onNavigateToArtistById: (Long) -> Unit = remember(navController) {
        { artistId: Long ->
            if (artistId != -1L && artistId != 0L) {
                leavePlayer()
                navController.navigateSafelyReplacing(
                    route = Screen.ArtistDetail.createRoute(artistId),
                    patternToPop = Screen.ArtistDetail.route
                )
            }
        }
    }
    val onNavigateToArtist: (Song) -> Unit = remember(onNavigateToArtistById) {
        { song: Song -> onNavigateToArtistById(song.artistId) }
    }
    val onNavigateToGenre = remember(scope, navController) {
        { song: Song ->
            if (!song.genre.isNullOrEmpty()) {
                leavePlayer()
                navController.navigateSafelyReplacing(
                    route = Screen.GenreDetail.createRoute(song.genre),
                    patternToPop = Screen.GenreDetail.route
                )
            }
        }
    }

    val onNavigateToEqualizer: () -> Unit = remember(scope, navController) {
        {
            leavePlayer()
            navController.navigateSafely(Screen.Equalizer.createRoute())
        }
    }

    val onNavigateToVisualizer: () -> Unit = remember(navController) {
        {
            leavePlayer()
            navController.navigateSafely(Screen.Visualizer.route)
        }
    }

    // The "Playing from" header: collapse the player, then open the page the queue came from.
    val onNavigateToQueueSource: (PlaybackQueueSource) -> Unit = remember(scope, navController) {
        { target: PlaybackQueueSource ->
            if (target !is PlaybackQueueSource.Album) leavePlayer()
            when (target) {
                is PlaybackQueueSource.Playlist -> navController.navigateSafelyReplacing(
                    route = Screen.PlaylistDetail.createRoute(target.playlistId),
                    patternToPop = Screen.PlaylistDetail.route
                )
                // Folders open as a playlist, as from the Library's folder view.
                is PlaybackQueueSource.Folder -> navController.navigateSafelyReplacing(
                    route = Screen.PlaylistDetail.createRoute(
                        PlaylistViewModel.FOLDER_PLAYLIST_PREFIX + target.path
                    ),
                    patternToPop = Screen.PlaylistDetail.route
                )
                is PlaybackQueueSource.Album -> openAlbum(target.albumId, target.songIdHint)
                is PlaybackQueueSource.Artist -> navController.navigateSafelyReplacing(
                    route = Screen.ArtistDetail.createRoute(target.artistId),
                    patternToPop = Screen.ArtistDetail.route
                )
                is PlaybackQueueSource.Genre -> navController.navigateSafelyReplacing(
                    route = Screen.GenreDetail.createRoute(target.genreName),
                    patternToPop = Screen.GenreDetail.route
                )
            }
        }
    }

    return SheetActionHandlers(
        openQueueSheet = openQueueSheet,
        animateQueueSheet = animateQueueSheet,
        beginQueueDrag = beginQueueDrag,
        dragQueueBy = dragQueueBy,
        endQueueDrag = endQueueDrag,
        onSelectedSongForInfoChange = onSelectedSongForInfoChange,
        onLaunchSaveQueueOverlay = onLaunchSaveQueueOverlay,
        onNavigateToAlbum = onNavigateToAlbum,
        onNavigateToArtist = onNavigateToArtist,
        onNavigateToArtistById = onNavigateToArtistById,
        onNavigateToGenre = onNavigateToGenre,
        onNavigateToEqualizer = onNavigateToEqualizer,
        onNavigateToVisualizer = onNavigateToVisualizer,
        onNavigateToQueueSource = onNavigateToQueueSource
    )
}
