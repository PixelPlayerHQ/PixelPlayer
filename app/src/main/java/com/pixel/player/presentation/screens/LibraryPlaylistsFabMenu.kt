package com.pixel.player.presentation.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.pixel.player.R
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.navigation.PlayerSheetBackCoordinator

/**
 * Material 3 Expressive FAB menu for the Playlists tab. The "+" turns into "×" as it opens
 * (the toggle FAB's checked progress rotates it 45°), and back closes it before it can leave
 * the screen. Picking an item closes the menu first.
 */
@Composable
internal fun LibraryPlaylistsFabMenu(
    visible: Boolean,
    backCoordinator: PlayerSheetBackCoordinator,
    onNewPlaylist: () -> Unit,
    onSmartMix: () -> Unit,
    onImportM3u: () -> Unit,
    onImportList: () -> Unit,
    onExportAll: () -> Unit,
    canExport: Boolean,
    menuPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(visible) {
        if (!visible) expanded = false
    }
    PlayerSheetAwareBackHandler(coordinator = backCoordinator, enabled = expanded) { expanded = false }

    val colors = MaterialTheme.colorScheme
    val closedContainer = colors.primaryContainer
    val openContainer = colors.primary
    val closedContent = colors.onPrimaryContainer
    val openContent = colors.onPrimary
    val openLabel = stringResource(R.string.library_m3e_playlist_actions)
    val closeLabel = stringResource(R.string.library_m3e_close_playlist_actions)

    val pick: (() -> Unit) -> Unit = { action ->
        expanded = false
        action()
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Closes the open menu on a tap outside. Not dimmed: the top bar, mini player and
        // navigation lie outside this layer and would stay bright.
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = closeLabel,
                        onClick = { expanded = false }
                    )
            )
        }
        FloatingActionButtonMenu(
            expanded = expanded,
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(menuPadding),
            button = {
                ToggleFloatingActionButton(
                    checked = expanded,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                        expanded = it
                    },
                    containerColor = { progress -> lerp(closedContainer, openContainer, progress) },
                    modifier = Modifier
                        .semantics {
                            contentDescription = if (expanded) closeLabel else openLabel
                            stateDescription = if (expanded) closeLabel else openLabel
                        }
                        .animateFloatingActionButton(visible = visible || expanded, alignment = Alignment.BottomEnd)
                ) {
                    // A "+" turned by 45° is a "×": the icon morphs with the container.
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = lerp(closedContent, openContent, checkedProgress),
                        modifier = Modifier.graphicsLayer { rotationZ = 45f * checkedProgress }
                    )
                }
            }
        ) {
            FloatingActionButtonMenuItem(
                onClick = { pick(onNewPlaylist) },
                icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                text = { Text(stringResource(R.string.library_m3e_new_playlist)) }
            )
            FloatingActionButtonMenuItem(
                onClick = { pick(onSmartMix) },
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                text = { Text(stringResource(R.string.library_m3e_smart_mix)) }
            )
            FloatingActionButtonMenuItem(
                onClick = { pick(onImportM3u) },
                icon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                text = { Text(stringResource(R.string.library_m3e_import_m3u)) }
            )
            FloatingActionButtonMenuItem(
                onClick = { pick(onImportList) },
                icon = { Icon(painterResource(R.drawable.rounded_upload_file_24), contentDescription = null) },
                text = { Text(stringResource(R.string.import_list_creation_title)) }
            )
            if (canExport) {
                FloatingActionButtonMenuItem(
                    onClick = { pick(onExportAll) },
                    icon = { Icon(Icons.Rounded.FileUpload, contentDescription = null) },
                    text = { Text(stringResource(R.string.library_m3e_export_all)) }
                )
            }
        }
    }
}
