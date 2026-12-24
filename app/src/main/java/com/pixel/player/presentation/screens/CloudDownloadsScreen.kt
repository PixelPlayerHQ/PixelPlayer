package com.pixel.player.presentation.screens

import android.text.format.Formatter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.player.SecondaryOnPrimaryContainerAlpha
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.viewmodel.CloudDownloadsUiState
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.utils.rememberPickerLauncher

@Composable
fun CloudDownloadsScreen(
    onBack: () -> Unit,
    viewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val exportFolder by viewModel.exportFolder.collectAsStateWithLifecycle(initialValue = null)
    val queueingAll by viewModel.queueingAll.collectAsStateWithLifecycle()
    var confirmDownloadAll by rememberSaveable { mutableStateOf(false) }
    val folderPicker = rememberPickerLauncher(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::selectExportFolder)
    }
    CloudDownloadToasts(viewModel)
    // The user may come back from the system settings after making room.
    LifecycleResumeEffect(viewModel, state.waitsForSpace) {
        if (state.waitsForSpace) viewModel.resumeDownloads()
        onPauseOrDispose { }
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

            item {
                ExportFolderCard(
                    folderName = exportFolder?.name,
                    onChoose = { folderPicker.launch(exportFolder?.uri) },
                    onClear = viewModel::clearExportFolder
                )
            }

            if (!state.isLoading && state.totalCount == 0) {
                item { DownloadsEmptyState() }
            }

            if (state.waitsForSpace) {
                item(key = "waits_for_space") { WaitsForSpaceCard(onRetry = viewModel::retryWaiting) }
            }

            if (state.active.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_active_section),
                        count = state.active.size
                    )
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
                    )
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
                        onExport = if (exportFolder != null && download.localPath != null) {
                            { viewModel.export(download) }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportFolderCard(
    folderName: String?,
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
                stringResource(R.string.cloud_download_export_folder_description),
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
private fun SectionHeader(title: String, count: Int) {
    Text(
        text = stringResource(R.string.cloud_downloads_section_count, title, count),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp)
    )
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
                    text = download.provider.replaceFirstChar { it.uppercase() },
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
        OfflineDownloadStatus.COMPLETE -> context.getString(
            R.string.cloud_downloads_downloaded_size,
            Formatter.formatShortFileSize(context, download.bytesDownloaded)
        )
        OfflineDownloadStatus.QUEUED -> context.getString(download.error?.text ?: R.string.cloud_download_queued)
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
        OfflineDownloadError.CONNECTION -> R.string.cloud_download_error_connection
        OfflineDownloadError.ACCESS_DENIED -> R.string.cloud_download_error_access_denied
        OfflineDownloadError.NOT_FOUND -> R.string.cloud_download_error_not_found
        OfflineDownloadError.SERVER -> R.string.cloud_download_error_server
        OfflineDownloadError.NOT_AUDIO -> R.string.cloud_download_error_not_audio
        OfflineDownloadError.TOO_LARGE -> R.string.cloud_download_error_too_large
        OfflineDownloadError.ACCOUNT_UNAVAILABLE -> R.string.cloud_download_error_account
        OfflineDownloadError.INTERRUPTED -> R.string.cloud_download_error_interrupted
    }
