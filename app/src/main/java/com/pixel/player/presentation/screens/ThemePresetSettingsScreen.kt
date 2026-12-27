package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.viewmodel.ThemePresetSettingsState
import com.pixel.player.presentation.viewmodel.ThemePresetSettingsViewModel
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.getPresetColorScheme
import java.util.Locale

private const val TILES_PER_ROW = 3
private val TileSpacing = 8.dp
private val TileShape = RoundedCornerShape(20.dp)

/** Row of the Appearance page: shows the preset in use and opens [ThemePresetSettingsScreen]. */
@Composable
fun ThemePresetSelectorItem(
    selected: String,
    onOpenScreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = rememberPresetScheme(selected, LocalPixelPlayerDarkTheme.current)
    SettingsItem(
        title = stringResource(R.string.setcat_theme_preset_label),
        subtitle = stringResource(themePresetNameRes(selected)),
        leadingIcon = { PresetColorDisc(scheme, size = 24.dp) },
        trailingIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        modifier = modifier,
        onClick = onOpenScreen
    )
}

/** The color presets of the app, with a preview. A tap applies a preset at once. */
@Composable
fun ThemePresetSettingsScreen(onBackClick: () -> Unit) {
    val viewModel: ThemePresetSettingsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.setcat_theme_preset_label),
        onBackClick = onBackClick,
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
                bottom = miniPlayerClearance()
            )
        ) {
            uiState?.let { state ->
                item(key = "theme_presets") {
                    ThemePresetSettings(state = state, onPresetChange = viewModel::setPreset)
                }
            }
        }
    }
}

