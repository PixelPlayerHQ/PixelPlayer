package com.pixel.player.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuItemColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistRef
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.presentation.viewmodel.HomePinsViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel

/**
 * Pins [pin] to Home or takes it off again, as a row of a [SegmentedActionGroup]. The sheet stays
 * open and the row shows the new state.
 */
@Composable
internal fun HomePinActionItem(pin: HomePin) {
    HomePinToggle(pin) { labelRes, icon, enabled, onToggle ->
        SegmentedActionItem(
            label = stringResource(labelRes),
            icon = rememberVectorPainter(icon),
            onClick = onToggle,
            enabled = enabled
        )
    }
}

/** [HomePinActionItem] for an [ExpressiveDropdownMenu], which closes before the change is made. */
@Composable
internal fun HomePinDropdownMenuItem(
    pin: HomePin,
    onDismissRequest: () -> Unit,
    shape: Shape,
    colors: MenuItemColors
) {
    HomePinToggle(pin) { labelRes, icon, enabled, onToggle ->
        DropdownMenuItem(
            onClick = {
                onDismissRequest()
                onToggle()
            },
            text = { Text(stringResource(labelRes)) },
            shape = shape,
            leadingIcon = { Icon(icon, contentDescription = null) },
            enabled = enabled,
            colors = colors
        )
    }
}

/** Gives [content] what a menu entry for [pin] shows. It is disabled until the stored state is read. */
@Composable
private fun HomePinToggle(
    pin: HomePin,
    content: @Composable (labelRes: Int, icon: ImageVector, enabled: Boolean, onToggle: () -> Unit) -> Unit
) {
    val viewModel = hiltViewModel<HomePinsViewModel>()
    // The collected state outlives a change of its flow, so another pin starts over with null.
    key(pin, viewModel) {
        val isPinned by remember(pin, viewModel) { viewModel.isPinned(pin) }
            .collectAsStateWithLifecycle(initialValue = null)
        content(
            if (isPinned == true) R.string.home_unpin else R.string.home_pin,
            if (isPinned == true) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
            isPinned != null
        ) {
            isPinned?.let { viewModel.setPinned(pin, !it) }
        }
    }
}

/**
 * The pin of playlist [playlistId], or null while its id names nothing lasting: a folder played as
 * a playlist, or a playlist its server has yet to create, which gets another id then.
 */
internal fun homePinOfPlaylist(playlistId: String): HomePin.Playlist? {
    val isTransient = playlistId.startsWith(PlaylistViewModel.FOLDER_PLAYLIST_PREFIX) ||
        JellyfinPlaylistWriteBack.isPendingPlaylistId(playlistId) ||
        NavidromeAppPlaylistIds.parse(playlistId) is NavidromeAppPlaylistRef.Pending
    return if (isTransient) null else HomePin.Playlist(playlistId)
}
