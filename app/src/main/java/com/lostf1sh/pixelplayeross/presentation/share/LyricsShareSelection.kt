package com.lostf1sh.pixelplayeross.presentation.share

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.components.sanitizeLyricLineText

/** Most lines one lyrics card holds; more stops reading as a quote. */
internal const val MAX_SHARE_LYRIC_LINES = 6

@androidx.compose.runtime.Immutable
internal sealed interface LyricLineToggle {
    @androidx.compose.runtime.Immutable
    data class Updated(val selection: Set<Int>) : LyricLineToggle
    data object LimitReached : LyricLineToggle
    data object NotSelectable : LyricLineToggle
}

/** Adds or removes [index]; refuses empty lines and a selection beyond [max]. */
internal fun toggleLyricLine(
    selection: Set<Int>,
    index: Int,
    selectable: Boolean,
    max: Int = MAX_SHARE_LYRIC_LINES,
): LyricLineToggle = when {
    index in selection -> LyricLineToggle.Updated(selection - index)
    !selectable -> LyricLineToggle.NotSelectable
    selection.size >= max -> LyricLineToggle.LimitReached
    else -> LyricLineToggle.Updated(selection + index)
}

/** The printable text of line [index] in the synced or plain lyrics, or null for an empty line. */
internal fun Lyrics.shareLineText(index: Int, synced: Boolean): String? {
    val raw = if (synced) {
        synced(index)
    } else {
        // Plain lines carry their translation or romanization after a line break.
        plain?.getOrNull(index)?.substringBefore('\n')
    }
    return raw?.let(::sanitizeLyricLineText)?.let(ShareCardText::normalize)?.takeIf { it.isNotEmpty() }
}

private fun Lyrics.synced(index: Int): String? {
    val line = synced?.getOrNull(index) ?: return null
    // A line sung only as backing vocals prints those.
    return line.line.ifBlank { line.background?.text.orEmpty() }
}

/**
 * Line selection for a lyrics share card. Indices refer to whichever list (synced or plain) was
 * shown when selection started; callers key the state on both so a switch starts over.
 */
@Stable
class LyricsShareSelectionState internal constructor() {
    var isActive by mutableStateOf(false)
        private set
    var selected by mutableStateOf<Set<Int>>(emptySet())
        private set
    internal var editorContent by mutableStateOf<ShareCardContent?>(null)
        private set

    /** Enters selection mode, optionally with [initialIndex] (the line being sung) picked. */
    fun start(initialIndex: Int? = null) {
        selected = setOfNotNull(initialIndex)
        isActive = true
    }

    fun exit() {
        isActive = false
        selected = emptySet()
    }

    internal fun toggle(index: Int, selectable: Boolean): LyricLineToggle =
        toggleLyricLine(selected, index, selectable).also { result ->
            if (result is LyricLineToggle.Updated) selected = result.selection
        }

    /** Opens the editor for the selected lines, in lyric order. */
    fun openEditor(song: Song, lyrics: Lyrics, synced: Boolean) {
        val lines = ShareCardText.cardLines(selected.sorted().mapNotNull { lyrics.shareLineText(it, synced) })
        if (lines.isEmpty()) return
        editorContent = ShareCardContent.Lyrics(song.toShareCardSubject(), lines)
    }

    internal fun closeEditor() {
        editorContent = null
    }
}

@Composable
fun rememberLyricsShareSelectionState(vararg keys: Any?): LyricsShareSelectionState =
    remember(*keys) { LyricsShareSelectionState() }

/** Toggles line [index], with a haptic tick or a note when the card is full. */
@Composable
fun rememberLyricLineToggler(state: LyricsShareSelectionState): (index: Int, selectable: Boolean) -> Unit {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val limitMessage = pluralStringResource(R.plurals.lyrics_share_selection_limit, MAX_SHARE_LYRIC_LINES, MAX_SHARE_LYRIC_LINES)
    return remember(state, context, haptics, limitMessage) {
        { index, selectable ->
            when (state.toggle(index, selectable)) {
                is LyricLineToggle.Updated -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                LyricLineToggle.LimitReached -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                    Toast.makeText(context, limitMessage, Toast.LENGTH_SHORT).show()
                }
                LyricLineToggle.NotSelectable -> Unit
            }
        }
    }
}

/** The tonal rounded highlight behind a selected line. */
fun Modifier.lyricsShareHighlight(selected: Boolean, color: Color): Modifier =
    semantics { this.selected = selected }
        .then(if (selected) Modifier.background(color, LyricsShareHighlightShape) else Modifier)

private val LyricsShareHighlightShape = RoundedCornerShape(20.dp)

/**
 * Bottom bar while lines are being picked: leave selection, the running count, and Share. Also
 * hosts the editor and makes Back leave selection before it leaves the lyrics.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsShareSelectionBar(
    state: LyricsShareSelectionState,
    onShare: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val emptyHint = stringResource(R.string.lyrics_share_selection_empty)
    BackHandler(enabled = state.isActive && state.editorContent == null) { state.exit() }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = containerColor,
                toolbarContentColor = contentColor,
            ),
            expandedShadowElevation = 0.dp,
            floatingActionButton = {
                FloatingToolbarDefaults.VibrantFloatingActionButton(
                    onClick = {
                        if (state.selected.isEmpty()) {
                            Toast.makeText(context, emptyHint, Toast.LENGTH_SHORT).show()
                        } else {
                            onShare()
                        }
                    },
                    containerColor = accentColor,
                    contentColor = onAccentColor,
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_card_cd_share))
                }
            },
        ) {
            IconButton(
                onClick = state::exit,
                colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.lyrics_share_cd_exit_selection))
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = pluralStringResource(R.plurals.lyrics_share_selection_count, MAX_SHARE_LYRIC_LINES, state.selected.size, MAX_SHARE_LYRIC_LINES),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 16.dp),
            )
        }
    }
    state.editorContent?.let { content ->
        ShareCardEditorDialog(content = content, onDismiss = state::closeEditor)
    }
}
