package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pixel.player.ui.theme.RoundedSans
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun SavePresetDialog(
    isNameTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    val isTaken = name.isNotBlank() && isNameTaken(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.equalizer_save_custom_preset_title), fontFamily = RoundedSans)
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.equalizer_save_custom_preset_body),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { 
                        name = it
                        isError = false
                    },
                    label = { Text(stringResource(R.string.equalizer_preset_name_label)) },
                    singleLine = true,
                    isError = isError || isTaken,
                    modifier = Modifier.fillMaxWidth()
                )
                PresetNameError(isBlank = isError, isTaken = isTaken)
            }
        },
        confirmButton = {
            Button(
                enabled = !isTaken,
                onClick = {
                    if (name.isBlank()) {
                        isError = true
                    } else {
                        onSave(name.trim())
                        onDismiss()
                    }
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
fun RenamePresetDialog(
    currentName: String,
    isNameTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    var name by remember { mutableStateOf(currentName) }
    var isError by remember { mutableStateOf(false) }
    val isTaken = name.isNotBlank() && isNameTaken(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.equalizer_rename_preset_title), fontFamily = RoundedSans)
        },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        isError = false
                    },
                    label = { Text(stringResource(R.string.equalizer_preset_name_label)) },
                    singleLine = true,
                    isError = isError || isTaken,
                    modifier = Modifier.fillMaxWidth()
                )
                PresetNameError(isBlank = isError, isTaken = isTaken)
            }
        },
        confirmButton = {
            Button(
                enabled = !isTaken,
                onClick = {
                    if (name.isBlank()) {
                        isError = true
                    } else {
                        onRename(name.trim())
                        onDismiss()
                    }
                }
            ) {
                Text(stringResource(R.string.action_rename))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

/** Asks before deleting a saved preset, which takes its pin and playlist assignments with it. */
@Composable
fun DeletePresetDialog(
    name: String,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.eq_preset_delete_title, name), fontFamily = RoundedSans)
        },
        text = { Text(stringResource(R.string.eq_preset_delete_body)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDelete()
                    onDismiss()
                }
            ) {
                Text(
                    text = stringResource(R.string.presentation_batch_g_presets_cd_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
private fun PresetNameError(isBlank: Boolean, isTaken: Boolean) {
    val message = when {
        isBlank -> R.string.error_name_empty
        isTaken -> R.string.eq_preset_name_taken
        else -> return
    }
    Text(
        text = stringResource(message),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 4.dp)
    )
}
