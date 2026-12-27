package com.pixel.player.video

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.pista.PistaChip
import com.pixel.player.pista.PistaTitleFont
import com.pixel.player.presentation.components.MiniPlayerHeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

internal enum class VideoAccess { NONE, PARTIAL, FULL }

private fun Context.isGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun Context.videoAccess(): VideoAccess = when {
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

private enum class VideoTab(val label: Int) {
    ALL(R.string.videos_all), FOLDERS(R.string.videos_folders), SHORTS(R.string.videos_shorts), LISTS(R.string.videos_lists)
}

private enum class VideoSort(val label: Int) {
    NEWEST(R.string.videos_sort_newest), NAME(R.string.videos_sort_name),
    LONGEST(R.string.videos_sort_longest), BIGGEST(R.string.videos_sort_biggest);

    fun apply(videos: List<VideoItem>): List<VideoItem> = when (this) {
        NEWEST -> videos.sortedByDescending { it.addedAtMs }
        NAME -> videos.sortedWith(compareBy(NaturalOrder) { it.title })
        LONGEST -> videos.sortedByDescending { it.durationMs }
        BIGGEST -> videos.sortedByDescending { it.sizeBytes }
    }
}

/** What can be done with a video, handed down to its menu. */
internal class VideoActions(
    val open: (queue: List<VideoItem>, video: VideoItem, from: Rect?) -> Unit,
    val addToList: (VideoItem) -> Unit,
    val moveToVault: (VideoItem) -> Unit,
    val share: (VideoItem) -> Unit,
    val delete: (VideoItem) -> Unit,
    val removeFromList: ((VideoItem) -> Unit)? = null,
)

/** The queue of a long video: its folder, in the order of its names, so the next one follows. */
private fun folderQueue(library: VideoLibraryUiState, video: VideoItem): List<VideoItem> =
    library.folders.firstOrNull { it.id == video.folderId }?.videos.orEmpty()
        .sortedWith(compareBy(NaturalOrder) { it.title })
        .ifEmpty { listOf(video) }

/** The video grows out of its thumbnail. */
internal fun openVideo(context: Context, view: android.view.View, intent: Intent, from: Rect?) {
    val options = from?.let {
        ActivityOptions.makeScaleUpAnimation(
            view, it.left.toInt(), it.top.toInt(), it.width.toInt(), it.height.toInt()
        ).toBundle()
    }
    context.startActivity(intent, options)
}

@Composable
internal fun rememberVideoActions(library: VideoLibraryUiState?, onChanged: () -> Unit): VideoActions {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var videoForList by remember { mutableStateOf<VideoItem?>(null) }
    var videoForVault by remember { mutableStateOf<VideoItem?>(null) }
    var isMoving by remember { mutableStateOf(false) }
    /** The copy already in the vault while the system asks about deleting its original. */
    var pendingCopy by remember { mutableStateOf<java.io.File?>(null) }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val copy = pendingCopy
        pendingCopy = null
        if (copy != null) {
            if (result.resultCode == Activity.RESULT_OK) {
                Toast.makeText(context, R.string.vault_moved_in, Toast.LENGTH_SHORT).show()
            } else {
                // The original stays, so the copy would only be a second one.
                copy.delete()
                Toast.makeText(context, R.string.vault_move_cancelled, Toast.LENGTH_LONG).show()
            }
        }
        onChanged()
    }
    fun requestDeletion(video: VideoItem) {
        val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(video.uri))
        deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }

    videoForList?.let { video -> AddToListDialog(video, onDismiss = { videoForList = null }) }
    videoForVault?.let { video ->
        AlertDialog(
            onDismissRequest = { if (!isMoving) videoForVault = null },
            title = { Text(stringResource(R.string.vault_move_title)) },
            text = {
                if (isMoving) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.vault_moving))
                    }
                } else {
                    Text(stringResource(R.string.vault_move_message))
                }
            },
            confirmButton = {
                TextButton(enabled = !isMoving, onClick = {
                    isMoving = true
                    scope.launch {
                        try {
                            pendingCopy = VideoVault(context).copyIn(video.uri)
                            requestDeletion(video)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: VideoVault.NoSpaceException) {
                            Toast.makeText(context, R.string.vault_no_space, Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Timber.e(e, "Could not move a video to the vault")
                            Toast.makeText(context, R.string.vault_failed, Toast.LENGTH_LONG).show()
                        } finally {
                            isMoving = false
                            videoForVault = null
                        }
                    }
                }) { Text(stringResource(R.string.vault_move_confirm)) }
            },
            dismissButton = {
                TextButton(enabled = !isMoving, onClick = { videoForVault = null }) {
                    Text(stringResource(R.string.pista_cancel))
                }
            },
        )
    }

    return VideoActions(
        open = { queue, video, from ->
            val shown = if (video.isShort || library == null) queue else folderQueue(library, video).takeIf { queue.size < 2 } ?: queue
            openVideo(context, view, VideoPlayerActivity.createIntent(context, shown, video), from)
        },
        addToList = { videoForList = it },
        moveToVault = {
            if (VaultLock.canOpen(context)) {
                videoForVault = it
            } else {
                Toast.makeText(context, R.string.vault_needs_lock, Toast.LENGTH_LONG).show()
            }
        },
        share = { video ->
            val intent = Intent(Intent.ACTION_SEND)
                .setType("video/*")
                .putExtra(Intent.EXTRA_STREAM, video.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, null))
        },
        delete = ::requestDeletion,
    )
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
    var tab by rememberSaveable { mutableStateOf(VideoTab.ALL) }
    var sort by rememberSaveable { mutableStateOf(VideoSort.NEWEST) }
    var folderId by rememberSaveable { mutableStateOf<Long?>(null) }
    var listId by rememberSaveable { mutableStateOf<String?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }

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

    val actions = rememberVideoActions(uiState, viewModel::refresh)
    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPadding = paddingValues.calculateBottomPadding() + MiniPlayerHeight + 24.dp
    val contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = bottomPadding)

    BackHandler(showHistory || folderId != null || listId != null) {
        showHistory = false
        folderId = null
        listId = null
    }

    Column(Modifier.fillMaxSize().padding(top = topPadding + 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (showHistory) R.string.videos_history else R.string.tab_videos),
                fontFamily = PistaTitleFont,
                fontSize = 30.sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (access != VideoAccess.NONE) {
                IconButton(onClick = { showHistory = !showHistory }) {
                    Icon(
                        painterResource(R.drawable.pista_history),
                        stringResource(R.string.videos_history),
                        tint = if (showHistory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    )
                }
                SortButton(sort) { sort = it }
            }
        }

        if (access == VideoAccess.NONE) {
            VideoMessage(
                icon = R.drawable.ic_videos_24,
                title = null,
                text = stringResource(R.string.videos_permission_message),
                modifier = Modifier.padding(bottom = bottomPadding),
            ) {
                Button(onClick = { permissionLauncher.launch(videoPermissions()) }) {
                    Text(stringResource(R.string.videos_permission_allow))
                }
                if (wasDenied) {
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    }) { Text(stringResource(R.string.videos_permission_settings)) }
                }
            }
            return@Column
        }
        val library = uiState
        if (library == null) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        if (showHistory) {
            HistoryList(library, actions, contentPadding, onClear = viewModel::clearHistory)
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VideoTab.entries.forEach { item ->
                PistaChip(stringResource(item.label), isSelected = item == tab) {
                    tab = item
                    folderId = null
                    listId = null
                }
            }
        }
        if (access == VideoAccess.PARTIAL) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.videos_partial_access),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { permissionLauncher.launch(videoPermissions()) }) {
                    Text(stringResource(R.string.videos_partial_access_change))
                }
            }
        }

        when (tab) {
            VideoTab.ALL -> AllVideos(library, sort, actions, contentPadding, onSeeShorts = { tab = VideoTab.SHORTS })
            VideoTab.FOLDERS -> {
                val folder = library.folders.firstOrNull { it.id == folderId }
                if (folder == null) {
                    FolderList(library.folders, contentPadding) { folderId = it.id }
                } else {
                    val videos = remember(folder, sort) { sort.apply(folder.videos) }
                    VideoRows(folder.name, videos, videos.sortedWith(compareBy(NaturalOrder) { it.title }), actions, contentPadding) {
                        folderId = null
                    }
                }
            }
            VideoTab.SHORTS -> {
                val shorts = remember(library, sort) { sort.apply(library.videos.filter { it.isShort }) }
                ShortsGrid(shorts, actions, contentPadding)
            }
            VideoTab.LISTS -> ListsTab(library, listId, { listId = it }, actions, contentPadding)
        }
    }
}

