package com.pixel.player.presentation.components.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SegmentedActionItem
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.viewmodel.AudioOutputDevice
import com.pixel.player.presentation.viewmodel.AudioOutputKind
import com.pixel.player.presentation.viewmodel.AudioOutputViewModel
import timber.log.Timber

/** Lets the user pick which connected output (speaker, wired, USB, Bluetooth) plays the app's audio. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioOutputBottomSheet(
    sheetState: SheetState,
    onDismiss: () -> Unit,
    viewModel: AudioOutputViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val outputs by viewModel.outputs.collectAsStateWithLifecycle()

    DisposableEffect(viewModel) {
        viewModel.setPickerActive(true)
        onDispose { viewModel.setPickerActive(false) }
    }

    PlayerSheetTheme {
        AppModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState
        ) {
            SheetTitle(stringResource(R.string.player_audio_output_title))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AudioOutputList(
                    outputs = outputs,
                    onSelectOutput = viewModel::selectOutput
                )

                MoreDevicesRow(onClick = { openSystemOutputSwitcher(context) })
            }
        }
    }
}

@Composable
private fun AudioOutputList(
    outputs: List<AudioOutputDevice>,
    onSelectOutput: (Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    SegmentedActionGroup {
        outputs.forEach { output ->
            val containerColor = animateColorAsState(
                targetValue = if (output.isActive) colors.secondaryContainer else colors.surfaceContainerHigh,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "audioOutputRowContainer"
            )
            val contentColor = if (output.isActive) colors.onSecondaryContainer else colors.onSurface
            val interactionSource = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressMorphClip(interactionSource)
                    .drawBehind { drawRect(containerColor.value) }
                    .selectable(
                        selected = output.isActive,
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        role = Role.RadioButton,
                        onClick = { onSelectOutput(output.id) }
                    )
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = output.kind.icon(),
                    contentDescription = null,
                    tint = if (output.isActive) colors.onSecondaryContainer else colors.onSurfaceVariant
                )
                Text(
                    text = output.name,
                    style = if (output.isActive) {
                        MaterialTheme.typography.bodyLargeEmphasized
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (output.isActive) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.presentation_batch_g_cd_selected),
                        tint = contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreDevicesRow(onClick: () -> Unit) {
    SegmentedActionGroup {
        SegmentedActionItem(
            label = stringResource(R.string.player_audio_output_more_devices),
            supportingText = stringResource(
                if (hasSystemOutputSwitcher()) {
                    R.string.player_audio_output_more_devices_subtitle
                } else {
                    R.string.player_audio_output_bluetooth_settings_subtitle
                }
            ),
            icon = rememberVectorPainter(Icons.Rounded.Devices),
            onClick = onClick,
            trailingContent = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
    }
}

/** Android 12 and 13 have an output switcher too, but no way for an app to open it. */
private fun hasSystemOutputSwitcher(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        Build.VERSION.SDK_INT == Build.VERSION_CODES.R

/** The system's output switcher, else Bluetooth settings to connect a paired device. */
private fun openSystemOutputSwitcher(context: Context) {
    val isShown = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)
        Build.VERSION.SDK_INT == Build.VERSION_CODES.R -> context.startSettings(
            Intent(ACTION_MEDIA_OUTPUT_PANEL).putExtra(EXTRA_PANEL_PACKAGE_NAME, context.packageName)
        )
        else -> false
    }
    if (!isShown) context.startSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
}

/** Returns whether there is an activity for [intent]. */
private fun Context.startSettings(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: ActivityNotFoundException) {
    Timber.w(e, "No activity to pick an audio output")
    false
}

/** The output panel of Android 11's Settings app, whose names are not in the SDK. */
private const val ACTION_MEDIA_OUTPUT_PANEL = "com.android.settings.panel.action.MEDIA_OUTPUT"
private const val EXTRA_PANEL_PACKAGE_NAME = "com.android.settings.panel.extra.PACKAGE_NAME"

internal fun AudioOutputKind.icon(): ImageVector = when (this) {
    AudioOutputKind.PhoneSpeaker -> Icons.Rounded.PhoneAndroid
    AudioOutputKind.Wired -> Icons.Rounded.Headphones
    AudioOutputKind.Usb -> Icons.Rounded.Usb
    AudioOutputKind.Bluetooth -> Icons.Rounded.Bluetooth
    AudioOutputKind.HearingAid -> Icons.Rounded.Hearing
    AudioOutputKind.Other -> Icons.Rounded.Speaker
}
