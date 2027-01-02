package com.pixel.player.presentation.components.player

import com.pixel.player.ui.theme.appCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.QueueActionsMenu
import com.pixel.player.presentation.components.QueueControlsToolbar
import com.pixel.player.presentation.components.QueueHeader
import com.pixel.player.presentation.components.QueuePlaylistSongItem
import com.pixel.player.presentation.components.QueueRowGap
import com.pixel.player.presentation.components.QueueToolbarMenuButton
import com.pixel.player.presentation.components.QueueUndoBar
import com.pixel.player.presentation.components.SaveQueueAsPlaylistSheet
import com.pixel.player.presentation.components.queuePlaylistName
import com.pixel.player.presentation.components.scoped.FollowPlayingRowEffect
import com.pixel.player.presentation.components.scoped.QueueReorderEffect
import com.pixel.player.presentation.components.scoped.QueueRowsState
import com.pixel.player.presentation.components.scoped.queueWindow
import com.pixel.player.presentation.components.scoped.scrollToQueueRow
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.presentation.navidrome.playqueue.ContinueFromServerMenuButton
import com.pixel.player.utils.PlaybackSpeedUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The queue beside the player on wide windows. It stays composed while the player is collapsed. */
@Composable
fun EmbeddedQueuePane(
    queue: ImmutableList<Song>,
    currentQueueSourceName: String,
    currentSongId: String?,
    currentMediaItemIndex: Int = -1,
    isPlaying: Boolean,
    isPlayerExpanded: Boolean,
    onPlaySong: (Song, Int) -> Unit,
    onRemoveSong: (songId: String, queueIndex: Int) -> Unit,
    onReorder: suspend (from: Int, to: Int) -> Boolean,
    onSongInfoClick: (song: Song, queueIndex: Int) -> Unit,
    onClose: (() -> Unit)? = null,
    onMenuOpenChange: (Boolean) -> Unit = {},
    isShuffleOn: Boolean = false,
    repeatMode: Int = Player.REPEAT_MODE_OFF,
    onToggleShuffle: () -> Unit = {},
    onToggleRepeat: () -> Unit = {},
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    keepPlayingViewModel: com.pixel.player.presentation.viewmodel.KeepPlayingViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val keepPlayingAddedIds by keepPlayingViewModel.addedMediaIds.collectAsStateWithLifecycle()
    val showKeepPlayingReasons = com.pixel.player.presentation.components.rememberWhyThisSong(keepPlayingViewModel::reasonsFor)
    val showQueueHistory by playerViewModel.showQueueHistory.collectAsStateWithLifecycle()
    val window = remember(queue, currentSongId, currentMediaItemIndex, showQueueHistory) {
        queueWindow(queue, currentSongId, currentMediaItemIndex, showQueueHistory)
    }
    val playingRow = window.playingRow
    val rowsState = remember { QueueRowsState() }
    val rows = rowsState.rows(window)
    // Only the playing row reads it, so pausing recomposes no other row.
    val isPlayingState = rememberUpdatedState(isPlaying)

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = playingRow.coerceAtLeast(0))
    val queueCoroutineScope = rememberCoroutineScope()

    var isFabExpanded by rememberSaveable { mutableStateOf(false) }
    var showTimerOptions by rememberSaveable { mutableStateOf(false) }
    var showSpeedSheet by rememberSaveable { mutableStateOf(false) }
    var showClearQueueDialog by rememberSaveable { mutableStateOf(false) }
    // The queue as it was when saving it as a playlist began: it may change under the open sheet.
    var songsToSave by remember { mutableStateOf<ImmutableList<Song>?>(null) }

    val activeTimerValueDisplay = playerViewModel.activeTimerValueDisplay.collectAsStateWithLifecycle()
    val defaultPlaybackSpeed = playerViewModel.defaultPlaybackSpeed.collectAsStateWithLifecycle()
    val currentSongPlaybackSpeed = playerViewModel.currentSongPlaybackSpeed.collectAsStateWithLifecycle()
    val playbackSpeed = remember {
        derivedStateOf { currentSongPlaybackSpeed.value ?: defaultPlaybackSpeed.value }
    }

    LaunchedEffect(isPlayerExpanded) {
        if (!isPlayerExpanded) isFabExpanded = false
    }

    // Composed only while the menu is open, so it registers after the player's own back handler
    // and closes the menu before back collapses the player.
    if (isPlayerExpanded && isFabExpanded) {
        BackHandler { isFabExpanded = false }
        DisposableEffect(Unit) {
            onMenuOpenChange(true)
            onDispose { onMenuOpenChange(false) }
        }
    }

    var reorderHandleInUse by remember { mutableStateOf(false) }

    val reorderableState = rememberReorderableLazyListState(
        lazyListState = listState,
        onMove = { from, to -> rowsState.move(from.index, from.key, to.index, to.key) },
    )
    val isReordering by remember(reorderableState) {
        derivedStateOf { reorderableState.isAnyItemDragging }
    }

    QueueReorderEffect(rowsState, isReordering, onReorder)
    FollowPlayingRowEffect(
        listState = listState,
        rows = rows,
        playingRow = playingRow,
        isVisible = isPlayerExpanded,
        isReordering = isReordering || reorderHandleInUse
    )

    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current

    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            QueueHeader(
                queueSourceName = currentQueueSourceName,
                isQueueEmpty = rows.size == 0,
                upcomingCount = window.upcomingCount,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 20.dp, bottom = 12.dp),
                onLocateCurrentSong = {
                    if (playingRow >= 0) {
                        queueCoroutineScope.launch { listState.scrollToQueueRow(playingRow) }
                    }
                },
                onClose = onClose
            )

            if (rows.size == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    com.pixel.player.presentation.components.expressive.ExpressiveEmptyState(
                        icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(
                            Icons.AutoMirrored.Rounded.QueueMusic
                        ),
                        title = stringResource(R.string.library_m3e_queue_empty_title),
                        body = stringResource(R.string.library_m3e_queue_empty_body)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = !(isReordering || reorderHandleInUse),
                        verticalArrangement = Arrangement.spacedBy(QueueRowGap),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = 10.dp,
                            bottom = 96.dp
                        )
                    ) {
                        items(
                            count = rows.size,
                            key = { index -> rows.keyAt(index) },
                            contentType = { "queue_song" }
                        ) { index ->
                            val rowKey = rows.keyAt(index)
                            val song = rows.songAt(index)
                            val canReorder = index > playingRow
                            ReorderableItem(
                                state = reorderableState,
                                key = rowKey,
                                enabled = canReorder,
                                animateItemModifier = when {
                                    isReordering || reorderHandleInUse || rows.isReordered -> Modifier.animateItem(
                                        placementSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                    else -> Modifier.animateItem(
                                        fadeInSpec = tween(durationMillis = 140),
                                        fadeOutSpec = tween(durationMillis = 120),
                                        placementSpec = tween(durationMillis = 180)
                                    )
                                }
                            ) { isDragging ->
                                val scaleState = animateFloatAsState(
                                    targetValue = if (isDragging) 1.015f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    label = "scaleAnimation"
                                )

                                QueuePlaylistSongItem(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            val s = scaleState.value
                                            scaleX = s
                                            scaleY = s
                                        },
                                    onClick = { onPlaySong(song, rows.queueIndexAt(index)) },
                                    onLongClick = { onSongInfoClick(song, rows.queueIndexAt(index)) },
                                    song = song,
                                    isCurrentSong = index == playingRow,
                                    isPlaying = index == playingRow && isPlayingState.value,
                                    isDragging = isDragging,
                                    isFirst = index == 0,
                                    isLast = index == rows.size - 1,
                                    onRemoveClick = { onRemoveSong(song.id, rows.queueIndexAt(index)) },
                                    isReorderModeEnabled = false,
                                    isDragHandleVisible = canReorder,
                                    isRemoveButtonVisible = false,
                                    enableSwipeToDismiss = canReorder,
                                    swipeStateIdentity = rowKey,
                                    onDismissSong = {
                                        rowsState.expectRemoval(rowKey)
                                        onRemoveSong(song.id, rows.queueIndexAt(index))
                                    },
                                    isFromPlaylist = false,
                                    onMoreOptionsClick = { onSongInfoClick(song, rows.queueIndexAt(index)) },
                                    addedByKeepPlaying = song.id in keepPlayingAddedIds,
                                    onKeepPlayingInfoClick = showKeepPlayingReasons,
                                    dragHandle = {
                                        IconButton(
                                            onClick = {},
                                            modifier = Modifier
                                                .draggableHandle(
                                                    enabled = rows.canMoveRows,
                                                    onDragStarted = {
                                                        reorderHandleInUse = true
                                                        performAppCompatHapticFeedback(
                                                            view,
                                                            appHapticsConfig,
                                                            HapticFeedbackConstantsCompat.GESTURE_START
                                                        )
                                                    },
                                                    onDragStopped = {
                                                        reorderHandleInUse = false
                                                        performAppCompatHapticFeedback(
                                                            view,
                                                            appHapticsConfig,
                                                            HapticFeedbackConstantsCompat.GESTURE_END
                                                        )
                                                    }
                                                )
                                                .size(40.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DragIndicator,
                                                contentDescription = stringResource(R.string.presentation_batch_b_reorder_song),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }

                    ExpressiveScrollBar(
                        listState = listState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 16.dp, end = 4.dp, bottom = 16.dp)
                    )

                    val isTimerActiveDerived = remember {
                        derivedStateOf { activeTimerValueDisplay.value != null }
                    }
                    val isSpeedModifiedDerived = remember {
                        derivedStateOf { !PlaybackSpeedUtils.isNormal(playbackSpeed.value) }
                    }

                    QueueUndoBar(
                        playerViewModel = playerViewModel,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 90.dp)
                            .zIndex(50f)
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .height(70.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QueueControlsToolbar(
                            isShuffleOn = isShuffleOn,
                            repeatMode = repeatMode,
                            isTimerActive = isTimerActiveDerived,
                            isLiveStation = RadioStationMedia.isStation(currentSongId),
                            isSpeedModified = isSpeedModifiedDerived,
                            onToggleShuffle = onToggleShuffle,
                            onToggleRepeat = onToggleRepeat,
                            onTimerClick = { showTimerOptions = true },
                            onSpeedClick = { showSpeedSheet = true },
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        MediumFloatingActionButton(
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(1f),
                            onClick = { isFabExpanded = !isFabExpanded },
                            shape = appCornerShape(
                                topStart = 8.dp,
                                topEnd = 50.dp,
                                bottomEnd = 50.dp,
                                bottomStart = 8.dp
                            ),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            elevation = FloatingActionButtonDefaults.elevation(0.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = stringResource(R.string.presentation_batch_e_cd_queue_actions),
                            )
                        }
                    }

                    QueueActionsMenu(
                        visible = isFabExpanded,
                        onDismiss = { isFabExpanded = false },
                        bottomPadding = 12.dp + 70.dp + 16.dp
                    ) {
                        if (playingRow >= 0) {
                            QueueToolbarMenuButton(
                                text = stringResource(R.string.presentation_batch_e_action_locate_current_song),
                                icon = Icons.Rounded.MyLocation,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                onClick = {
                                    isFabExpanded = false
                                    queueCoroutineScope.launch { listState.scrollToQueueRow(playingRow) }
                                }
                            )
                        }
                        QueueToolbarMenuButton(
                            text = stringResource(R.string.presentation_batch_e_action_clear_queue),
                            icon = Icons.Filled.ClearAll,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            onClick = {
                                isFabExpanded = false
                                showClearQueueDialog = true
                            }
                        )
                        QueueToolbarMenuButton(
                            text = stringResource(R.string.presentation_batch_e_action_save_as_playlist),
                            icon = Icons.Filled.LibraryAdd,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = {
                                isFabExpanded = false
                                songsToSave = queue
                            }
                        )
                        ContinueFromServerMenuButton(
                            onClick = { isFabExpanded = false },
                            playerViewModel = playerViewModel
                        )
                    }
                }
            }
        }

        if (showTimerOptions) {
            PlayerSleepTimerSheet(
                playerViewModel = playerViewModel,
                onDismiss = { showTimerOptions = false }
            )
        }

        if (showSpeedSheet) {
            PlayerSheetTheme {
                PlaybackSpeedBottomSheet(
                    speed = playbackSpeed.value,
                    currentSongOnly = currentSongPlaybackSpeed.value != null,
                    onSpeedChange = playerViewModel::setPlaybackSpeed,
                    onCurrentSongOnlyChange = { enabled ->
                        playerViewModel.setPlaybackSpeedCurrentSongOnly(enabled, playbackSpeed.value)
                    },
                    onDismiss = { showSpeedSheet = false }
                )
            }
        }

        if (showClearQueueDialog) {
            AppAlertDialog(
                onDismissRequest = { showClearQueueDialog = false },
                title = { Text(stringResource(R.string.presentation_batch_e_clear_queue_dialog_title)) },
                text = { Text(stringResource(R.string.presentation_batch_e_clear_queue_dialog_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            playerViewModel.clearQueueExceptCurrent()
                            showClearQueueDialog = false
                        }
                    ) {
                        Text(stringResource(R.string.presentation_batch_b_clear), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showClearQueueDialog = false }
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            )
        }

        songsToSave?.let { songs ->
            val resources = LocalResources.current
            SaveQueueAsPlaylistSheet(
                songs = songs,
                defaultName = remember(songs) { queuePlaylistName(resources, currentQueueSourceName) },
                onDismiss = { songsToSave = null },
                onConfirm = { name, chosen ->
                    playlistViewModel.createPlaylist(
                        name = name,
                        songIds = chosen.map { it.id },
                        songs = chosen,
                        isQueueGenerated = true
                    )
                }
            )
        }
    }
}
