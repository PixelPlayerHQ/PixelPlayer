package com.pixel.player.presentation.screens

import android.text.format.Formatter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.offline.DownloadMoveProgress
import com.pixel.player.data.offline.DownloadMoveResult
import com.pixel.player.data.offline.DownloadMoveState
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.player.SecondaryOnPrimaryContainerAlpha
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.settings.search.ScrollToSettingsHighlight
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.CloudDownloadsUiState
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.viewmodel.DownloadLocationUiState
import com.pixel.player.presentation.utils.rememberPickerLauncher

@Composable
fun CloudDownloadsScreen(
    onBack: () -> Unit,
    highlightKey: String? = null,
    viewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val exportFolder by viewModel.exportFolder.collectAsStateWithLifecycle(initialValue = null)
    val queueingAll by viewModel.queueingAll.collectAsStateWithLifecycle()
    val location by viewModel.location.collectAsStateWithLifecycle()
    var confirmDownloadAll by rememberSaveable { mutableStateOf(false) }
    var confirmCancelQueued by rememberSaveable { mutableStateOf(false) }
    val folderPicker = rememberPickerLauncher(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::selectExportFolder)
    }
    CloudDownloadToasts(viewModel)
    // The user may come back from the system settings after making room.
    LifecycleResumeEffect(viewModel, state.waitsForSpace) {
        if (state.waitsForSpace) viewModel.resumeDownloads()
        onPauseOrDispose { }
    }

    // The queue goes on once the chosen volume is connected again.
    LaunchedEffect(viewModel, location.isUnavailable) {
        if (!location.isUnavailable) viewModel.resumeDownloads()
    }

    if (confirmCancelQueued) {
        AppAlertDialog(
            onDismissRequest = { confirmCancelQueued = false },
            title = { Text(stringResource(R.string.download_cancel_queued_title)) },
            text = {
                Text(
                    stringResource(
                        if (state.isPaused) R.string.download_cancel_queued_paused_description
                        else R.string.download_cancel_queued_description
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancelQueued = false
                    viewModel.cancelQueued()
                }) { Text(stringResource(R.string.download_cancel_queued)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelQueued = false }) {
                    Text(stringResource(R.string.download_keep_queued))
                }
            }
        )
    }

    if (confirmDownloadAll) {
        AppAlertDialog(
            onDismissRequest = { confirmDownloadAll = false },
            title = { Text(stringResource(R.string.cloud_download_all_title)) },
            text = { Text(stringResource(R.string.cloud_download_all_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDownloadAll = false
                    viewModel.downloadAll()
                }) { Text(stringResource(R.string.cloud_download_all_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownloadAll = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    val lazyListState = rememberLazyListState()
    ScrollToSettingsHighlight(lazyListState) { itemKey -> LOCATION_ITEM_INDEX.takeIf { itemKey == LOCATION_ITEM_KEY } }
    CollapsibleTopBarScreen(
        title = stringResource(R.string.cloud_downloads_title),
        onBackClick = onBack,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = miniPlayerClearance()
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                StorageSummaryCard(state)
            }

            item {
                Button(
                    onClick = { confirmDownloadAll = true },
                    shapes = ButtonDefaults.shapes(),
                    enabled = !queueingAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (queueingAll) R.string.cloud_download_queueing
                            else R.string.cloud_download_all_action
                        )
                    )
                }
            }

            // At LOCATION_ITEM_INDEX.
            item {
                DownloadLocationCard(
                    state = location,
                    onChoose = viewModel::chooseLocation,
                    onMove = viewModel::moveDownloads,
                    onStopMoving = viewModel::stopMoving,
                    modifier = Modifier.settingHighlight(LOCATION_ITEM_KEY, highlightKey, RoundedCornerShape(28.dp))
                )
            }

            item {
                ExportFolderCard(
                    folderName = exportFolder?.name,
                    // On removable storage the downloads themselves aren't private to the app.
                    description = if (location.options.firstOrNull()?.isChosen != false) {
                        R.string.cloud_download_export_folder_description
                    } else {
                        R.string.download_export_folder_description
                    },
                    onChoose = { folderPicker.launch(exportFolder?.uri) },
                    onClear = viewModel::clearExportFolder
                )
            }

            if (!state.isLoading && state.totalCount == 0) {
                item { DownloadsEmptyState() }
            }

            if (state.isPaused) {
                item(key = "queue_paused") { QueuePausedCard(onResume = viewModel::resumeAll) }
            }

            if (state.waitsForSpace && !location.isUnavailable) {
                item(key = "waits_for_space") { WaitsForSpaceCard(onRetry = viewModel::retryWaiting) }
            }

            if (state.active.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_active_section),
                        count = state.active.size
                    ) {
                        if (!state.isPaused) {
                            FilledTonalButton(onClick = viewModel::pauseAll, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.download_pause_all))
                            }
                        }
                        if (state.hasQueued) {
                            TextButton(onClick = { confirmCancelQueued = true }, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.download_cancel_queued))
                            }
                        }
                    }
                }
                items(state.active, key = OfflineDownload::downloadId, contentType = { "download_active" }) { download ->
                    DownloadItemCard(
                        download = download,
                        onRemove = { viewModel.remove(download) },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            if (state.failed.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_failed_section),
                        count = state.failed.size
                    ) {
                        FilledTonalButton(onClick = viewModel::retryAllFailed, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.download_retry_all))
                        }
                    }
                }
                items(state.failed, key = OfflineDownload::downloadId, contentType = { "download_failed" }) { download ->
                    DownloadItemCard(
                        download = download,
                        onRemove = { viewModel.remove(download) },
                        modifier = Modifier.animateItem(),
                        onRetry = { viewModel.retry(download) }
                    )
                }
            }

            if (state.completed.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_completed_section),
                        count = state.completed.size
                )
                }
                items(state.completed, key = OfflineDownload::downloadId, contentType = { "download_completed" }) { download ->
                    DownloadItemCard(
                        download = download,
                        onRemove = { viewModel.remove(download) },
                        modifier = Modifier.animateItem(),
                        onExport = if (exportFolder != null && download.localPath != null && download.isAvailable) {
                            { viewModel.export(download) }
                        } else null
                    )
                }
            }
        }
    }
}

