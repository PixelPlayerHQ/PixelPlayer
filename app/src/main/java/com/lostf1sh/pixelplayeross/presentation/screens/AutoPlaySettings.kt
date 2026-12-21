package com.lostf1sh.pixelplayeross.presentation.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.AutoPlaySource
import com.lostf1sh.pixelplayeross.presentation.settings.search.settingHighlight
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SettingsUiState
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SettingsViewModel

/**
 * Bluetooth auto play rows of the Headphones section: the switch, which asks for
 * BLUETOOTH_CONNECT on Android 12+ (the app cannot see connections without it), and what to
 * play once it is on.
 */
@Composable
internal fun BluetoothAutoPlaySettingItems(
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    highlightKey: String?,
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) settingsViewModel.setBluetoothAutoPlay(true)
    }
    SwitchSettingItem(
        title = stringResource(R.string.setcat_bluetooth_autoplay_title),
        subtitle = stringResource(R.string.setcat_bluetooth_autoplay_subtitle),
        checked = uiState.bluetoothAutoPlay,
        onCheckedChange = { enabled ->
            val needsPermission = enabled &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                settingsViewModel.setBluetoothAutoPlay(enabled)
            }
        },
        leadingIcon = {
            Icon(painterResource(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary)
        },
        modifier = Modifier.settingHighlight("item_playback_bluetooth_autoplay", highlightKey)
    )
    if (uiState.bluetoothAutoPlay) {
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
