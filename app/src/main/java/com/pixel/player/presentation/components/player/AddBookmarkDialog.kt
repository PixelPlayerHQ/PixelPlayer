package com.pixel.player.presentation.components.player

import android.os.Parcelable
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.screens.formatBookmarkTime
import kotlinx.parcelize.Parcelize

private val BookmarkTitleWhitespaceRegex = Regex("\\s+")

/**
 * The moment the user asked to bookmark. The next song can start while the dialog is open, so
 * everything the bookmark needs is taken when it opens.
 */
@Parcelize
data class BookmarkDraft(
    val songId: String,
    val songTitle: String,
    val artistName: String,
    val albumArtUri: String?,
    val timestampMs: Long,
    val lyricLine: String?
) : Parcelable {
    companion object {
        fun of(song: Song, timestampMs: Long, lyricLine: String?) = BookmarkDraft(
            songId = song.id,
            songTitle = song.title,
            artistName = song.displayArtist,
            albumArtUri = song.albumArtUriString,
            timestampMs = timestampMs,
            lyricLine = lyricLine
        )
    }
}

@Composable
fun AddBookmarkDialog(
    draft: BookmarkDraft,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val formattedTime = remember(draft) { formatBookmarkTime(draft.timestampMs) }
    val defaultTitle = stringResource(R.string.add_bookmark_default_name, formattedTime)
    val availableLyricTitle = draft.lyricLine
    // Selected, so that typing replaces the suggested name.
    var customTitle by rememberSaveable(draft, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(defaultTitle, TextRange(0, defaultTitle.length)))
    }
    var useLyricTitle by rememberSaveable(draft) { mutableStateOf(false) }
    val resolvedTitle = if (useLyricTitle && availableLyricTitle != null) {
        availableLyricTitle
    } else {
        customTitle.text.trim()
    }
    val save = { if (resolvedTitle.isNotBlank()) onSave(resolvedTitle) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(useLyricTitle) {
        if (!useLyricTitle) {
            focusRequester.requestFocus()
        }
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        // Lets the dialog see the keyboard and shrink to the space above it.
        properties = DialogProperties(decorFitsSystemWindows = false),
        icon = {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                tonalElevation = 2.dp
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(12.dp)
                        .size(24.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.add_bookmark_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column {
                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = draft.songTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = stringResource(R.string.add_bookmark_saved_point),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f)
                            )
                        }
                    }
                }

                if (availableLyricTitle != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { useLyricTitle = !useLyricTitle },
                        shape = RoundedCornerShape(24.dp),
                        color = if (useLyricTitle) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.add_bookmark_use_lyric_line),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (useLyricTitle) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = availableLyricTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (useLyricTitle) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Switch(
                                checked = useLyricTitle,
                                onCheckedChange = { useLyricTitle = it }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = if (useLyricTitle && availableLyricTitle != null) {
                        TextFieldValue(availableLyricTitle)
                    } else {
                        customTitle
                    },
                    onValueChange = { customTitle = it },
                    enabled = !useLyricTitle,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null
                        )
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        disabledBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        disabledTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = save,
                enabled = resolvedTitle.isNotBlank(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}

internal fun resolveLyricBookmarkTitle(
    lyrics: Lyrics?,
    timestampMs: Long,
    lyricsSyncOffsetMs: Int
): String? {
    val syncedLines = lyrics?.synced.orEmpty()
    if (syncedLines.isEmpty()) return null

    val adjustedPositionMs = (timestampMs + lyricsSyncOffsetMs.toLong()).coerceAtLeast(0L)
    return syncedLines
        .lastOrNull { it.time.toLong() <= adjustedPositionMs }
        ?.line
        ?.trim()
        ?.replace(BookmarkTitleWhitespaceRegex, " ")
        ?.takeIf { it.isNotBlank() }
}
