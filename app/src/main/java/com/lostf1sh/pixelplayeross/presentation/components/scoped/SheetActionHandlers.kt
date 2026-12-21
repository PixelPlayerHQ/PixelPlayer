package com.lostf1sh.pixelplayeross.presentation.components.scoped

import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaybackQueueSource
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistViewModel
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafelyReplacing
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class SheetActionHandlers(
    val openQueueSheet: () -> Unit,
    val animateQueueSheet: (Boolean) -> Unit,
    val beginQueueDrag: () -> Unit,
    val dragQueueBy: (Float) -> Unit,
    val endQueueDrag: (Float, Float) -> Unit,
    val onSelectedSongForInfoChange: (Song?) -> Unit,
    val onLaunchSaveQueueOverlay: (List<Song>, String, (String, Set<String>) -> Unit) -> Unit,
    val onNavigateToAlbum: (Song) -> Unit,
    val onNavigateToArtist: (Song) -> Unit,
    val onNavigateToGenre: (Song) -> Unit,
    val onNavigateToEqualizer: () -> Unit,
    val onNavigateToQueueSource: (PlaybackQueueSource) -> Unit
)

@OptIn(UnstableApi::class)
@Composable
internal fun rememberSheetActionHandlers(
    scope: CoroutineScope,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    sheetMotionController: SheetMotionController,
    queueSheetController: QueueSheetController,
    sheetModalOverlayController: SheetModalOverlayController,
    sheetCollapsedTargetY: Float
): SheetActionHandlers {
    val queueSheetControllerState = rememberUpdatedState(queueSheetController)
    val sheetModalOverlayControllerState = rememberUpdatedState(sheetModalOverlayController)
    val sheetMotionControllerState = rememberUpdatedState(sheetMotionController)
    val sheetCollapsedTargetYState = rememberUpdatedState(sheetCollapsedTargetY)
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
        { song: Song? -> sheetModalOverlayControllerState.value.updateSelectedSongForInfo(song) }
    }
    val onLaunchSaveQueueOverlay = remember {
        { songs: List<Song>, defaultName: String, onConfirm: (String, Set<String>) -> Unit ->
            sheetModalOverlayControllerState.value.launchSaveQueueOverlay(
                songs = songs,
                defaultName = defaultName,
                onConfirm = onConfirm
            )
        }
    }
    val onNavigateToAlbum: (Song) -> Unit = remember(scope, navController) {
        { song: Song ->
            scope.launch {
                sheetMotionControllerState.value.snapCollapsed(sheetCollapsedTargetYState.value)
            }
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
            scope.launch {
                val albumId = playerViewModelState.value.resolveIndexedAlbumId(song.albumId, song.id)
                if (albumId != -1L) {
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                }
            }
        }
    }
    val onNavigateToArtist = remember(scope, navController) {
        { song: Song ->
            scope.launch {
                sheetMotionControllerState.value.snapCollapsed(sheetCollapsedTargetYState.value)
            }
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
            if (song.artistId != -1L) {
                navController.navigateSafelyReplacing(
                    route = Screen.ArtistDetail.createRoute(song.artistId),
                    patternToPop = Screen.ArtistDetail.route
                )
            }
        }
    }
    val onNavigateToGenre = remember(scope, navController) {
        { song: Song ->
            scope.launch {
                sheetMotionControllerState.value.snapCollapsed(sheetCollapsedTargetYState.value)
            }
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
            if (!song.genre.isNullOrEmpty()) {
                val encodedGenre = java.net.URLEncoder.encode(song.genre, "UTF-8")
                navController.navigateSafelyReplacing(
                    route = Screen.GenreDetail.createRoute(encodedGenre),
                    patternToPop = Screen.GenreDetail.route
                )
            }
        }
    }

    val onNavigateToEqualizer: () -> Unit = remember(scope, navController) {
        {
            scope.launch {
                sheetMotionControllerState.value.snapCollapsed(sheetCollapsedTargetYState.value)
            }
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
            navController.navigateSafely(Screen.Equalizer.createRoute())
        }
    }

    // The "Playing from" header: collapse the player, then open the page the queue came from.
    val onNavigateToQueueSource: (PlaybackQueueSource) -> Unit = remember(scope, navController) {
        { target: PlaybackQueueSource ->
            scope.launch {
                sheetMotionControllerState.value.snapCollapsed(sheetCollapsedTargetYState.value)
            }
            playerViewModelState.value.collapsePlayerSheet()
            queueSheetControllerState.value.animate(false)
            sheetModalOverlayControllerState.value.updateSelectedSongForInfo(null)
            when (target) {
                is PlaybackQueueSource.Playlist -> navController.navigateSafelyReplacing(
                    route = Screen.PlaylistDetail.createRoute(target.playlistId),
                    patternToPop = Screen.PlaylistDetail.route
                )
                // Folders open as a playlist, as from the Library's folder view.
                is PlaybackQueueSource.Folder -> navController.navigateSafelyReplacing(
                    route = Screen.PlaylistDetail.createRoute(
                        PlaylistViewModel.FOLDER_PLAYLIST_PREFIX + android.net.Uri.encode(target.path)
                    ),
                    patternToPop = Screen.PlaylistDetail.route
                )
                is PlaybackQueueSource.Album -> scope.launch {
                    val albumId = playerViewModelState.value.resolveIndexedAlbumId(target.albumId, target.songIdHint)
                    if (albumId != -1L) {
                        navController.navigateSafelyReplacing(
                            route = Screen.AlbumDetail.createRoute(albumId),
                            patternToPop = Screen.AlbumDetail.route
                        )
                    }
                }
                is PlaybackQueueSource.Artist -> navController.navigateSafelyReplacing(
                    route = Screen.ArtistDetail.createRoute(target.artistId),
                    patternToPop = Screen.ArtistDetail.route
                )
                is PlaybackQueueSource.Genre -> navController.navigateSafelyReplacing(
                    route = Screen.GenreDetail.createRoute(
                        java.net.URLEncoder.encode(target.genreName, "UTF-8")
                    ),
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
        onNavigateToGenre = onNavigateToGenre,
        onNavigateToEqualizer = onNavigateToEqualizer,
        onNavigateToQueueSource = onNavigateToQueueSource
    )
}
