package com.pixel.player.presentation.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.AutoPlaySource
import com.pixel.player.presentation.components.rememberAppMultiplePermissionsState
import com.pixel.player.presentation.settings.search.highlightItemKey
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.SettingsUiState
import com.pixel.player.presentation.viewmodel.SettingsViewModel

private val bluetoothAutoPlayPermissions =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        emptyList()
    }

/**
 * Bluetooth auto play rows of the Headphones section: the switch, which asks for
 * BLUETOOTH_CONNECT on Android 12+ (the app cannot see connections without it), and what to
 * play once it is on. Without the permission it shows as off whatever the preference says, for
 * example after restoring a backup: nothing would play, and a tap asks for it again.
 */
@Composable
internal fun BluetoothAutoPlaySettingItems(
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    highlightKey: String?,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Closing the dialog without an answer looks the same as Android not showing it any more, so
    // only the second such result in a row opens the system settings.
    var mayBeBlocked by rememberSaveable { mutableStateOf(false) }
    val permissionMessage = stringResource(R.string.setcat_bluetooth_autoplay_permission_required)
    val permissionState = rememberAppMultiplePermissionsState(bluetoothAutoPlayPermissions) { grants ->
        val granted = grants.values.singleOrNull()
        if (granted == true) {
            settingsViewModel.setBluetoothAutoPlay(true)
        } else {
            Toast.makeText(context, permissionMessage, Toast.LENGTH_LONG).show()
            val looksBlocked = needsSystemSettings(
                granted,
                canAskAgain = activity != null &&
                    bluetoothAutoPlayPermissions.any(activity::shouldShowRequestPermissionRationale)
            )
            if (looksBlocked && mayBeBlocked) {
                activity?.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                )
            }
            mayBeBlocked = looksBlocked
        }
    }
    val isOn = uiState.bluetoothAutoPlay && permissionState.allPermissionsGranted
    SwitchSettingItem(
        title = stringResource(R.string.setcat_bluetooth_autoplay_title),
        subtitle = stringResource(R.string.setcat_bluetooth_autoplay_subtitle),
        checked = isOn,
        onCheckedChange = { enabled ->
            if (enabled && !permissionState.allPermissionsGranted) {
                permissionState.launchMultiplePermissionRequest()
            } else {
                settingsViewModel.setBluetoothAutoPlay(enabled)
            }
        },
        leadingIcon = {
            Icon(painterResource(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary)
        },
        // Without the permission the source is hidden although the preference is on.
        modifier = Modifier.settingHighlight(
            highlightItemKey(
                itemKey = "item_playback_bluetooth_autoplay",
                dependentKey = "item_playback_bluetooth_autoplay_source",
                isDependentHidden = !isOn,
                highlightKey = highlightKey
            ),
            highlightKey
        )
    )
    AnimatedVisibility(visible = isOn) {
        AutoPlaySourceSelector(
            label = stringResource(R.string.setcat_bluetooth_autoplay_source_title),
            description = stringResource(R.string.setcat_bluetooth_autoplay_source_description),
            selected = uiState.bluetoothAutoPlaySource,
            onSelected = settingsViewModel::setBluetoothAutoPlaySource,
            settingsViewModel = settingsViewModel,
            modifier = Modifier.settingHighlight("item_playback_bluetooth_autoplay_source", highlightKey)
        )
    }
}

/** What the Play music Quick Settings tile starts. */
@Composable
internal fun PlayMusicTileSettingItem(
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    highlightKey: String?,
) {
    AutoPlaySourceSelector(
        label = stringResource(R.string.setcat_qs_tile_source_title),
        description = stringResource(R.string.setcat_qs_tile_hint),
        selected = uiState.qsTilePlaySource,
        onSelected = settingsViewModel::setQsTilePlaySource,
        settingsViewModel = settingsViewModel,
        modifier = Modifier.settingHighlight("item_playback_qs_tile_source", highlightKey)
    )
}

@Composable
private fun AutoPlaySourceSelector(
    label: String,
    description: String,
    selected: AutoPlaySource,
    onSelected: (AutoPlaySource) -> Unit,
    settingsViewModel: SettingsViewModel,
    modifier: Modifier,
) {
    val playlists by settingsViewModel.autoPlayPlaylistOptions.collectAsStateWithLifecycle()
    val options = linkedMapOf(
        AutoPlaySource.LastQueue.storageKey to stringResource(R.string.setcat_bluetooth_autoplay_source_last),
        AutoPlaySource.ShuffleAll.storageKey to stringResource(R.string.setcat_bluetooth_autoplay_source_shuffle),
    )
    playlists.forEach { playlist -> options[AutoPlaySource.Playlist(playlist.id).storageKey] = playlist.name }
    // A deleted playlist stays selected, and says that the saved queue plays instead.
    val missingLabel = stringResource(R.string.setcat_bluetooth_autoplay_source_missing)
    if (selected.storageKey !in options) options[selected.storageKey] = missingLabel
    ThemeSelectorItem(
        label = label,
        description = description,
        options = options,
        selectedKey = selected.storageKey,
        onSelectionChanged = { key -> onSelected(AutoPlaySource.fromStorageKey(key)) },
        leadingIcon = {
            Icon(painterResource(R.drawable.rounded_playlist_play_24), null, tint = MaterialTheme.colorScheme.secondary)
        },
        modifier = modifier
    )
}