private const val LOCATION_ITEM_KEY = "item_cloud_downloads_location"
private const val LOCATION_ITEM_INDEX = 2

@Composable
private fun DownloadLocationCard(
    state: DownloadLocationUiState,
    onChoose: (volumeId: String?) -> Unit,
    onMove: () -> Unit,
    onStopMoving: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.download_location_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.download_location_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // Changing the place while files move there would leave them in both.
            val isMoving = state.move is DownloadMoveState.Running
            Column(modifier = Modifier.selectableGroup()) {
                state.options.forEach { option ->
                    LocationOptionRow(option, enabled = !isMoving, onClick = { onChoose(option.volumeId) })
                }
            }
            if (state.options.size == 1) {
                Text(
                    stringResource(R.string.download_location_no_volume),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.isUnavailable) {
                Text(
                    stringResource(R.string.download_location_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            when (val move = state.move) {
                is DownloadMoveState.Running -> MoveProgress(move.progress, onStopMoving)
                is DownloadMoveState.Idle ->
                    if (state.elsewhereCount > 0) MoveOffer(state.elsewhereCount, move.result, onMove)
            }
        }
    }
}

@Composable
private fun LocationOptionRow(option: DownloadLocationUiState.Option, enabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = option.isChosen, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = option.isChosen, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.name ?: stringResource(
                    if (option.volumeId == null) R.string.storage_internal else R.string.download_location_other_volume
                ),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = option.freeBytes?.let {
                    stringResource(R.string.download_location_free_space, Formatter.formatShortFileSize(context, it))
                } ?: stringResource(R.string.download_volume_not_connected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MoveOffer(count: Int, lastResult: DownloadMoveResult?, onMove: () -> Unit) {
    val problem = when (lastResult) {
        DownloadMoveResult.NO_SPACE -> R.string.download_location_move_no_space
        DownloadMoveResult.FAILED -> R.string.download_location_move_failed
        DownloadMoveResult.LOCATION_UNAVAILABLE, DownloadMoveResult.FINISHED, null -> null
    }
    if (problem != null) {
        Text(
            stringResource(problem),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
    }
    Text(
        pluralStringResource(R.plurals.download_location_elsewhere, count, count),
        style = MaterialTheme.typography.bodyMedium
    )
    OutlinedButton(onClick = onMove, shapes = ButtonDefaults.shapes()) {
        Text(stringResource(R.string.download_location_move))
    }
}

@Composable
private fun MoveProgress(progress: DownloadMoveProgress, onStop: () -> Unit) {
    Text(
        stringResource(R.string.download_location_moving),
        style = MaterialTheme.typography.titleSmall
    )
    val fraction = progress.fraction
    if (fraction == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.download_location_move_progress, progress.movedFiles, progress.totalFiles),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    OutlinedButton(onClick = onStop, shapes = ButtonDefaults.shapes()) {
        Text(stringResource(R.string.download_location_stop_moving))
    }
}

@Composable
private fun QueuePausedCard(onResume: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.download_queue_paused_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.download_queue_paused_description),
                style = MaterialTheme.typography.bodyMedium
            )
            Button(onClick = onResume, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.download_resume_all))
            }
        }
    }
}

@Composable
private fun ExportFolderCard(
    folderName: String?,
    @StringRes description: Int,
    onChoose: () -> Unit,
    onClear: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.cloud_download_export_folder_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (folderName != null) {
                Text(
                    stringResource(R.string.cloud_download_export_folder_selected, folderName),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(onClick = onChoose, shapes = ButtonDefaults.shapes()) {
                Text(
                    stringResource(
                        if (folderName == null) R.string.cloud_download_export_choose_folder
                        else R.string.cloud_download_export_change_folder
                    )
                )
            }
            if (folderName != null) {
                TextButton(onClick = onClear, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.cloud_download_export_disable))
                }
            }
        }
    }
}