@Composable
private fun ThemePresetSettings(
    state: ThemePresetSettingsState,
    onPresetChange: (String) -> Unit
) {
    // Not LocalPixelPlayerDarkTheme: AMOLED turns that dark in the light theme too.
    val isDark = when (state.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        else -> isSystemInDarkTheme()
    }
    val isCustomSelected = ThemePreset.customColor(state.preset) != null
    var showColorPicker by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.theme_presets_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        PresetPreview(scheme = rememberPresetScheme(state.preset, isDark))
        if (state.nowPlayingThemeEnabled) {
            Text(
                text = stringResource(
                    R.string.theme_presets_now_playing_note,
                    stringResource(R.string.setcat_global_now_playing_theme_title)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        PresetGrid(
            state = state,
            isDark = isDark,
            onPresetChange = onPresetChange,
            onCustomClick = {
                if (state.customColor == null || isCustomSelected) {
                    showColorPicker = true
                } else {
                    onPresetChange(ThemePreset.custom(state.customColor))
                }
            }
        )

        if (isCustomSelected && state.customColor != null) {
            ExpressiveSettingsGroup {
                SettingsItem(
                    title = stringResource(R.string.theme_presets_change_color),
                    // The mark keeps "#" in front of the digits in right-to-left languages.
                    subtitle = String.format(Locale.ROOT, "\u200E#%06X", state.customColor and 0xFFFFFF),
                    leadingIcon = {
                        Box(
                            Modifier
                                .size(24.dp)
                                .background(Color(state.customColor), CircleShape)
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { showColorPicker = true }
                )
            }
        }
    }

    if (showColorPicker) {
        CustomColorDialog(
            initialColorArgb = state.customColor ?: MaterialTheme.colorScheme.primary.toArgb(),
            onDismiss = { showColorPicker = false },
            onConfirm = { argb ->
                onPresetChange(ThemePreset.custom(argb))
                showColorPicker = false
            }
        )
    }
}

@Composable
private fun PresetGrid(
    state: ThemePresetSettingsState,
    isDark: Boolean,
    onPresetChange: (String) -> Unit,
    onCustomClick: () -> Unit
) {
    // Null stands for the custom color.
    val rows = remember {
        (listOf(ThemePreset.DEFAULT, ThemePreset.AMOLED) + ThemePreset.named.keys + null)
            .chunked(TILES_PER_ROW)
    }
    Column(
        modifier = Modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(TileSpacing)
    ) {
        rows.forEach { row ->
            Row(
                // One height for the row, also when a name takes two lines.
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(TileSpacing)
            ) {
                val tileModifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                row.forEach { preset ->
                    if (preset != null) {
                        PresetTile(
                            nameRes = themePresetNameRes(preset),
                            scheme = rememberPresetScheme(preset, isDark),
                            selected = state.preset == preset,
                            onClick = { onPresetChange(preset) },
                            modifier = tileModifier
                        )
                    } else {
                        PresetTile(
                            nameRes = R.string.theme_presets_custom,
                            scheme = state.customColor?.let {
                                rememberPresetScheme(ThemePreset.custom(it), isDark)
                            },
                            selected = ThemePreset.customColor(state.preset) != null,
                            onClick = onCustomClick,
                            modifier = tileModifier
                        )
                    }
                }
                repeat(TILES_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** [scheme] is null for the custom color before one is picked. */
@Composable
private fun PresetTile(
    @StringRes nameRes: Int,
    scheme: ColorScheme?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = MaterialTheme.colorScheme
    val tileColors = scheme ?: appColors
    Surface(
        selected = selected,
        onClick = onClick,
        shape = TileShape,
        color = tileColors.surfaceContainerLow,
        contentColor = tileColors.onSurface,
        border = if (selected) {
            BorderStroke(3.dp, appColors.primary)
        } else {
            BorderStroke(1.dp, appColors.outlineVariant)
        },
        modifier = modifier.semantics { role = Role.RadioButton }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (scheme != null) {
                    PresetColorDisc(scheme, size = 48.dp)
                } else {
                    PreviewIcon(
                        icon = Icons.Rounded.Palette,
                        color = tileColors.surfaceContainerHighest,
                        contentColor = tileColors.onSurfaceVariant,
                        size = 48.dp
                    )
                }
                if (selected) {
                    PreviewIcon(
                        icon = Icons.Rounded.Check,
                        color = tileColors.surface,
                        contentColor = tileColors.onSurface,
                        size = 24.dp
                    )
                }
            }
            Text(
                text = stringResource(nameRes),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The main colors of a scheme: one half primary, one quarter each tertiary and primaryContainer. */
@Composable
private fun PresetColorDisc(scheme: ColorScheme, size: Dp) {
    Canvas(Modifier.size(size)) {
        drawArc(color = scheme.primary, startAngle = 90f, sweepAngle = 180f, useCenter = true)
        drawArc(color = scheme.tertiary, startAngle = 270f, sweepAngle = 90f, useCenter = true)
        drawArc(color = scheme.primaryContainer, startAngle = 0f, sweepAngle = 90f, useCenter = true)
    }
}

/** A song card on the page background, drawn with [scheme]. A picture only: nothing can be tapped. */
@Composable
private fun PresetPreview(scheme: ColorScheme) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = scheme.background,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { }
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = scheme.surfaceContainer,
            modifier = Modifier.padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(scheme.primaryContainer, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.theme_presets_preview_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.theme_presets_preview_artist),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                ) {
                    PreviewIcon(Icons.Rounded.SkipPrevious, scheme.secondaryContainer, scheme.onSecondaryContainer, 48.dp)
                    PreviewIcon(Icons.Rounded.PlayArrow, scheme.primary, scheme.onPrimary, 56.dp)
                    PreviewIcon(Icons.Rounded.SkipNext, scheme.secondaryContainer, scheme.onSecondaryContainer, 48.dp)
                }
            }
        }
    }
}

@Composable
private fun PreviewIcon(icon: ImageVector, color: Color, contentColor: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(size / 2)
        )
    }
}

/** Read again after a configuration change, which is how a new wallpaper color arrives. */
@Composable
private fun rememberPresetScheme(preset: String, isDark: Boolean): ColorScheme {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, preset, isDark) {
        getPresetColorScheme(context, preset, isDark)
    }
}

@StringRes
private fun themePresetNameRes(preset: String): Int = when (preset) {
    ThemePreset.AMOLED -> R.string.setcat_theme_preset_amoled
    ThemePreset.OCEAN -> R.string.theme_presets_ocean
    ThemePreset.FOREST -> R.string.theme_presets_forest
    ThemePreset.SUNSET -> R.string.theme_presets_sunset
    ThemePreset.LAVENDER -> R.string.theme_presets_lavender
    ThemePreset.ROSE -> R.string.theme_presets_rose
    ThemePreset.MINT -> R.string.theme_presets_mint
    ThemePreset.AMBER -> R.string.theme_presets_amber
    ThemePreset.GRAPHITE -> R.string.theme_presets_graphite
    else -> if (ThemePreset.customColor(preset) != null) {
        R.string.theme_presets_custom
    } else {
        R.string.setcat_theme_preset_default
    }
}
