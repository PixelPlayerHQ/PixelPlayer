package com.pixel.player.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Curve
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.presentation.viewmodel.TransitionSaveResult
import com.pixel.player.presentation.viewmodel.TransitionViewModel
import com.pixel.player.presentation.components.CollapsibleCommonTopBar
import com.pixel.player.presentation.components.MiniPlayerBottomSpacer
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import com.pixel.player.ui.theme.SegmentedGroupCorner
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditTransitionScreen(
    navController: NavController,
    isMiniPlayerVisible: Boolean,
    viewModel: TransitionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val displayedSettings = if (uiState.useGlobalDefaults) {
        uiState.globalSettings
    } else {
        uiState.rule?.settings ?: uiState.globalSettings
    }
    val isPlaylistScope = uiState.playlistId != null
    val hasCustomRule = uiState.rule != null && !uiState.useGlobalDefaults
    val isCrossfadeEnabled = displayedSettings.mode != TransitionMode.NONE

    val lazyListState = rememberLazyListState()
    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = 64.dp + WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
        maxHeight = 180.dp
    )
    val topBarHeight = with(LocalDensity.current) { topBarState.heightPx.toDp() }

    LaunchedEffect(viewModel) {
        // A new save replaces the message of the last one instead of waiting behind it.
        viewModel.saveResults.collectLatest { result ->
            val messageRes = when (result) {
                TransitionSaveResult.PLAYLIST_FOLLOWS_GLOBAL ->
                    R.string.presentation_batch_d_transition_snackbar_using_global
                TransitionSaveResult.SETTINGS_SAVED -> R.string.presentation_batch_d_transition_snackbar_saved
            }
            snackbarHostState.showSnackbar(message = context.getString(messageRes))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(topBarState.nestedScrollConnection)
    ) {
        if (uiState.isLoading) {
            Box(Modifier.fillMaxSize().padding(top = topBarHeight), contentAlignment = Alignment.Center) {
                ContainedLoadingIndicator()
            }
        } else {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = screenContentPadding(
                    start = 16.dp,
                    top = topBarHeight + 8.dp,
                    end = 16.dp,
                    bottom = MiniPlayerHeight +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item {
                    Text(
                        text = if (isPlaylistScope) {
                            stringResource(R.string.presentation_batch_d_transition_intro_playlist)
                        } else {
                            stringResource(R.string.presentation_batch_d_transition_intro_global)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                item {
                    TransitionSummaryCard(
                        isPlaylistScope = isPlaylistScope,
                        hasCustomRule = hasCustomRule,
                        followingGlobal = uiState.useGlobalDefaults,
                        onResetToGlobal = { viewModel.useGlobalDefaults() },
                        onEnableOverride = { viewModel.enablePlaylistOverride() }
                    )
                }

                item {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }

                item {
                    TransitionModeSection(
                        selected = displayedSettings.mode,
                        onModeSelected = viewModel::updateMode
                    )
                }

                item {
                    AnimatedVisibility(
                        visible = isCrossfadeEnabled,
                        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                            fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                        exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                            fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            TransitionDurationSection(
                                settings = displayedSettings,
                                onDurationChange = viewModel::updateDuration
                            )

                            TransitionCurvesSection(
                                settings = displayedSettings,
                                onCurveInSelected = viewModel::updateCurveIn,
                                onCurveOutSelected = viewModel::updateCurveOut
                            )
                        }
                    }
                }
            }
        }

        CollapsibleCommonTopBar(
            title = stringResource(
                if (isPlaylistScope) R.string.presentation_batch_d_transition_title_playlist_rules
                else R.string.presentation_batch_d_transition_title_global
            ),
            collapseFraction = topBarState.collapseFraction,
            headerHeight = topBarHeight,
            onBackClick = { navController.navigateUp() },
            // Keeps the collapsed title clear of the save button.
            collapsedTitleEndPadding = 68.dp,
            actions = {
                FilledTonalIconButton(
                    onClick = { viewModel.saveSettings() },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.padding(end = 12.dp),
                    enabled = !uiState.isLoading,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = stringResource(R.string.presentation_batch_d_transition_save_cd))
                }
            }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(LocalScreenSideMargins.current)
                .navigationBarsPadding()
                .padding(bottom = if (isMiniPlayerVisible) MiniPlayerHeight + MiniPlayerBottomSpacer else 0.dp)
        )
    }
}

@Composable
private fun TransitionSummaryCard(
    isPlaylistScope: Boolean,
    hasCustomRule: Boolean,
    followingGlobal: Boolean,
    onResetToGlobal: () -> Unit,
    onEnableOverride: () -> Unit
) {
    ExpressiveSettingsGroup {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(SegmentedRowCorner),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesomeMotion,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.presentation_batch_d_transition_active_status),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = when {
                            !isPlaylistScope -> stringResource(R.string.presentation_batch_d_transition_status_global_default)
                            followingGlobal -> stringResource(R.string.presentation_batch_d_transition_status_following_global)
                            hasCustomRule -> stringResource(R.string.presentation_batch_d_transition_status_custom_override)
                            else -> stringResource(R.string.presentation_batch_d_transition_status_playlist_default)
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }

        if (isPlaylistScope) {
            Spacer(Modifier.height(SegmentedRowGap))
            SwitchSettingItem(
                title = stringResource(R.string.presentation_batch_d_transition_custom_override_title),
                subtitle = stringResource(R.string.presentation_batch_d_transition_custom_override_body),
                checked = !followingGlobal,
                onCheckedChange = { isEnabled -> if (isEnabled) onEnableOverride() else onResetToGlobal() }
            )
        }
    }
}

