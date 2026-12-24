package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.Song
import com.pixel.player.utils.LyricsFileFormat
import com.pixel.player.utils.LyricsUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Asks how to save [lyrics] next to [song], and once more before an existing `.lrc` file is
 * replaced: it may hold lyrics or word times the app is not showing.
 */
@Composable
internal fun SaveLyricsDialog(
    song: Song,
    lyrics: Lyrics,
    onSave: (LyricsFileFormat) -> Unit,
    onDismiss: () -> Unit
) {
    val lyricsFile = remember(song.path) { LyricsUtils.lyricsFileFor(song.path) }
    val scope = rememberCoroutineScope()
    var replacingWith by remember { mutableStateOf<LyricsFileFormat?>(null) }

    fun choose(format: LyricsFileFormat) {
        scope.launch {
            if (withContext(Dispatchers.IO) { lyricsFile.exists() }) replacingWith = format else onSave(format)
        }
    }

    val confirmedFormat = replacingWith
    if (confirmedFormat != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.save_lyrics_replace_title)) },
            text = { Text(stringResource(R.string.save_lyrics_replace_message, lyricsFile.name)) },
            confirmButton = {
                TextButton(onClick = { onSave(confirmedFormat) }) {
                    Text(stringResource(R.string.save_lyrics_replace_confirm))
                }
            },
            dismissButton = { CancelButton(onDismiss) }
        )
        return
    }

    val hasWordTimings = remember(lyrics) { LyricsUtils.hasWordTimings(lyrics) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_lyrics_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.save_lyrics_dialog_message))
                Spacer(modifier = Modifier.height(8.dp))
                if (hasWordTimings) {
                    FilledTonalButton(
                        onClick = { choose(LyricsFileFormat.WORD_SYNCED) },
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
                        onClick = { choose(LyricsFileFormat.LINE_SYNCED) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.save_synced_lyrics))
                    }
                }
                OutlinedButton(
                    onClick = { choose(LyricsFileFormat.PLAIN) },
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

@Composable
private fun CancelButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
