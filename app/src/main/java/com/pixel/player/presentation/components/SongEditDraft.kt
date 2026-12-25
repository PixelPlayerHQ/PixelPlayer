package com.pixel.player.presentation.components

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.pixel.player.data.media.CoverArtUpdate
import com.pixel.player.data.media.CustomMetadataField
import com.pixel.player.data.media.MetadataCleanupSuggestion
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.media.SongTagForm
import com.pixel.player.data.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Everything typed or chosen in the tag editor for [song]. */
@Stable
class SongEditDraft(song: Song, val suggestion: MetadataCleanupSuggestion?) {
    /** The song as the editor last had it. */
    var song = song
        internal set

    // The library's values show until the file's own tags are read.
    var original by mutableStateOf(SongTagForm.of(song, file = null))
    var form by mutableStateOf(original.with(suggestion))
    var isReadingTags by mutableStateOf(true)
    var metadataWasRead by mutableStateOf(false)
    var originalRating by mutableStateOf<Int?>(null)
    var rating by mutableStateOf<Int?>(null)
    var originalCustomFields by mutableStateOf<List<CustomMetadataField>>(emptyList())
    var customFields by mutableStateOf<List<CustomMetadataField>>(emptyList())
    var coverArtPreview by mutableStateOf<ImageBitmap?>(null)
    var editedCoverArt by mutableStateOf<CoverArtUpdate?>(null)
    var isCoverArtDeleted by mutableStateOf(false)
}

private fun SongTagForm.with(suggestion: MetadataCleanupSuggestion?): SongTagForm = if (suggestion == null) {
    this
} else {
    copy(
        title = suggestion.title ?: title,
        artist = suggestion.artist ?: artist,
        album = suggestion.album ?: album
    )
}

/** Keeps the draft of the open tag editor while the activity is recreated. */
@HiltViewModel
class SongEditDraftViewModel @Inject constructor() : ViewModel() {
    var draft: SongEditDraft? = null
        private set

    fun open(song: Song, suggestion: MetadataCleanupSuggestion?): SongEditDraft =
        draft?.takeIf { it.song.id == song.id && it.suggestion == suggestion }
            ?: SongEditDraft(song, suggestion).also { draft = it }

    fun close(closed: SongEditDraft) {
        if (draft === closed) draft = null
    }
}

@Composable
private fun songEditDraftViewModel(): SongEditDraftViewModel {
    val activity = LocalActivity.current as? ComponentActivity
    return if (activity != null) hiltViewModel(viewModelStoreOwner = activity) else hiltViewModel()
}

/** The draft for [song], which lives until the editor leaves the screen. */
@Composable
internal fun rememberSongEditDraft(song: Song, suggestion: MetadataCleanupSuggestion?): SongEditDraft {
    val activity = LocalActivity.current
    val drafts = songEditDraftViewModel()
    val draft = remember(drafts, song.id, suggestion) { drafts.open(song, suggestion) }
    SideEffect { draft.song = song }
    DisposableEffect(drafts, draft) {
        onDispose {
            if (activity?.isChangingConfigurations != true) drafts.close(draft)
        }
    }
    return draft
}

/**
 * Opens the tag editor again after the activity was recreated under it, for example by a new font
 * size. The song sheet it was opened from is gone by then.
 */
@Composable
fun InterruptedSongEditor(onSave: (Song, SongTagChanges) -> Unit) {
    val drafts = songEditDraftViewModel()
    val interrupted = remember { drafts.draft } ?: return
    var isOpen by remember { mutableStateOf(true) }
    EditSongSheet(
        visible = isOpen,
        song = interrupted.song,
        onDismiss = { isOpen = false },
        onSave = { changes ->
            onSave(interrupted.song, changes)
            isOpen = false
        },
        suggestion = interrupted.suggestion
    )
}