@Composable
private fun SortButton(current: VideoSort, onPick: (VideoSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.pista_sort), stringResource(R.string.videos_sort), tint = MaterialTheme.colorScheme.onBackground)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            VideoSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(sort.label),
                            color = if (sort == current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        )
                    },
                    onClick = {
                        onPick(sort)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun AllVideos(
    library: VideoLibraryUiState,
    sort: VideoSort,
    actions: VideoActions,
    contentPadding: PaddingValues,
    onSeeShorts: () -> Unit,
) {
    val context = LocalContext.current
    val shorts = remember(library) { library.videos.filter { it.isShort } }
    val sections = remember(library, sort) {
        val videos = sort.apply(library.videos.filterNot { it.isShort })
        if (sort == VideoSort.NEWEST) {
            videos.groupBy { dayLabel(context, it.addedAtMs) }.toList()
        } else {
            listOf("" to videos)
        }
    }
    val unfinished = remember(library) {
        library.videos.filter { !it.isShort && it.resumePositionMs > 0L }.maxByOrNull { it.openedAtMs }
    }
    if (library.videos.isEmpty()) {
        VideoMessage(R.drawable.ic_videos_24, stringResource(R.string.videos_empty), stringResource(R.string.videos_empty_hint))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (unfinished != null) {
            item(key = "continue") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(stringResource(R.string.videos_continue))
                    ContinueCard(unfinished) { from -> actions.open(listOf(unfinished), unfinished, from) }
                }
            }
        }
        if (shorts.isNotEmpty()) {
            item(key = "shorts") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.videos_shorts), Modifier.weight(1f))
                        TextButton(onClick = onSeeShorts) { Text(stringResource(R.string.videos_see_all)) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(shorts.take(20), key = { _, video -> video.id }) { index, video ->
                            ShortCard(video, index, Modifier.size(104.dp, 144.dp), actions) { from -> actions.open(shorts, video, from) }
                        }
                    }
                }
            }
        }
        sections.forEach { (label, videos) ->
            if (label.isNotEmpty() && videos.isNotEmpty()) item(key = "day_$label") { SectionTitle(label) }
            items(videos, key = { it.id }) { video ->
                VideoRow(video, actions) { from -> actions.open(listOf(video), video, from) }
            }
        }
    }
}

