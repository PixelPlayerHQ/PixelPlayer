package com.pixel.player.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.text.format.Formatter
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.pista.PistaTitleFont
import com.pixel.player.presentation.components.MiniPlayerHeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The private videos, behind the phone's own lock. */
@Composable
fun VaultScreen(paddingValues: PaddingValues, onBack: () -> Unit, onAddVideos: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isOpen by VaultLock.isOpen.collectAsStateWithLifecycle()
    // No screenshots, and nothing to see among the recent apps.
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    fun unlock() {
        if (activity == null) return
        if (VaultLock.canOpen(context)) {
            VaultLock.open(activity)
        } else {
            Toast.makeText(context, R.string.vault_needs_lock, Toast.LENGTH_LONG).show()
        }
    }

    val bottomPadding = paddingValues.calculateBottomPadding() + MiniPlayerHeight + 24.dp
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.rounded_arrow_back_24), stringResource(R.string.video_back), tint = MaterialTheme.colorScheme.onBackground)
            }
            Text(
                stringResource(R.string.vault_title),
                fontFamily = PistaTitleFont,
                fontSize = 24.sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (isOpen) {
                IconButton(onClick = { VaultLock.close() }) {
                    Icon(painterResource(R.drawable.pista_lock), stringResource(R.string.vault_lock_now), tint = MaterialTheme.colorScheme.onBackground)
                }
            }
        }
        if (isOpen) {
            OpenVault(bottomPadding, onAddVideos)
        } else {
            VideoMessage(
                R.drawable.pista_lock,
                stringResource(R.string.vault_locked),
                stringResource(R.string.vault_locked_message),
                Modifier.padding(bottom = bottomPadding),
            ) { Button(onClick = ::unlock) { Text(stringResource(R.string.vault_unlock)) } }
        }
    }
}

@Composable
private fun OpenVault(bottomPadding: androidx.compose.ui.unit.Dp, onAddVideos: () -> Unit) {
    val context = LocalContext.current
    val vault = remember(context) { VideoVault(context) }
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf<List<VaultVideo>?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var toTakeOut by remember { mutableStateOf<List<VaultVideo>>(emptyList()) }
    var isMoving by remember { mutableStateOf(false) }
    LaunchedEffect(version) { videos = vault.videos() }

    if (toTakeOut.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { if (!isMoving) toTakeOut = emptyList() },
            title = { Text(stringResource(R.string.vault_take_out)) },
            text = {
                if (isMoving) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.vault_moving))
                    }
                } else {
                    Text(stringResource(R.string.vault_take_out_message))
                }
            },
            confirmButton = {
                TextButton(enabled = !isMoving, onClick = {
                    isMoving = true
                    scope.launch {
                        try {
                            toTakeOut.forEach { vault.moveOut(it) }
                            Toast.makeText(context, R.string.vault_moved_out, Toast.LENGTH_LONG).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.e(e, "Could not take a video out of the vault")
                            Toast.makeText(context, R.string.vault_failed, Toast.LENGTH_LONG).show()
                        } finally {
                            isMoving = false
                            toTakeOut = emptyList()
                            version++
                        }
                    }
                }) { Text(stringResource(R.string.vault_take_out)) }
            },
            dismissButton = {
                TextButton(enabled = !isMoving, onClick = { toTakeOut = emptyList() }) { Text(stringResource(R.string.pista_cancel)) }
            },
        )
    }

    val shown = videos
    if (shown == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(shown, key = { it.file.name }) { video ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    context.startActivity(VideoPlayerActivity.createVaultIntent(context, shown, video))
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                VideoThumbnail(video.uri, Modifier.size(130.dp, 76.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f)) {
                    Text(video.file.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "${formatVideoDuration(video.durationMs)} · ${Formatter.formatShortFileSize(context, video.sizeBytes)}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { toTakeOut = listOf(video) }) { Text(stringResource(R.string.vault_take_out_short)) }
            }
        }
        if (shown.isEmpty()) {
            item(key = "empty") {
                Text(stringResource(R.string.vault_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
            }
        }
        item(key = "add") { Button(onClick = onAddVideos, Modifier.fillMaxWidth()) { Text(stringResource(R.string.vault_add)) } }
        if (shown.isNotEmpty()) {
            item(key = "all_out") {
                OutlinedButton(onClick = { toTakeOut = shown }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.vault_take_all_out)) }
            }
        }
        item(key = "warning") {
            Text(
                stringResource(R.string.vault_uninstall_warning),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp))
                    .padding(16.dp),
            )
        }
    }
}
