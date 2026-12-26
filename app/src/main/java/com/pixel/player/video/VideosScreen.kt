package com.pixel.player.video

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.MiniPlayerHeight

private enum class VideoAccess { NONE, PARTIAL, FULL }

private fun Context.isGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun Context.videoAccess(): VideoAccess = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
        if (isGranted(Manifest.permission.READ_EXTERNAL_STORAGE)) VideoAccess.FULL else VideoAccess.NONE
    isGranted(Manifest.permission.READ_MEDIA_VIDEO) -> VideoAccess.FULL
    // Android 14 lets people share only the videos they pick.
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        isGranted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> VideoAccess.PARTIAL
    else -> VideoAccess.NONE
}

private fun videoPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** The tab with every video on the device. A tap opens [VideoPlayerActivity]. */
@Composable
fun VideosScreen(
    paddingValues: PaddingValues,
    viewModel: VideoLibraryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(context.videoAccess()) }
    var wasDenied by rememberSaveable { mutableStateOf(false) }
    var selectedFolderId by rememberSaveable { mutableStateOf<Long?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        access = context.videoAccess()
        wasDenied = access == VideoAccess.NONE
        if (access != VideoAccess.NONE) viewModel.refresh()
    }

    // Also runs on the way back from the player or the system settings.
    LifecycleResumeEffect(viewModel) {
        access = context.videoAccess()
        if (access != VideoAccess.NONE) viewModel.refresh()
        onPauseOrDispose { }
    }

    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPadding = paddingValues.calculateBottomPadding() + MiniPlayerHeight + 24.dp

    if (access == VideoAccess.NONE) {
        VideoMessage(
            text = stringResource(R.string.videos_permission_message),
            modifier = Modifier.padding(top = topPadding, bottom = bottomPadding),
        ) {
            Button(onClick = { permissionLauncher.launch(videoPermissions()) }) {
                Text(stringResource(R.string.videos_permission_allow))
            }
            if (wasDenied) {
                TextButton(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                        )
                    }
                ) {
                    Text(stringResource(R.string.videos_permission_settings))
                }
            }
        }
        return
    }

    val library = uiState
    if (library == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    // The chosen folder may be gone after a refresh.
    val folderId = selectedFolderId?.takeIf { id -> library.folders.any { it.id == id } }
    val shownVideos = remember(library, folderId) {
        if (folderId == null) library.videos else library.videos.filter { it.folderId == folderId }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = topPadding + 16.dp,
            bottom = bottomPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.tab_videos),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        if (access == VideoAccess.PARTIAL) {
            item(key = "partial_access", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(
                        text = stringResource(R.string.videos_partial_access),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { permissionLauncher.launch(videoPermissions()) }) {
                        Text(stringResource(R.string.videos_partial_access_change))
                    }
                }
            }
        }
        if (library.folders.size > 1) {
            item(key = "folders", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "all") {
                        FilterChip(
                            selected = folderId == null,
                            onClick = { selectedFolderId = null },
                            label = { Text(stringResource(R.string.videos_all_folders)) },
                        )
                    }
                    items(library.folders, key = { it.id }) { folder ->
                        FilterChip(
                            selected = folderId == folder.id,
                            onClick = { selectedFolderId = folder.id },
                            label = { Text(folder.name) },
                        )
                    }
                }
            }
        }
        if (shownVideos.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                VideoMessage(
                    text = stringResource(R.string.videos_empty),
                    modifier = Modifier.height(320.dp),
                )
            }
        }
        items(shownVideos, key = { it.id }) { video ->
            VideoCard(
                video = video,
                onClick = {
                    context.startActivity(VideoPlayerActivity.createIntent(context, shownVideos, video))
                },
            )
        }
    }
}

@Composable
private fun VideoMessage(
    text: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_videos_24),
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        actions()
    }
}

@Composable
private fun VideoCard(video: VideoItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState(VideoThumbnails.cached(video.uri), video.uri) {
        value = VideoThumbnails.load(context, video.uri)
    }
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            val image = thumbnail
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_videos_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = formatVideoDuration(video.durationMs),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
            if (video.resumePositionMs > 0L && video.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth((video.resumePositionMs.toFloat() / video.durationMs).coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        Text(
            text = video.title,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${video.folderName} · ${Formatter.formatShortFileSize(context, video.sizeBytes)}",
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