/** The whole day a file arrived, such as "Hoy, 26 de diciembre de 2026". */
private fun dayLabel(context: Context, timeMs: Long): String {
    val date = DateUtils.formatDateTime(context, timeMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
    return when {
        DateUtils.isToday(timeMs) -> context.getString(R.string.videos_today) + ", " + date
        DateUtils.isToday(timeMs + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.videos_yesterday) + ", " + date
        else -> date
    }
}

/** The day and time a file arrived, short enough for its row. */
private fun arrivalLabel(context: Context, timeMs: Long): String = DateUtils.formatDateTime(
    context,
    timeMs,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
)

/** Calls [onClick] with the place of the thumbnail, from which the player grows. */
@Composable
private fun Modifier.opens(bounds: androidx.compose.runtime.MutableState<Rect?>): Modifier =
    onGloballyPositioned { bounds.value = it.boundsInWindow() }

@Composable
private fun ContinueCard(video: VideoItem, onClick: (Rect?) -> Unit) {
    val bounds = remember { mutableStateOf<Rect?>(null) }
    val minutes = ((video.durationMs - video.resumePositionMs) / 60_000L).toInt().coerceAtLeast(1)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick(bounds.value) }
    ) {
        Row(Modifier.height(92.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            VideoThumbnail(video.uri, Modifier.width(130.dp).height(92.dp).opens(bounds))
            Column(Modifier.weight(1f)) {
                Text(video.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                Text(
                    stringResource(R.string.videos_minutes_left, minutes),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                Modifier.padding(end = 14.dp).size(46.dp).clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.primary),
                Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.pista_play), stringResource(R.string.video_play), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        WatchedLine(video, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun WatchedLine(video: VideoItem, modifier: Modifier) {
    if (video.resumePositionMs <= 0L || video.durationMs <= 0L) return
    Box(
        modifier
            .fillMaxWidth((video.resumePositionMs.toFloat() / video.durationMs).coerceIn(0f, 1f))
            .height(4.dp)
            .background(MaterialTheme.colorScheme.primary)
    )
}

@Composable
private fun DurationTag(durationMs: Long, modifier: Modifier) {
    Text(
        formatVideoDuration(durationMs),
        modifier = modifier
            .background(Color(0xE60E1016), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFFF3EFE6),
    )
}

@Composable
internal fun VideoRow(video: VideoItem, actions: VideoActions, onClick: (Rect?) -> Unit) {
    val context = LocalContext.current
    val bounds = remember { mutableStateOf<Rect?>(null) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onClick(bounds.value) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(146.dp, 82.dp).clip(RoundedCornerShape(10.dp)).opens(bounds)) {
            VideoThumbnail(video.uri, Modifier.fillMaxSize())
            DurationTag(video.durationMs, Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 8.dp))
            WatchedLine(video, Modifier.align(Alignment.BottomStart))
        }
        Column(Modifier.weight(1f)) {
            Text(
                video.title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                remember(video.addedAtMs) { arrivalLabel(context, video.addedAtMs) },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val size = Formatter.formatShortFileSize(context, video.sizeBytes)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (video.isNew(System.currentTimeMillis())) {
                    Text(stringResource(R.string.videos_new), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    if (video.isFinished) stringResource(R.string.videos_watched) + " · " + size else size,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        VideoMenu(video, actions)
    }
}

@Composable
private fun VideoMenu(video: VideoItem, actions: VideoActions, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, Modifier.size(44.dp)) {
            Icon(painterResource(R.drawable.pista_more), stringResource(R.string.videos_options, video.title), tint = tint)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            @Composable
            fun item(label: Int, action: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(label)) },
                onClick = {
                    expanded = false
                    action()
                },
            )
            item(R.string.videos_add_to_list) { actions.addToList(video) }
            actions.removeFromList?.let { remove -> item(R.string.videos_remove_from_list) { remove(video) } }
            item(R.string.vault_move_confirm) { actions.moveToVault(video) }
            item(R.string.videos_share) { actions.share(video) }
            item(R.string.videos_delete) { actions.delete(video) }
        }
    }
}

/** A manga panel: its lower edge slants, one way and the other in turns. */
private fun panelShape(index: Int) = GenericShape { size, _ ->
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height * if (index % 2 == 0) 0.92f else 1f)
    lineTo(0f, size.height * if (index % 2 == 0) 1f else 0.92f)
    close()
}

@Composable
private fun ShortCard(video: VideoItem, index: Int, modifier: Modifier, actions: VideoActions, onClick: (Rect?) -> Unit) {
    val bounds = remember { mutableStateOf<Rect?>(null) }
    val shape = remember(index % 2) { panelShape(index) }
    Box(modifier.clip(shape).opens(bounds).clickable(onClickLabel = video.title) { onClick(bounds.value) }) {
        VideoThumbnail(video.uri, Modifier.fillMaxSize())
        DurationTag(video.durationMs, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 18.dp))
        Box(Modifier.align(Alignment.TopEnd)) { VideoMenu(video, actions, tint = Color.White) }
    }
}

@Composable
private fun ShortsGrid(shorts: List<VideoItem>, actions: VideoActions, contentPadding: PaddingValues) {
    if (shorts.isEmpty()) {
        VideoMessage(R.drawable.ic_videos_24, stringResource(R.string.videos_no_shorts), stringResource(R.string.videos_no_shorts_hint))
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(shorts, key = { _, video -> video.id }) { index, video ->
            ShortCard(video, index, Modifier.fillMaxWidth().height(180.dp), actions) { from -> actions.open(shorts, video, from) }
        }
    }
}

@Composable
private fun GroupRow(cover: Uri?, title: String, count: Int, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(142.dp, 82.dp)) {
            Box(
                Modifier.fillMaxSize().padding(start = 12.dp, top = 8.dp, bottom = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp))
            )
            val shape = Modifier.fillMaxSize().padding(end = 8.dp).clip(RoundedCornerShape(10.dp))
            if (cover != null) VideoThumbnail(cover, shape) else Box(shape.background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
            Text(
                pluralStringResource(R.plurals.videos_count, count, count),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}

@Composable
private fun FolderList(folders: List<VideoFolder>, contentPadding: PaddingValues, onOpen: (VideoFolder) -> Unit) {
    if (folders.isEmpty()) {
        VideoMessage(R.drawable.ic_videos_24, stringResource(R.string.videos_empty), stringResource(R.string.videos_empty_hint))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(folders, key = { it.id }) { folder ->
            GroupRow(folder.videos.firstOrNull()?.uri, folder.name, folder.videos.size, onClick = { onOpen(folder) })
        }
    }
}

/** The videos of a folder or a list. Playback follows [queue]. */
@Composable
private fun VideoRows(
    title: String,
    videos: List<VideoItem>,
    queue: List<VideoItem>,
    actions: VideoActions,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.rounded_arrow_back_24), stringResource(R.string.video_back), tint = MaterialTheme.colorScheme.onBackground)
                }
                SectionTitle(title, Modifier.weight(1f))
            }
        }
        items(videos, key = { it.id }) { video ->
            VideoRow(video, actions) { from -> actions.open(queue, video, from) }
        }
        if (videos.isEmpty()) {
            item(key = "empty") {
                VideoMessage(R.drawable.pista_list_add, stringResource(R.string.videos_list_empty), stringResource(R.string.videos_list_empty_hint), Modifier.height(360.dp))
            }
        }
    }
}

