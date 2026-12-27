package com.pixel.player.presentation.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.BlurLinear
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.LensBlur
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.ScrollsListBehind
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.presentation.viewmodel.SettingsViewModel

/** Least height of the pinned master switch; its text can wrap and make it taller. */
private val MasterSwitchMinHeight = 80.dp
private val MasterSwitchVerticalPadding = 12.dp

/**
 * The blur effects of the app behind one master switch, pinned under the top bar so it stays
 * in reach. The per-effect rows dim while the master switch is off; their own values are kept.
 */
@Composable
fun BlurSettingsScreen(
    onBackClick: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    highlightKey: String? = null
) {
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val blur = uiState.blurPreferences

    val density = LocalDensity.current
    val lazyListState = rememberLazyListState()

    // The pinned switch with its padding, measured so the list always starts below it.
    var masterSwitchPx by remember {
        mutableIntStateOf(with(density) { (MasterSwitchMinHeight + MasterSwitchVerticalPadding * 2).roundToPx() })
    }

    val pageColor = MaterialTheme.colorScheme.background
    val rowIconTint = MaterialTheme.colorScheme.secondary.let { if (blur.blurEnabled) it else it.copy(alpha = 0.4f) }

    CollapsibleTopBarScreen(
        title = stringResource(R.string.blur_settings_title),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                // Clears the top bar and the pinned master switch below it.
                topBar = topBar,
                top = with(density) { masterSwitchPx.toDp() } + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            )
        ) {
            // One item: the search highlight scrolls with bringIntoView, which needs the row
            // to be composed already.
            item(key = "blur_settings") {
                Column {
                    Text(
                        text = stringResource(R.string.blur_settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        Text(
                            text = stringResource(R.string.blur_settings_unsupported),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp)),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        SwitchSettingItem(
                            title = stringResource(R.string.blur_settings_player_expansion_title),
                            subtitle = stringResource(R.string.blur_settings_player_expansion_subtitle),
                            checked = blur.playerExpansionBlur,
                            onCheckedChange = settingsViewModel::setPlayerExpansionBlur,
                            enabled = blur.blurEnabled,
                            leadingIcon = { Icon(Icons.Rounded.BlurLinear, null, tint = rowIconTint) },
                            modifier = Modifier.settingHighlight("item_appearance_player_expansion_blur", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.blur_settings_navigation_title),
                            subtitle = stringResource(R.string.blur_settings_navigation_subtitle),
                            checked = blur.navigationBlur,
                            onCheckedChange = settingsViewModel::setNavigationBlur,
                            enabled = blur.blurEnabled,
                            leadingIcon = { Icon(Icons.Rounded.BlurOn, null, tint = rowIconTint) },
                            modifier = Modifier.settingHighlight("item_appearance_navigation_blur", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.sheet_blur_title),
                            subtitle = stringResource(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    R.string.sheet_blur_subtitle
                                } else {
                                    R.string.sheet_blur_needs_android_12
                                }
                            ),
                            checked = blur.bottomSheetBlur,
                            onCheckedChange = settingsViewModel::setBottomSheetBlur,
                            enabled = blur.blurEnabled,
                            leadingIcon = { Icon(Icons.Rounded.BlurCircular, null, tint = rowIconTint) },
                            modifier = Modifier.settingHighlight("item_appearance_bottom_sheet_blur", highlightKey)
                        )
                        SwitchSettingItem(
                            title = stringResource(R.string.sheet_blur_nav_bar_title),
                            subtitle = stringResource(R.string.sheet_blur_nav_bar_subtitle),
                            checked = blur.navBarBlur,
                            onCheckedChange = settingsViewModel::setNavBarBlur,
                            enabled = blur.blurEnabled,
                            leadingIcon = { Icon(Icons.Rounded.LensBlur, null, tint = rowIconTint) },
                            modifier = Modifier.settingHighlight("item_appearance_nav_bar_blur", highlightKey)
                        )
                    }
                }
            }
        }

        // The master switch, pinned under the top bar while the rows scroll beneath it.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { masterSwitchPx = it.height }
                .graphicsLayer { translationY = topBar.heightPx }
                .zIndex(1f)
                .background(pageColor)
        ) {
            ScrollsListBehind(lazyListState)
            BlurMasterSwitch(
                checked = blur.blurEnabled,
                onCheckedChange = settingsViewModel::setBlurEnabled,
                modifier = Modifier
                    .padding(LocalScreenSideMargins.current)
                    .padding(horizontal = 16.dp, vertical = MasterSwitchVerticalPadding)
                    .settingHighlight(
                        itemKey = "item_appearance_blur_effects",
                        highlightKey = highlightKey,
                        shape = RoundedCornerShape(28.dp)
                    )
            )
        }
    }
}

@Composable
private fun BlurMasterSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    val colors = MaterialTheme.colorScheme
    val toggle: (Boolean) -> Unit = { value ->
        performAppCompatHapticFeedback(
            view,
            appHapticsConfig,
            if (value) HapticFeedbackConstantsCompat.TOGGLE_ON else HapticFeedbackConstantsCompat.TOGGLE_OFF
        )
        onCheckedChange(value)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MasterSwitchMinHeight)
            .clip(RoundedCornerShape(28.dp))
            .background(colors.primaryContainer)
            .toggleable(value = checked, role = Role.Switch, onValueChange = toggle)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.blur_settings_use_blur_effects),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onPrimaryContainer
            )
            Text(
                text = stringResource(R.string.blur_settings_use_blur_effects_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onPrimaryContainer
            )
        }
        Switch(
            checked = checked,
            // The whole row toggles; the switch only shows the state.
            onCheckedChange = null
        )
    }
}