@Composable
private fun TransitionModeSection(
    selected: TransitionMode,
    onModeSelected: (TransitionMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(stringResource(R.string.presentation_batch_d_transition_style_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.presentation_batch_d_transition_style_subtitle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        ExpressiveMorphingToggle(
            options = remember { persistentListOf(TransitionMode.NONE, TransitionMode.OVERLAP) },
            selectedOption = selected,
            onOptionSelected = onModeSelected
        )
    }
}

@Composable
private fun ExpressiveMorphingToggle(
    options: ImmutableList<TransitionMode>,
    selectedOption: TransitionMode,
    onOptionSelected: (TransitionMode) -> Unit
) {
    val selectedIndex = if (selectedOption == TransitionMode.OVERLAP) 1 else 0
    val shape = CircleShape
    val crossfadeLabel = stringResource(R.string.presentation_batch_d_transition_mode_crossfade)
    val noneLabel = stringResource(R.string.presentation_batch_d_transition_mode_none)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(4.dp)
    ) {
        val maxWidth = maxWidth
        val indicatorWidth = maxWidth / 2

        val indicatorOffsetState = animateDpAsState(
            targetValue = if (selectedIndex == 1) indicatorWidth else 0.dp,
            animationSpec = tween(durationMillis = 300),
            label = "offset"
        )

        Box(
            modifier = Modifier
                .width(indicatorWidth)
                .fillMaxSize()
                .offset { androidx.compose.ui.unit.IntOffset(indicatorOffsetState.value.roundToPx(), 0) }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEach { mode ->
                val isSelected = selectedOption == mode
                val title = if (mode == TransitionMode.OVERLAP) crossfadeLabel else noneLabel

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(CircleShape)
                        .clickable { onOptionSelected(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected)
                            MaterialTheme.colorScheme.onSecondaryContainer
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}


@Composable
private fun TransitionDurationSection(
    settings: TransitionSettings,
    onDurationChange: (Int) -> Unit
) {
    val durationInSeconds = (settings.durationMs / 1000f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(SegmentedGroupCorner))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Text(stringResource(R.string.presentation_batch_d_transition_duration_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.presentation_batch_d_transition_duration_subtitle_format, durationInSeconds),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FilledIconButton(
                onClick = { onDurationChange(TransitionSettings().durationMs) },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.presentation_batch_d_transition_reset_cd))
            }
        }

        CrossfadeVisualizer(durationMs = settings.durationMs)

        Slider(
            state = rememberSyncedSliderState(
                value = settings.durationMs.toFloat(),
                steps = 11,
                valueRange = 0f..12000f
            ),
            onValueChange = {
                val snappedMs = ((it / 1000f).roundToInt() * 1000).coerceIn(0, 12000)
                onDurationChange(snappedMs)
            },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(height = 36.dp, width = 8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        )
    }
}

@Composable
private fun CrossfadeVisualizer(durationMs: Int) {
    val maxDuration = 12000f
    val normalized = durationMs.coerceIn(0, 12000)
    val overlapFactor by animateFloatAsState(targetValue = normalized / maxDuration, label = "width")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.presentation_batch_d_transition_visualizer_current),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            Text(
                stringResource(R.string.presentation_batch_d_transition_visualizer_next),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                        )
                ) {
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                        )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth(0.1f + (overlapFactor * 0.4f))
                    .background(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                    .height(32.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f),
                                shape = AbsoluteSmoothCornerShape(
                                    cornerRadiusTR = 0.dp,
                                    smoothnessAsPercentTL = 60,
                                    cornerRadiusTL = 50.dp,
                                    smoothnessAsPercentTR = 60,
                                    cornerRadiusBR = 0.dp,
                                    smoothnessAsPercentBL = 60,
                                    cornerRadiusBL = 50.dp,
                                    smoothnessAsPercentBR = 60
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(
                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f),
                                shape = AbsoluteSmoothCornerShape(
                                    cornerRadiusTR = 50.dp,
                                    smoothnessAsPercentTL = 60,
                                    cornerRadiusTL = 0.dp,
                                    smoothnessAsPercentTR = 60,
                                    cornerRadiusBR = 50.dp,
                                    smoothnessAsPercentBL = 60,
                                    cornerRadiusBL = 0.dp,
                                    smoothnessAsPercentBR = 60
                                )
                            )
                    )
                }
                Icon(
                    Icons.Rounded.AutoAwesomeMotion,
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Text(
            text = stringResource(
                R.string.presentation_batch_d_transition_overlap_explanation_format,
                (durationMs / 1000f).roundToInt()
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TransitionCurvesSection(
    settings: TransitionSettings,
    onCurveInSelected: (Curve) -> Unit,
    onCurveOutSelected: (Curve) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(stringResource(R.string.presentation_batch_d_transition_curves_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.presentation_batch_d_transition_curves_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            CurveSelectionColumn(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.presentation_batch_d_transition_fade_out),
                selected = settings.curveOut,
                onCurveSelected = onCurveOutSelected,
                activeColor = MaterialTheme.colorScheme.tertiaryContainer,
                onActiveColor = MaterialTheme.colorScheme.onTertiaryContainer
            )
            CurveSelectionColumn(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.presentation_batch_d_transition_fade_in),
                selected = settings.curveIn,
                onCurveSelected = onCurveInSelected,
                activeColor = MaterialTheme.colorScheme.secondaryContainer,
                onActiveColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun CurveSelectionColumn(
    modifier: Modifier,
    title: String,
    selected: Curve,
    onCurveSelected: (Curve) -> Unit,
    activeColor: Color,
    onActiveColor: Color
) {
    ElevatedCard(
        modifier = modifier,
        shape = RoundedCornerShape(SegmentedGroupCorner),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 8.dp, bottom = 12.dp, top = 4.dp)
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Curve.entries.forEach { curve ->
                    val isSelected = selected == curve

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) activeColor else Color.Transparent)
                            .clickable { onCurveSelected(curve) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = curve.name.lowercase().replaceFirstChar { it.titlecase() },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) onActiveColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (isSelected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = onActiveColor,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}