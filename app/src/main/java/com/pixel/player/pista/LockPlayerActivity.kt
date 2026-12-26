package com.pixel.player.pista

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import com.pixel.player.R
import com.pixel.player.data.service.MusicService
import java.util.Date
import kotlinx.coroutines.delay

/** The song that plays, full screen over the phone's lock screen. Off unless chosen in the settings. */
@OptIn(UnstableApi::class)
class LockPlayerActivity : ComponentActivity() {
    private lateinit var controllerFuture: ListenableFuture<MediaController>
    private var controller by mutableStateOf<MediaController?>(null)

    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        ContextCompat.registerReceiver(
            this, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_EXPORTED
        )
        controllerFuture = MediaController.Builder(this, SessionToken(this, ComponentName(this, MusicService::class.java))).buildAsync()
        controllerFuture.addListener({
            controller = runCatching { controllerFuture.get() }.getOrNull()
            if (controller == null) finish()
        }, mainExecutor)
        setContent {
            val settings = remember { PistaSettings.get(this) }
            PistaTheme(settings) {
                val controls by settings.controls.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    controller?.let { LockPlayer(it, controls.showCover, ::unlock) }
                }
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(unlocked)
        MediaController.releaseFuture(controllerFuture)
        super.onDestroy()
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) {
            keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finish()
            })
        } else {
            finish()
        }
    }

    companion object {
        /** Opens it when the screen goes off with music on, if the person wants that and allowed it. */
        fun openIfWanted(context: Context, isPlaying: Boolean) {
            if (!isPlaying || !PistaSettings.get(context).controls.value.fullScreenOnLock) return
            if (!Settings.canDrawOverlays(context)) return
            runCatching {
                context.startActivity(
                    Intent(context, LockPlayerActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            }
        }
    }
}

@Composable
private fun LockPlayer(controller: MediaController, showCover: Boolean, onUnlock: () -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var artwork by remember { mutableStateOf<Uri?>(null) }
    var isPlaying by remember { mutableStateOf(controller.isPlaying) }
    var progress by remember { mutableFloatStateOf(0f) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(controller) {
        fun read() {
            title = controller.mediaMetadata.title?.toString().orEmpty()
            artist = controller.mediaMetadata.artist?.toString().orEmpty()
            artwork = controller.mediaMetadata.artworkUri
            isPlaying = controller.isPlaying
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = read()
        }
        read()
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }
    LaunchedEffect(controller, isPlaying) {
        while (true) {
            now = System.currentTimeMillis()
            val duration = controller.duration
            progress = if (duration == C.TIME_UNSET || duration <= 0L) 0f else controller.currentPosition.toFloat() / duration
            delay(1_000)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var travelled = 0f
                detectVerticalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragEnd = { if (travelled < -size.height / 8f) onUnlock() },
                ) { _, amount -> travelled += amount }
            }
            .systemBarsPadding()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val date = Date(now)
        Text(
            DateFormat.getTimeFormat(context).format(date),
            fontSize = 60.sp,
            lineHeight = 64.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(DateFormat.getLongDateFormat(context).format(date), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 24.dp), Alignment.Center) {
            Box(
                Modifier.widthIn(max = 360.dp).aspectRatio(1f).clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.rounded_music_note_24), null, Modifier.size(80.dp), MaterialTheme.colorScheme.primary)
                if (showCover) AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        Text(artist, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().padding(vertical = 20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            LockButton(R.drawable.pista_previous, R.string.controls_previous) { controller.seekToPrevious() }
            val playLabel = stringResource(if (isPlaying) R.string.video_pause else R.string.video_play)
            Box(
                Modifier.size(80.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.primary)
                    .clickable(onClickLabel = playLabel) { if (controller.isPlaying) controller.pause() else controller.play() },
                Alignment.Center,
            ) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.pista_pause else R.drawable.pista_play),
                    playLabel, Modifier.size(40.dp), MaterialTheme.colorScheme.onPrimary,
                )
            }
            LockButton(R.drawable.pista_next, R.string.controls_next) { controller.seekToNext() }
        }
        Spacer(Modifier.size(28.dp))
        Text(
            stringResource(R.string.controls_unlock),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onUnlock).padding(12.dp),
        )
    }
}

@Composable
private fun LockButton(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(64.dp)) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(36.dp), MaterialTheme.colorScheme.onBackground)
    }
}
