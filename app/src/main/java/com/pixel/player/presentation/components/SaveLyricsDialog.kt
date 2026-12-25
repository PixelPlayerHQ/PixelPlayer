package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Lyrics
import com.pixel.player.utils.LyricsFileFormat
import com.pixel.player.utils.LyricsUtils

/** Asks in which format to save [lyrics] next to the song. */
@Composable
internal fun SaveLyricsDialog(
    lyrics: Lyrics,
    onSave: (LyricsFileFormat) -> Unit,
    onDismiss: () -> Unit
) {
    val hasWordTimings = remember(lyrics) { LyricsUtils.hasWordTimings(lyrics) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_lyrics_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.save_lyrics_dialog_message))
                Spacer(modifier = Modifier.height(8.dp))
                if (hasWordTimings) {
                    FilledTonalButton(
                        onClick = { onSave(LyricsFileFormat.WORD_SYNCED) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.save_word_synced_lyrics))
                    }
                    Text(
                        text = stringResource(R.string.save_word_synced_lyrics_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!lyrics.synced.isNullOrEmpty()) {
                    FilledTonalButton(
                        onClick = { onSave(LyricsFileFormat.LINE_SYNCED) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.save_synced_lyrics))
                    }
                }
                OutlinedButton(
                    onClick = { onSave(LyricsFileFormat.PLAIN) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.save_plain_lyrics))
                }
            }
        },
        confirmButton = {},
        dismissButton = { CancelButton(onDismiss) }
    )
}

/**
 * Asks before saved lyrics replace the existing file [fileName]: it may hold lyrics or word times
 * the app is not showing.
 */
@Composable
internal fun ReplaceLyricsFileDialog(
    fileName: String,
    onReplace: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_lyrics_replace_title)) },
        text = { Text(stringResource(R.string.save_lyrics_replace_message, fileName)) },
        confirmButton = {
            TextButton(onClick = onReplace) {
                Text(stringResource(R.string.save_lyrics_replace_confirm))
            }
        },
        dismissButton = { CancelButton(onDismiss) }
    )
}

@Composable
private fun CancelButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
