package com.pixel.player.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.presentation.library.LibraryTabId
import kotlinx.collections.immutable.ImmutableList

/** Chooses the library's tabs and their order. */
@Composable
fun ReorderTabsSheet(
    tabs: ImmutableList<String>,
    onReorder: (List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    ReorderVisibilitySheet(
        visibleKeys = tabs,
        entries = LibraryTabId.entries.map { tab ->
            ReorderEntry(
                key = tab.stableKey,
                label = stringResource(tab.labelRes),
                icon = painterResource(tab.iconRes())
            )
        },
        labels = ReorderVisibilityLabels(
            title = stringResource(R.string.reorder_tabs_sheet_title),
            visibleTitle = stringResource(R.string.reorder_tabs_visible_title),
            hiddenTitle = stringResource(R.string.reorder_tabs_hidden_title),
            showAction = stringResource(R.string.reorder_tabs_show_action),
            hideAction = stringResource(R.string.reorder_tabs_hide_action),
            resetTitle = stringResource(R.string.reorder_tabs_reset_dialog_title),
            resetBody = stringResource(R.string.reorder_tabs_reset_dialog_body),
            saving = stringResource(R.string.reorder_tabs_reordering)
        ),
        onSave = onReorder,
        onReset = onReset,
        onDismiss = onDismiss
    )
}

@DrawableRes
private fun LibraryTabId.iconRes(): Int = when (this) {
    LibraryTabId.Songs -> R.drawable.rounded_music_note_24
    LibraryTabId.Albums -> R.drawable.rounded_album_24
    LibraryTabId.Artists -> R.drawable.rounded_artist_24
    LibraryTabId.Playlists -> R.drawable.rounded_playlist_play_24
    LibraryTabId.Folders -> R.drawable.rounded_folder_24
    LibraryTabId.Liked -> R.drawable.round_favorite_24
    LibraryTabId.Genres -> R.drawable.rounded_category_24
}