@Composable
private fun ListsTab(
    library: VideoLibraryUiState,
    listId: String?,
    onOpen: (String?) -> Unit,
    actions: VideoActions,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val store = remember(context) { VideoLists.get(context) }
    val lists by store.lists.collectAsStateWithLifecycle()
    val byId = remember(library) { library.videos.associateBy { it.id } }
    var isNaming by remember { mutableStateOf(false) }
    var listToDelete by remember { mutableStateOf<VideoList?>(null) }

    if (isNaming) NameDialog(onDismiss = { isNaming = false }) { store.create(it) }
    listToDelete?.let { list ->
        AlertDialog(
            onDismissRequest = { listToDelete = null },
            title = { Text(stringResource(R.string.videos_delete_list_title, list.name)) },
            text = { Text(stringResource(R.string.videos_delete_list_message)) },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(list.id)
                    listToDelete = null
                }) { Text(stringResource(R.string.videos_delete_list)) }
            },
            dismissButton = { TextButton(onClick = { listToDelete = null }) { Text(stringResource(R.string.pista_cancel)) } },
        )
    }

    val opened = lists.firstOrNull { it.id == listId }
    if (opened != null) {
        val videos = opened.videoIds.mapNotNull(byId::get)
        val listActions = VideoActions(
            open = actions.open,
            addToList = actions.addToList,
            moveToVault = actions.moveToVault,
            share = actions.share,
            delete = actions.delete,
            removeFromList = { store.remove(opened.id, it.id) },
        )
        VideoRows(opened.name, videos, videos, listActions, contentPadding) { onOpen(null) }
        return
    }
    if (lists.isEmpty()) {
        VideoMessage(R.drawable.pista_list_add, stringResource(R.string.videos_no_lists), stringResource(R.string.videos_no_lists_hint)) {
            Button(onClick = { isNaming = true }) { Text(stringResource(R.string.videos_create_list)) }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "create") { Button(onClick = { isNaming = true }) { Text(stringResource(R.string.videos_create_list)) } }
        items(lists, key = { it.id }) { list ->
            val videos = list.videoIds.mapNotNull(byId::get)
            GroupRow(videos.firstOrNull()?.uri, list.name, videos.size, onClick = { onOpen(list.id) }) {
                IconButton(onClick = { listToDelete = list }) {
                    Icon(
                        painterResource(R.drawable.rounded_close_24),
                        stringResource(R.string.videos_delete_list_title, list.name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddToListDialog(video: VideoItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { VideoLists.get(context) }
    val lists by store.lists.collectAsStateWithLifecycle()
    var isNaming by remember { mutableStateOf(false) }
    if (isNaming || lists.isEmpty()) {
        NameDialog(onDismiss = onDismiss) { store.create(it, listOf(video.id)) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.videos_add_to_list)) },
        text = {
            LazyColumn {
                items(lists, key = { it.id }) { list ->
                    Text(
                        list.name,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                store.add(list.id, video.id)
                                Toast.makeText(context, context.getString(R.string.videos_added_to, list.name), Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                            .padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { isNaming = true }) { Text(stringResource(R.string.videos_create_list)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.pista_cancel)) } },
    )
}

@Composable
private fun NameDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.videos_create_list)) },
        text = {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.videos_list_name)) }, singleLine = true)
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onCreate(name)
                onDismiss()
            }) { Text(stringResource(R.string.videos_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.pista_cancel)) } },
    )
}

