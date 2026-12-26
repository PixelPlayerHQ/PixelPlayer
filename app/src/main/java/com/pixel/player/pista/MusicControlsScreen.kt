package com.pixel.player.pista

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.SeekbarStyle
import com.pixel.player.presentation.components.player.seekbar.SeekbarStyleViewModel

private val ExtraButton.label: Int
    get() = when (this) {
        ExtraButton.FAVORITE -> R.string.controls_favorite
        ExtraButton.SHUFFLE -> R.string.controls_shuffle
        ExtraButton.REPEAT -> R.string.controls_repeat
        ExtraButton.CLOSE -> R.string.controls_close
    }

private val ExtraButton.icon: Int
    get() = when (this) {
        ExtraButton.FAVORITE -> R.drawable.rounded_favorite_24
        ExtraButton.SHUFFLE -> R.drawable.rounded_shuffle_24
        ExtraButton.REPEAT -> R.drawable.pista_repeat
        ExtraButton.CLOSE -> R.drawable.rounded_close_24
    }

/** Android's own media controls, on the lock screen and among the notifications. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicControlsScreen(onBack: () -> Unit, seekbarViewModel: SeekbarStyleViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val settings = remember(context) { PistaSettings.get(context) }
    val controls by settings.controls.collectAsStateWithLifecycle()
    val seekbarStyle by seekbarViewModel.seekbarStyle.collectAsStateWithLifecycle()
    var canCoverLock by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        canCoverLock = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    fun askToCoverLock() = context.startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))
    )

    PistaPage(stringResource(R.string.controls_title), onBack) {
        Preview(controls)
        PistaHeading(stringResource(R.string.controls_extra))
        Text(stringResource(R.string.controls_extra_detail), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExtraButton.entries.forEach { button ->
                val isOn = button in controls.extraButtons
                PistaChip(stringResource(button.label), isOn) {
                    // A third one takes the place of the oldest.
                    val chosen = if (isOn) controls.extraButtons - button else (controls.extraButtons + button).takeLast(2)
                    settings.updateControls(controls.copy(extraButtons = chosen))
                }
            }
        }
        PistaSwitch(
            stringResource(R.string.controls_cover), stringResource(R.string.controls_cover_detail), controls.showCover,
        ) { settings.updateControls(controls.copy(showCover = it)) }
        PistaSwitch(
            stringResource(R.string.controls_full), stringResource(R.string.controls_full_detail), controls.fullScreenOnLock,
        ) {
            settings.updateControls(controls.copy(fullScreenOnLock = it))
            if (it && !canCoverLock) askToCoverLock()
        }
        if (controls.fullScreenOnLock && !canCoverLock) {
            Text(stringResource(R.string.controls_full_permission), color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp)
            Button(onClick = ::askToCoverLock) { Text(stringResource(R.string.controls_full_allow)) }
        }

        PistaHeading(stringResource(R.string.controls_seekbar))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                SeekbarStyle.WAVY to R.string.controls_wavy,
                SeekbarStyle.WAVEFORM to R.string.controls_bars,
                SeekbarStyle.FLAT to R.string.controls_flat,
            ).forEach { (style, label) ->
                PistaChip(stringResource(label), seekbarStyle == style) { seekbarViewModel.setSeekbarStyle(style) }
            }
        }
    }
}

@Composable
private fun Preview(controls: PistaControls) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(22.dp)).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (controls.showCover) {
            Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)), Alignment.Center) {
                Icon(painterResource(R.drawable.rounded_music_note_24), null, Modifier.size(32.dp), MaterialTheme.colorScheme.onPrimary)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.controls_sample), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val icons = listOf(R.drawable.pista_previous, R.drawable.pista_pause, R.drawable.pista_next) +
                    controls.extraButtons.map { it.icon }
                icons.forEach { Icon(painterResource(it), null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
}
