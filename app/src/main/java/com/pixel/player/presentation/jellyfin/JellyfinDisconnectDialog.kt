package com.pixel.player.presentation.jellyfin

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.presentation.components.AppAlertDialog

/** Says what disconnecting the Jellyfin account deletes from the phone before it does. */
@Composable
fun JellyfinDisconnectDialog(onDisconnect: () -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.jellyfin_disconnect_title)) },
        text = { Text(stringResource(R.string.jellyfin_disconnect_body)) },
        confirmButton = {
            TextButton(onClick = onDisconnect) {
                Text(stringResource(R.string.dash_action_disconnect), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