@Composable
private fun HistoryList(library: VideoLibraryUiState, actions: VideoActions, contentPadding: PaddingValues, onClear: () -> Unit) {
    val opened = remember(library) { library.videos.filter { it.openedAtMs > 0L }.sortedByDescending { it.openedAtMs } }
    if (opened.isEmpty()) {
        VideoMessage(R.drawable.pista_history, stringResource(R.string.videos_no_history), stringResource(R.string.videos_no_history_hint))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "clear") { TextButton(onClick = onClear) { Text(stringResource(R.string.videos_clear_history)) } }
        items(opened, key = { it.id }) { video ->
            VideoRow(video, actions) { from -> actions.open(listOf(video), video, from) }
        }
    }
}

@Composable
internal fun VideoMessage(
    icon: Int,
    title: String?,
    text: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, Modifier.size(72.dp), MaterialTheme.colorScheme.primary)
        if (title != null) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
        }
        Text(
            text,
            fontSize = 15.sp,
            color = if (title == null) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        actions()
    }
}

/** The videos whose name matches a search, above the music results. */
@Composable
fun VideoSearchResults(query: String, viewModel: VideoLibraryViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel) {
        if (context.videoAccess() != VideoAccess.NONE) viewModel.refresh()
        onPauseOrDispose { }
    }
    val library = viewModel.uiState.collectAsStateWithLifecycle().value ?: return
    val actions = rememberVideoActions(library, viewModel::refresh)
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return
    val found = remember(library, words) {
        library.videos.filter { video -> words.all { video.title.lowercase().contains(it) } }.take(30)
    }
    if (found.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.tab_videos), Modifier.padding(horizontal = 24.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(found, key = { it.id }) { video ->
                val bounds = remember { mutableStateOf<Rect?>(null) }
                Column(
                    Modifier.width(150.dp).clip(RoundedCornerShape(10.dp)).clickable { actions.open(listOf(video), video, bounds.value) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.size(150.dp, 84.dp).clip(RoundedCornerShape(10.dp)).opens(bounds)) {
                        VideoThumbnail(video.uri, Modifier.fillMaxSize())
                        DurationTag(video.durationMs, Modifier.align(Alignment.BottomEnd).padding(6.dp))
                    }
                    Text(video.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                }
            }
        }
    }
}
