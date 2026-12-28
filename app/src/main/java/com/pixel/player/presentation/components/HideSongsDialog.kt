package com.pixel.player.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R

/** Asks before [songCount] songs are hidden from the library, and says where to bring them back. */
@Composable
internal fun HideSongsDialog(songCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null) },
        title = { Text(pluralStringResource(R.plurals.hide_songs_dialog_title, songCount, songCount)) },
        text = { Text(stringResource(R.string.hide_songs_dialog_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.hide_songs_dialog_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
