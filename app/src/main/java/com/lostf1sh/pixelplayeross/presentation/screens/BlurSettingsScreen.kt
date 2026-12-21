package com.lostf1sh.pixelplayeross.presentation.screens

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurLinear
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.presentation.components.CollapsibleCommonTopBar
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.settings.search.settingHighlight
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.performAppCompatHapticFeedback
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SettingsViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Height of the pinned master switch, plus the room it keeps around itself. */
private val MasterSwitchHeight = 80.dp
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
    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val maxTopBarHeight = 180.dp
    val minTopBarHeightPx = with(density) { minTopBarHeight.toPx() }
    val maxTopBarHeightPx = with(density) { maxTopBarHeight.toPx() }
    val topBarHeight = remember { Animatable(maxTopBarHeightPx) }

    LaunchedEffect(minTopBarHeightPx, maxTopBarHeightPx) {
        val clamped = topBarHeight.value.coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
        if (clamped != topBarHeight.value) topBarHeight.snapTo(clamped)
    }
    val collapseFraction = 1f - (
        (topBarHeight.value - minTopBarHeightPx) / (maxTopBarHeightPx - minTopBarHeightPx)
        ).coerceIn(0f, 1f)

    val nestedScrollConnection = remember(minTopBarHeightPx, maxTopBarHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val scrollingUp = available.y < 0f
                if (!scrollingUp && (
                        lazyListState.firstVisibleItemIndex > 0 ||
                            lazyListState.firstVisibleItemScrollOffset > 0
                        )
                ) return Offset.Zero

                val previous = topBarHeight.value
                val next = (previous + available.y).coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
                val consumed = next - previous
                if (consumed.roundToInt() != 0) {
                    coroutineScope.launch { topBarHeight.snapTo(next) }
                }
                return if (scrollingUp && next == minTopBarHeightPx) Offset.Zero else Offset(0f, consumed)
            }
        }
    }

    LaunchedEffect(lazyListState.isScrollInProgress) {
        if (!lazyListState.isScrollInProgress) {
            val canExpand = lazyListState.firstVisibleItemIndex == 0 &&
                lazyListState.firstVisibleItemScrollOffset == 0
            val expand = canExpand && topBarHeight.value > (minTopBarHeightPx + maxTopBarHeightPx) / 2f
            topBarHeight.animateTo(
                targetValue = if (expand) maxTopBarHeightPx else minTopBarHeightPx,
                animationSpec = spring(stiffness = Spring.StiffnessMedium)
            )
        }
    }

    val pageColor = MaterialTheme.colorScheme.background
    val rowIconTint = MaterialTheme.colorScheme.secondary.let { if (blur.blurEnabled) it else it.copy(alpha = 0.4f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection)
    ) {
        val currentTopBarHeight = with(density) { topBarHeight.value.toDp() }

        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                // Clears the top bar and the pinned master switch below it.
                top = currentTopBarHeight + MasterSwitchHeight + MasterSwitchVerticalPadding * 2 + 8.dp,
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
                    }
                }
            }
        }

        // The master switch, pinned under the top bar while the rows scroll beneath it.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = topBarHeight.value }
                .zIndex(1f)
                .background(pageColor)
                .padding(horizontal = 16.dp, vertical = MasterSwitchVerticalPadding)
        ) {
            BlurMasterSwitch(
                checked = blur.blurEnabled,
                onCheckedChange = settingsViewModel::setBlurEnabled,
                modifier = Modifier.settingHighlight(
                    itemKey = "item_appearance_blur_effects",
                    highlightKey = highlightKey,
                    shape = RoundedCornerShape(28.dp)
                )
            )
        }

        CollapsibleCommonTopBar(
            title = stringResource(R.string.blur_settings_title),
            collapseFraction = collapseFraction,
            headerHeight = currentTopBarHeight,
            onBackClick = onBackClick
        )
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
        performAppCompatHapticFeedback(view, appHapticsConfig, HapticFeedbackConstantsCompat.GESTURE_START)
        onCheckedChange(value)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MasterSwitchHeight)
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
                color = colors.onPrimaryContainer.copy(alpha = 0.8f)
            )
        }
        Switch(
            checked = checked,
            // The whole row toggles; the switch only shows the state.
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.primary,
                checkedTrackColor = colors.onPrimaryContainer.copy(alpha = 0.35f),
                uncheckedThumbColor = colors.outline,
                uncheckedTrackColor = colors.surfaceContainerHighest
            )
        )
    }
}
