package com.pixel.player.presentation.visualizer

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.VisualizerPreferences
import com.pixel.player.data.preferences.VisualizerStyle
import com.pixel.player.data.service.player.visualizer.VisualizerFrame
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SettingsItem
import com.pixel.player.presentation.screens.SliderSettingsItem
import com.pixel.player.presentation.screens.SwitchSettingItem
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlin.math.roundToInt

private const val PREVIEWS_PER_ROW = 2
private const val REACTIVITY_STEP = 10
private val PreviewShape = RoundedCornerShape(20.dp)

@Composable
fun VisualizerSettingsScreen(onBackClick: () -> Unit, onOpenVisualizer: () -> Unit) {
    val viewModel: VisualizerViewModel = hiltViewModel()
    val stored by viewModel.preferences.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.visualizer_title),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        val preferences = stored ?: return@CollapsibleTopBarScreen
        // Follows the finger here and is stored when it lifts.
        var reactivity by remember(preferences.reactivityPercent) {
            mutableFloatStateOf(preferences.reactivityPercent.toFloat())
        }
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
            item(key = "open", contentType = "group") {
                ExpressiveSettingsGroup {
                    SettingsItem(
                        title = stringResource(R.string.visualizer_open),
                        subtitle = stringResource(R.string.visualizer_open_subtitle),
                        leadingIcon = {
                            Icon(Icons.Rounded.BubbleChart, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        trailingIcon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        onClick = onOpenVisualizer
                    )
                }
            }
            item(key = "styles", contentType = "styles") {
                GroupTitle(stringResource(R.string.visualizer_style))
                StylePicker(
                    preferences = preferences,
                    reactivityPercent = reactivity.roundToInt(),
                    onStyleClick = viewModel::setStyle
                )
            }
            item(key = "options", contentType = "group") {
                GroupTitle(stringResource(R.string.visualizer_options))
                VisualizerOptions(
                    preferences = preferences,
                    reactivity = reactivity,
                    onReactivityChange = { reactivity = it },
                    onReactivityChangeFinished = { viewModel.setReactivityPercent(reactivity.roundToInt()) },
                    onReactToBeatChange = viewModel::setReactToBeat,
                    onShowCoverChange = viewModel::setShowCover,
                    onShowTitleChange = viewModel::setShowTitle
                )
            }
        }
    }
}

@Composable
private fun VisualizerOptions(
    preferences: VisualizerPreferences,
    reactivity: Float,
    onReactivityChange: (Float) -> Unit,
    onReactivityChangeFinished: () -> Unit,
    onReactToBeatChange: (Boolean) -> Unit,
    onShowCoverChange: (Boolean) -> Unit,
    onShowTitleChange: (Boolean) -> Unit
) {
    val iconTint = MaterialTheme.colorScheme.secondary
    val range = VisualizerPreferences.MIN_REACTIVITY..VisualizerPreferences.MAX_REACTIVITY
    val percent = stringResource(R.string.visualizer_percent, reactivity.roundToInt())
    ExpressiveSettingsGroup {
        SliderSettingsItem(
            label = stringResource(R.string.visualizer_reactivity),
            value = reactivity,
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / REACTIVITY_STEP - 1,
            onValueChange = onReactivityChange,
            onValueChangeFinished = onReactivityChangeFinished,
            valueText = { percent }
        )
        Spacer(Modifier.height(SegmentedRowGap))
        SwitchSettingItem(
            title = stringResource(R.string.visualizer_react_to_beat),
            subtitle = stringResource(R.string.visualizer_react_to_beat_subtitle),
            checked = preferences.reactToBeat,
            onCheckedChange = onReactToBeatChange,
            leadingIcon = { Icon(Icons.Rounded.GraphicEq, null, tint = iconTint) }
        )
        Spacer(Modifier.height(SegmentedRowGap))
        SwitchSettingItem(
            title = stringResource(R.string.visualizer_show_cover),
            subtitle = stringResource(R.string.visualizer_show_cover_subtitle),
            checked = preferences.showCover,
            onCheckedChange = onShowCoverChange,
            leadingIcon = { Icon(Icons.Rounded.Album, null, tint = iconTint) }
        )
        Spacer(Modifier.height(SegmentedRowGap))
        SwitchSettingItem(
            title = stringResource(R.string.visualizer_show_title),
            subtitle = stringResource(R.string.visualizer_show_title_subtitle),
            checked = preferences.showTitle,
            onCheckedChange = onShowTitleChange,
            leadingIcon = { Icon(Icons.Rounded.Title, null, tint = iconTint) }
        )
    }
}

/** All styles moving to the same made-up music, or standing still with system animations off. */
@Composable
private fun StylePicker(
    preferences: VisualizerPreferences,
    reactivityPercent: Int,
    onStyleClick: (VisualizerStyle) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val palette = remember(colors) { VisualizerPalette.from(colors) }
    val response = remember(reactivityPercent, preferences.reactToBeat) {
        VisualizerResponse(reactivityPercent / 100f, preferences.reactToBeat, isCalm = false)
    }
    val isMoving = rememberSystemAnimationsEnabled()
    val motion = if (isMoving) {
        rememberVisualizerMotion(palette, response, isPlaying = true, signal = remember { sampleSignal() })
    } else {
        val still = remember { VisualizerMotion().apply { setPalette(palette) } }
        LaunchedEffect(palette, response) {
            still.setPalette(palette)
            val pose = sampleSignal()(1f)
            // Long steps, after which everything has arrived where the signal is.
            repeat(3) { still.advance(pose, response, seconds = 2f) }
        }
        still
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.selectableGroup()
    ) {
        VisualizerStyle.entries.chunked(PREVIEWS_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { style ->
                    StylePreview(
                        style = style,
                        motion = motion,
                        isSelected = style == preferences.style,
                        onClick = { onStyleClick(style) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StylePreview(
    style: VisualizerStyle,
    motion: VisualizerMotion,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(PreviewShape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    ) {
        VisualizerCanvas(
            style = style,
            motion = motion,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.4f)
                .clip(PreviewShape)
                .then(if (isSelected) Modifier.border(3.dp, colors.primary, PreviewShape) else Modifier)
        )
        Text(
            text = stringResource(style.labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) colors.primary else colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun GroupTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp)
    )
}

/** Music for the previews: each call moves on by the given seconds. */
private fun sampleSignal(): (Float) -> VisualizerFrame {
    val frame = VisualizerFrame()
    var time = 0f
    return { seconds ->
        time += seconds
        fillSampleSignal(frame, time)
        frame
    }
}
