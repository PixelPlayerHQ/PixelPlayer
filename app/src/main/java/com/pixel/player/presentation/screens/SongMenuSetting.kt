package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.data.model.SongMenu
import com.pixel.player.data.model.SongMenuItem
import com.pixel.player.presentation.components.ReorderEntry
import com.pixel.player.presentation.components.ReorderVisibilityLabels
import com.pixel.player.presentation.components.ReorderVisibilitySheet
import kotlinx.collections.immutable.toImmutableList

/** The row that opens the editor for the actions of the song menu. */
@Composable
internal fun SongMenuSettingItem(
    menu: SongMenu,
    onSave: (SongMenu) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSheet by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        title = stringResource(R.string.song_menu_title),
        subtitle = stringResource(R.string.song_menu_subtitle),
        leadingIcon = { Icon(Icons.Rounded.MoreVert, null, tint = MaterialTheme.colorScheme.secondary) },
        trailingIcon = {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        modifier = modifier,
        onClick = { showSheet = true }
    )
    if (showSheet) {
        ReorderVisibilitySheet(
            visibleKeys = remember(menu) { menu.visible.map { it.storageKey }.toImmutableList() },
            entries = SongMenuItem.entries.map { item ->
                ReorderEntry(key = item.storageKey, label = stringResource(item.labelRes), icon = item.icon())
            },
            labels = ReorderVisibilityLabels(
                title = stringResource(R.string.song_menu_title),
                visibleTitle = stringResource(R.string.song_menu_visible_title),
                hiddenTitle = stringResource(R.string.song_menu_hidden_title),
                showAction = stringResource(R.string.song_menu_show_action),
                hideAction = stringResource(R.string.song_menu_hide_action),
                resetTitle = stringResource(R.string.song_menu_reset_title),
                resetBody = stringResource(R.string.song_menu_reset_body)
            ),
            onSave = { keys -> onSave(SongMenu.of(keys)) },
            onReset = onReset,
            onDismiss = { showSheet = false }
        )
    }
}

@get:StringRes
private val SongMenuItem.labelRes: Int
    get() = when (this) {
        SongMenuItem.LIKE -> R.string.cd_add_to_favorites
        SongMenuItem.SHARE -> R.string.cd_share_song_file
        SongMenuItem.PLAY_NEXT -> R.string.detail_hero_play_next
        SongMenuItem.ADD_TO_QUEUE -> R.string.action_add_to_queue
        SongMenuItem.PLAY_LAST -> R.string.queue_play_last
        SongMenuItem.SAVE_TO_LIBRARY -> R.string.youtube_save_to_library
        SongMenuItem.ADD_TO_PLAYLIST -> R.string.cd_add_to_playlist
        SongMenuItem.PIN_TO_HOME -> R.string.home_pin
        SongMenuItem.START_RADIO -> R.string.keep_playing_start_radio
        SongMenuItem.EXCLUDE_FROM_MIX -> R.string.mix_exclude_song
        SongMenuItem.DOWNLOAD -> R.string.cloud_download_action
        SongMenuItem.SHARE_CARD -> R.string.song_share_card_action
        SongMenuItem.OPEN_SOURCE -> R.string.song_info_open_source
        SongMenuItem.SET_AS_TONE -> R.string.song_info_choose_tone
        SongMenuItem.FIND_ON_MUSICBRAINZ -> R.string.musicbrainz_lookup
        SongMenuItem.CLEAN_UP_TAGS -> R.string.metadata_cleanup_action
        SongMenuItem.HIDE_FROM_LIBRARY -> R.string.song_hide_from_library
    }

@Composable
private fun SongMenuItem.icon(): Painter = when (this) {
    SongMenuItem.LIKE -> rememberVectorPainter(Icons.Rounded.FavoriteBorder)
    SongMenuItem.SHARE -> rememberVectorPainter(Icons.Rounded.Share)
    SongMenuItem.PLAY_NEXT -> rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistPlay)
    SongMenuItem.ADD_TO_QUEUE -> rememberVectorPainter(Icons.AutoMirrored.Rounded.QueueMusic)
    SongMenuItem.PLAY_LAST -> rememberVectorPainter(Icons.Rounded.VerticalAlignBottom)
    SongMenuItem.SAVE_TO_LIBRARY -> rememberVectorPainter(Icons.Rounded.LibraryAdd)
    SongMenuItem.ADD_TO_PLAYLIST -> rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd)
    SongMenuItem.PIN_TO_HOME -> rememberVectorPainter(Icons.Outlined.PushPin)
    SongMenuItem.START_RADIO -> rememberVectorPainter(Icons.Rounded.Radio)
    SongMenuItem.EXCLUDE_FROM_MIX -> rememberVectorPainter(Icons.Rounded.Block)
    SongMenuItem.DOWNLOAD -> rememberVectorPainter(Icons.Rounded.CloudDownload)
    SongMenuItem.SHARE_CARD -> rememberVectorPainter(Icons.Rounded.Image)
    SongMenuItem.OPEN_SOURCE -> rememberVectorPainter(Icons.Rounded.Link)
    SongMenuItem.SET_AS_TONE -> painterResource(R.drawable.rounded_notifications_active_24)
    SongMenuItem.FIND_ON_MUSICBRAINZ -> rememberVectorPainter(Icons.Rounded.TravelExplore)
    SongMenuItem.CLEAN_UP_TAGS -> rememberVectorPainter(Icons.Rounded.AutoFixHigh)
    SongMenuItem.HIDE_FROM_LIBRARY -> rememberVectorPainter(Icons.Rounded.VisibilityOff)
}
