package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.data.preferences.SeekbarStyle
import com.pixel.player.data.preferences.MiniPlayerProgressStyle
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.data.preferences.PlayerToolbarButton
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.ReorderEntry
import com.pixel.player.presentation.components.ReorderVisibilityLabels
import com.pixel.player.presentation.components.ReorderVisibilitySheet
import com.pixel.player.presentation.components.player.icon
import com.pixel.player.presentation.components.player.labelRes
import com.pixel.player.presentation.components.player.seekbar.SeekbarStyleViewModel
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.SettingsViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * Everything that shapes the full-screen player, split out of the Appearance page.
 *
 * Every row carries the registry `itemKey` it is indexed under so Settings search lands on
 * (and pulses) the right row. The whole page is a single lazy item on purpose: the search
 * highlight scrolls to a row with `bringIntoView`, which can only reach composed rows.
 */
@Composable
fun NowPlayingSettingsScreen(
    navController: NavController,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    highlightKey: String? = null
) {
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val seekbarStyleViewModel: SeekbarStyleViewModel = hiltViewModel()
    val seekbarStyle by seekbarStyleViewModel.seekbarStyle.collectAsStateWithLifecycle()
    var showPlayerButtonsSheet by rememberSaveable { mutableStateOf(false) }

    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.setcat_now_playing),
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            )
        ) {
            item(key = "now_playing_settings") {
                Column {
                    NowPlayingSettingsSubsection(title = stringResource(R.string.now_playing_settings_group_style)) {
                        SettingsItem(
                            title = stringResource(R.string.player_layout_title),
                            subtitle = stringResource(R.string.player_layout_subtitle),
                            leadingIcon = { Icon(Icons.Rounded.ViewAgenda, null, tint = MaterialTheme.colorScheme.secondary) },
                            trailingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_player_layout", highlightKey),
                            onClick = { navController.navigateSafely(Screen.PlayerLayoutSettings.route) }
                        )
                        ThemeSelectorItem(
                            label = stringResource(R.string.setcat_player_theme_label),
                            description = stringResource(R.string.setcat_player_theme_desc),
                            options = mapOf(
                                ThemePreference.ALBUM_ART to stringResource(R.string.setcat_player_theme_album_art),
                                ThemePreference.DYNAMIC to stringResource(
                                    if (hasWallpaperColors) R.string.setcat_player_theme_dynamic
                                    else R.string.setcat_player_theme_app_colors
                                )
                            ),
                            selectedKey = uiState.playerThemePreference,
                            onSelectionChanged = { settingsViewModel.setPlayerThemePreference(it) },
                            leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
                            modifier = Modifier.settingHighlight("item_appearance_player_theme", highlightKey)
                        )
                        SettingsItem(
                            title = stringResource(R.string.setcat_album_art_palette_title),
                            subtitle = stringResource(
                                R.string.setcat_album_art_palette_subtitle,
                                albumArtPaletteStyleLabel(uiState.albumArtPaletteStyle)
                            ),
                            leadingIcon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
                            trailingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            onClick = { navController.navigateSafely(Screen.PaletteStyle.createRoute()) }
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.setting_player_cover_background_title),
                            subtitle = if (uiState.blurPreferences.blurEnabled) {
                                stringResource(R.string.setting_player_cover_background_subtitle)
                            } else {
                                stringResource(
                                    R.string.setting_player_cover_background_blur_off,
                                    stringResource(R.string.blur_settings_title)
                                )
                            },
                            checked = uiState.blurPreferences.playerCoverBackground,
                            onCheckedChange = settingsViewModel::setPlayerCoverBackground,
                            enabled = uiState.blurPreferences.blurEnabled,
                            leadingIcon = {
                                Icon(Icons.Rounded.BlurOn, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_appearance_player_cover_background", highlightKey)
                        )
                        ThemeSelectorItem(
                            label = stringResource(R.string.seekbar_style_label),
                            description = stringResource(R.string.seekbar_style_desc),
                            options = mapOf(
                                SeekbarStyle.WAVY.storageValue to stringResource(R.string.seekbar_style_wavy),
                                SeekbarStyle.WAVEFORM.storageValue to stringResource(R.string.seekbar_style_waveform),
                                SeekbarStyle.FLAT.storageValue to stringResource(R.string.seekbar_style_flat)
                            ),
                            optionDescriptions = mapOf(
                                SeekbarStyle.WAVY.storageValue to stringResource(R.string.seekbar_style_wavy_desc),
                                SeekbarStyle.WAVEFORM.storageValue to stringResource(R.string.seekbar_style_waveform_desc),
                                SeekbarStyle.FLAT.storageValue to stringResource(R.string.seekbar_style_flat_desc)
                            ),
                            selectedKey = (seekbarStyle ?: SeekbarStyle.DEFAULT).storageValue,
                            onSelectionChanged = { seekbarStyleViewModel.setSeekbarStyle(SeekbarStyle.fromStorage(it)) },
                            leadingIcon = { Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.secondary) },
                            modifier = Modifier.settingHighlight("item_appearance_seekbar_style", highlightKey)
                        )
                    }

                    NowPlayingSettingsSubsection(title = stringResource(R.string.now_playing_settings_group_controls)) {
                        ThemeSelectorItem(
                            label = stringResource(R.string.setting_play_pause_shape_title),
                            description = stringResource(R.string.setting_play_pause_shape_desc),
                            options = mapOf(
                                PlayPauseShapeStyle.ROUNDED_SQUARE.storageKey to
                                    stringResource(R.string.setting_play_pause_shape_rounded_square),
                                PlayPauseShapeStyle.COOKIE.storageKey to
                                    stringResource(R.string.setting_play_pause_shape_cookie),
                                PlayPauseShapeStyle.SPINNING_COOKIE.storageKey to
                                    stringResource(R.string.setting_play_pause_shape_spinning_cookie)
                            ),
                            selectedKey = uiState.nowPlayingControls.playPauseShapeStyle.storageKey,
                            onSelectionChanged = {
                                settingsViewModel.setPlayPauseShapeStyle(PlayPauseShapeStyle.fromStorageKey(it))
                            },
                            leadingIcon = {
                                Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_play_pause_shape", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.setting_play_pause_matches_skip_title),
                            subtitle = stringResource(R.string.setting_play_pause_matches_skip_subtitle),
                            checked = uiState.nowPlayingControls.playPauseMatchesSkip,
                            onCheckedChange = settingsViewModel::setPlayPauseMatchesSkip,
                            leadingIcon = {
                                Icon(Icons.Outlined.Palette, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_play_pause_color", highlightKey)
                        )
                        SettingsItem(
                            title = stringResource(R.string.setting_player_buttons_title),
                            subtitle = stringResource(R.string.setting_player_buttons_desc),
                            leadingIcon = { Icon(Icons.Rounded.Tune, null, tint = MaterialTheme.colorScheme.secondary) },
                            trailingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_player_buttons", highlightKey),
                            onClick = { showPlayerButtonsSheet = true }
                        )
                        SettingsItem(
                            title = stringResource(R.string.visualizer_title),
                            subtitle = stringResource(R.string.visualizer_settings_subtitle),
                            leadingIcon = {
                                Icon(Icons.Rounded.BubbleChart, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            trailingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_visualizer", highlightKey),
                            onClick = { navController.navigateSafely(Screen.VisualizerSettings.route) }
                        )
                        ThemeSelectorItem(
                            label = stringResource(R.string.setting_mini_player_progress_title),
                            description = stringResource(R.string.setting_mini_player_progress_desc),
                            options = mapOf(
                                MiniPlayerProgressStyle.RING.storageKey to
                                    stringResource(R.string.setting_mini_player_progress_ring),
                                MiniPlayerProgressStyle.FILL.storageKey to
                                    stringResource(R.string.setting_mini_player_progress_fill),
                                MiniPlayerProgressStyle.LINE.storageKey to
                                    stringResource(R.string.setting_mini_player_progress_line),
                                MiniPlayerProgressStyle.OFF.storageKey to
                                    stringResource(R.string.setting_mini_player_progress_off)
                            ),
                            selectedKey = uiState.nowPlayingControls.miniPlayerProgressStyle.storageKey,
                            onSelectionChanged = {
                                settingsViewModel.setMiniPlayerProgressStyle(MiniPlayerProgressStyle.fromStorageKey(it))
                            },
                            leadingIcon = {
                                Icon(Icons.Outlined.Timelapse, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_mini_player_progress", highlightKey)
                        )
                    }

                    NowPlayingSettingsSubsection(
                        title = stringResource(R.string.now_playing_settings_group_artwork),
                        addBottomSpace = false
                    ) {
                        ThemeSelectorItem(
                            label = stringResource(R.string.setcat_carousel_style_label),
                            description = stringResource(R.string.setcat_carousel_style_desc),
                            options = mapOf(
                                CarouselStyle.NO_PEEK to stringResource(R.string.setcat_carousel_no_peek),
                                CarouselStyle.ONE_PEEK to stringResource(R.string.setcat_carousel_one_peek)
                            ),
                            selectedKey = uiState.carouselStyle,
                            onSelectionChanged = { settingsViewModel.setCarouselStyle(it) },
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.rounded_view_carousel_24),
                                    null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            modifier = Modifier.settingHighlight("item_appearance_carousel_style", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.setting_cover_double_tap_seek_title),
                            subtitle = stringResource(R.string.setting_cover_double_tap_seek_subtitle),
                            checked = uiState.nowPlayingControls.coverDoubleTapSeek,
                            onCheckedChange = { settingsViewModel.setCoverDoubleTapSeek(it) },
                            leadingIcon = {
                                Icon(Icons.Outlined.TouchApp, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_now_playing_cover_double_tap_seek", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.setcat_show_player_file_info_title),
                            subtitle = stringResource(R.string.setcat_show_player_file_info_subtitle),
                            checked = uiState.showPlayerFileInfo,
                            onCheckedChange = { settingsViewModel.setShowPlayerFileInfo(it) },
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.rounded_attach_file_24),
                                    null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            modifier = Modifier.settingHighlight("item_appearance_show_player_file_info", highlightKey)
                        )
                    }
                }
            }
        }
    }

    if (showPlayerButtonsSheet) {
        PlayerButtonsSheet(
            buttons = uiState.nowPlayingControls.toolbarButtons,
            onSave = settingsViewModel::setPlayerToolbarButtons,
            onReset = settingsViewModel::resetPlayerToolbarButtons,
            onDismiss = { showPlayerButtonsSheet = false }
        )
    }
}

@Composable
private fun PlayerButtonsSheet(
    buttons: ImmutableList<PlayerToolbarButton>,
    onSave: (List<PlayerToolbarButton>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    ReorderVisibilitySheet(
        visibleKeys = remember(buttons) { buttons.map { it.storageKey }.toImmutableList() },
        entries = PlayerToolbarButton.entries.map { button ->
            ReorderEntry(key = button.storageKey, label = stringResource(button.labelRes), icon = button.icon())
        },
        labels = ReorderVisibilityLabels(
            title = stringResource(R.string.setting_player_buttons_title),
            visibleTitle = stringResource(R.string.player_buttons_visible_title),
            hiddenTitle = stringResource(R.string.player_buttons_hidden_title),
            showAction = stringResource(R.string.player_buttons_show_action),
            hideAction = stringResource(R.string.player_buttons_hide_action),
            resetTitle = stringResource(R.string.player_buttons_reset_dialog_title),
            resetBody = stringResource(R.string.player_buttons_reset_dialog_body)
        ),
        onSave = { keys -> onSave(PlayerToolbarButton.fromStorageKeys(keys)) },
        onReset = onReset,
        onDismiss = onDismiss
    )
}

@Composable
private fun NowPlayingSettingsSubsection(
    title: String,
    addBottomSpace: Boolean = true,
    content: @Composable () -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
    }
    if (addBottomSpace) {
        Spacer(modifier = Modifier.height(10.dp))
    }
}