@Composable
private fun StorageSummaryCard(state: CloudDownloadsUiState) {
    val context = LocalContext.current
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.cloud_downloads_storage_used),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                // Empty until the downloads are read; each text still takes up its line.
                Text(
                    text = if (state.isLoading) "" else Formatter.formatShortFileSize(context, state.usedBytes),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = if (state.isLoading) {
                        ""
                    } else {
                        stringResource(
                            R.string.cloud_downloads_storage_summary,
                            state.completed.size,
                            state.totalCount
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = SecondaryOnPrimaryContainerAlpha)
                )
            }
        }
    }
}

@Composable
private fun WaitsForSpaceCard(onRetry: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.cloud_download_error_no_space),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.cloud_downloads_waiting_for_space),
                style = MaterialTheme.typography.bodyMedium
            )
            Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.cloud_download_retry))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, actions: (@Composable () -> Unit)? = null) {
    Column(modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
        Text(
            text = stringResource(R.string.cloud_downloads_section_count, title, count),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (actions != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
private fun DownloadItemCard(
    download: OfflineDownload,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val visual = download.status.visual()
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(visual.containerColor(), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = null,
                    tint = visual.contentColor()
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title.ifBlank {
                        stringResource(R.string.cloud_downloads_unknown_track)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (download.provider == YouTubeIds.SCHEME) {
                        stringResource(R.string.youtube_music)
                    } else {
                        download.provider.replaceFirstChar { it.uppercase() }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusText(download, context),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (download.status == OfflineDownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (download.status == OfflineDownloadStatus.DOWNLOADING) {
                    Spacer(Modifier.height(8.dp))
                    val progress = download.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            onRetry?.let {
                IconButton(onClick = it, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cloud_download_retry),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            onExport?.let {
                IconButton(onClick = it, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Rounded.SaveAlt,
                        contentDescription = stringResource(R.string.cloud_download_export_copy)
                    )
                }
            }
            IconButton(onClick = onRemove, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.cloud_remove_download),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun DownloadsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.CloudDownload,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.cloud_downloads_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.cloud_downloads_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class DownloadVisual(
    val icon: ImageVector,
    val containerColor: @Composable () -> Color,
    val contentColor: @Composable () -> Color
)

@Composable
private fun OfflineDownloadStatus.visual(): DownloadVisual = when (this) {
    OfflineDownloadStatus.COMPLETE -> DownloadVisual(
        Icons.Rounded.CheckCircle,
        { MaterialTheme.colorScheme.secondaryContainer },
        { MaterialTheme.colorScheme.onSecondaryContainer }
    )
    OfflineDownloadStatus.QUEUED -> DownloadVisual(
        Icons.Rounded.HourglassTop,
        { MaterialTheme.colorScheme.tertiaryContainer },
        { MaterialTheme.colorScheme.onTertiaryContainer }
    )
    OfflineDownloadStatus.DOWNLOADING -> DownloadVisual(
        Icons.Rounded.CloudDownload,
        { MaterialTheme.colorScheme.primaryContainer },
        { MaterialTheme.colorScheme.onPrimaryContainer }
    )
    OfflineDownloadStatus.FAILED -> DownloadVisual(
        Icons.Rounded.Error,
        { MaterialTheme.colorScheme.errorContainer },
        { MaterialTheme.colorScheme.onErrorContainer }
    )
}

@Composable
private fun statusText(download: OfflineDownload, context: android.content.Context): String =
    when (download.status) {
        OfflineDownloadStatus.COMPLETE -> if (download.isAvailable) {
            context.getString(
                R.string.cloud_downloads_downloaded_size,
                Formatter.formatShortFileSize(context, download.bytesDownloaded)
            )
        } else {
            context.getString(R.string.download_volume_not_connected)
        }
        OfflineDownloadStatus.QUEUED -> context.getString(
            if (download.isPaused) R.string.download_paused else download.error?.text ?: R.string.cloud_download_queued
        )
        OfflineDownloadStatus.DOWNLOADING -> download.progress?.let {
            context.getString(R.string.cloud_download_progress, (it * 100).toInt())
        } ?: context.getString(R.string.cloud_downloading)
        OfflineDownloadStatus.FAILED ->
            context.getString(download.error?.text ?: R.string.cloud_downloads_failed_fallback)
    }

@get:StringRes
private val OfflineDownloadError.text: Int
    get() = when (this) {
        OfflineDownloadError.NO_SPACE -> R.string.cloud_download_error_no_space
        OfflineDownloadError.LOCATION_UNAVAILABLE -> R.string.download_volume_not_connected
        OfflineDownloadError.CONNECTION -> R.string.cloud_download_error_connection
        OfflineDownloadError.ACCESS_DENIED -> R.string.cloud_download_error_access_denied
        OfflineDownloadError.NOT_FOUND -> R.string.cloud_download_error_not_found
        OfflineDownloadError.SERVER -> R.string.cloud_download_error_server
        OfflineDownloadError.NOT_AUDIO -> R.string.cloud_download_error_not_audio
        OfflineDownloadError.TOO_LARGE -> R.string.cloud_download_error_too_large
        OfflineDownloadError.ACCOUNT_UNAVAILABLE -> R.string.cloud_download_error_account
        OfflineDownloadError.INTERRUPTED -> R.string.cloud_download_error_interrupted
    }
