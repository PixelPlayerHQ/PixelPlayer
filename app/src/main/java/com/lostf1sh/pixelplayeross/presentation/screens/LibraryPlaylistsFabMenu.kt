package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lostf1sh.pixelplayeross.R

/**
 * Material 3 Expressive FAB menu for the Playlists tab. The "+" turns into "×" as it opens
 * (the toggle FAB's checked progress rotates it 45°), and back closes it before it can leave
 * the screen. Picking an item closes the menu first.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryPlaylistsFabMenu(
    visible: Boolean,
    onNewPlaylist: () -> Unit,
    onSmartMix: () -> Unit,
    onImportM3u: () -> Unit,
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
    BackHandler(enabled = expanded) { expanded = false }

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

    val scrimAlphaState = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "PlaylistsFabMenuScrim"
    )
    val showScrim by androidx.compose.runtime.remember(scrimAlphaState) {
        androidx.compose.runtime.derivedStateOf { scrimAlphaState.value > 0f }
    }
    val scrimColor = colors.scrim.copy(alpha = ScrimOpacity)
    Box(modifier = modifier.fillMaxSize()) {
        // Dims what the open menu covers and closes it on a tap outside, like other FAB menus.
        if (showScrim) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlphaState.value }
                    .background(scrimColor)
                    .then(
                        if (expanded) {
                            Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                onClickLabel = closeLabel,
                                onClick = { expanded = false }
                            )
                        } else {
                            Modifier
                        }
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

private const val ScrimOpacity = 0.32f
