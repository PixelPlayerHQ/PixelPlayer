package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.CollageMotion
import com.lostf1sh.pixelplayeross.data.preferences.CollagePattern
import com.lostf1sh.pixelplayeross.data.preferences.CollageSpacing
import com.lostf1sh.pixelplayeross.presentation.components.CollageContent
import com.lostf1sh.pixelplayeross.presentation.components.CollapsibleCommonTopBar
import com.lostf1sh.pixelplayeross.presentation.components.ConnectedToggleButtonRow
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.collage.CollageLayouts
import com.lostf1sh.pixelplayeross.presentation.components.collage.CollageShapes
import com.lostf1sh.pixelplayeross.presentation.components.collage.collagePlaceholderColors
import com.lostf1sh.pixelplayeross.presentation.components.collage.homeCollageHeight
import com.lostf1sh.pixelplayeross.presentation.components.collage.homeCollagePadding
import com.lostf1sh.pixelplayeross.presentation.components.collage.homeCollageWidth
import com.lostf1sh.pixelplayeross.presentation.settings.search.LocalSettingsHighlightTarget
import com.lostf1sh.pixelplayeross.presentation.settings.search.settingHighlight
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SettingsViewModel
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val PreviewMaxHeight = 224.dp
private val StyleTileMinWidth = 96.dp

/**
 * Everything about the Your Mix collage on one page: the style, how it moves, and how much room
 * sits between shapes. The preview is the real collage (the same stage Home uses, at Home's
 * proportions) and stays pinned while the options scroll beneath it. Choices apply at once.
 */
@Composable
fun CollageSettingsScreen(
    onBackClick: () -> Unit,
    highlightKey: String? = null,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val pattern = uiState.collagePattern
    val motion = uiState.collageMotion
    val spacing = uiState.collageSpacing
    val colors = MaterialTheme.colorScheme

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

    // The sections live in separate lazy items, so bring the target's item into composition
    // first; the row then scrolls itself clear of the bars. Skipped once the highlight was
    // consumed, so returning here or rotating does not scroll again.
    val highlightPending = LocalSettingsHighlightTarget.current != null
    LaunchedEffect(highlightKey) {
        if (highlightPending && !highlightKey.isNullOrBlank()) {
            delay(200)
            val targetIndex = when (highlightKey) {
                "item_collage_motion" -> 1
                "item_collage_spacing" -> 2
                "item_appearance_collage_auto_rotate" -> 3
                else -> 0
            }
            lazyListState.animateScrollToItem(targetIndex)
        }
    }

    val motionLabels = CollageMotion.entries.map { stringResource(it.labelRes) }.toImmutableList()
    val spacingLabels = CollageSpacing.entries.map { stringResource(it.labelRes) }.toImmutableList()

    Box(modifier = Modifier.fillMaxSize().nestedScroll(nestedScrollConnection)) {
        val currentTopBarHeight = with(density) { topBarHeight.value.toDp() }
        Column(Modifier.fillMaxSize().padding(top = currentTopBarHeight + 8.dp)) {
            CollagePreview(
                pattern = pattern,
                motion = motion,
                spacing = spacing,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(
                    top = 12.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = MiniPlayerHeight +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                )
            ) {
                item(key = "styles") {
                    CollageSettingsSubsection(title = stringResource(R.string.collage_settings_styles_section)) {
                        CollageStyleGrid(
                            selected = pattern,
                            onSelect = settingsViewModel::setCollagePattern,
                            modifier = Modifier.settingHighlight("item_collage_style", highlightKey),
                        )
                    }
                }

                item(key = "motion") {
                    CollageSettingsSubsection(title = stringResource(R.string.collage_settings_motion_section)) {
                        CollageChoiceCard(
                            summary = stringResource(R.string.collage_motion_summary),
                            modifier = Modifier.settingHighlight("item_collage_motion", highlightKey),
                        ) {
                            ConnectedToggleButtonRow(
                                labels = motionLabels,
                                selectedIndex = motion.ordinal,
                                onSelect = { settingsViewModel.setCollageMotion(CollageMotion.entries[it]) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                item(key = "spacing") {
                    // Classic keeps its own fixed layout, so spacing has nothing to act on there.
                    val fixedLayout = !pattern.isShapePattern
                    CollageSettingsSubsection(title = stringResource(R.string.collage_settings_spacing_section)) {
                        CollageChoiceCard(
                            summary = stringResource(
                                if (fixedLayout) R.string.collage_settings_classic_note else R.string.collage_spacing_summary
                            ),
                            modifier = Modifier.settingHighlight("item_collage_spacing", highlightKey),
                        ) {
                            Box {
                                ConnectedToggleButtonRow(
                                    labels = spacingLabels,
                                    selectedIndex = spacing.ordinal,
                                    onSelect = { settingsViewModel.setCollageSpacing(CollageSpacing.entries[it]) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (fixedLayout) Modifier.alpha(0.38f).clearAndSetSemantics {} else Modifier
                                        ),
                                )
                                if (fixedLayout) {
                                    Box(Modifier.matchParentSize().pointerInput(Unit) {})
                                }
                            }
                        }
                    }
                }

                item(key = "options") {
                    CollageSettingsSubsection(
                        title = stringResource(R.string.collage_settings_options_section),
                        addBottomSpace = false,
                    ) {
                        SwitchSettingItem(
                            title = stringResource(R.string.setcat_auto_rotate_patterns_title),
                            subtitle = stringResource(R.string.setcat_auto_rotate_patterns_subtitle),
                            checked = uiState.collageAutoRotate,
                            onCheckedChange = settingsViewModel::setCollageAutoRotate,
                            leadingIcon = {
                                Icon(painterResource(R.drawable.rounded_shuffle_24), null, tint = colors.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_appearance_collage_auto_rotate", highlightKey)
                        )
                    }
                    Text(
                        text = stringResource(R.string.collage_settings_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                    )
                }
            }
        }

        CollapsibleCommonTopBar(
            title = stringResource(R.string.collage_settings_title),
            collapseFraction = collapseFraction,
            headerHeight = currentTopBarHeight,
            onBackClick = onBackClick
        )
    }
}

@Composable
private fun CollageSettingsSubsection(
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

/** A settings card holding a choice control with its explanation underneath. */
@Composable
private fun CollageChoiceCard(
    summary: String,
    modifier: Modifier = Modifier,
    control: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            control()
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Every style as a tile with a drawing of its layout, in as many columns as fit. */
@Composable
private fun CollageStyleGrid(
    selected: CollagePattern,
    onSelect: (CollagePattern) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        BoxWithConstraints(Modifier.padding(8.dp)) {
            val columns = (maxWidth / StyleTileMinWidth).toInt().coerceIn(3, 6)
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CollagePattern.entries.chunked(columns).forEach { rowPatterns ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        rowPatterns.forEach { option ->
                            CollageStyleTile(
                                pattern = option,
                                picked = option == selected,
                                onClick = { onSelect(option) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - rowPatterns.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollageStyleTile(
    pattern: CollagePattern,
    picked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (picked) colors.secondaryContainer else Color.Transparent,
        contentColor = if (picked) colors.onSecondaryContainer else colors.onSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = picked, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CollageGlyph(pattern, picked, Modifier.size(56.dp))
            Text(
                text = stringResource(pattern.labelRes),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

/**
 * The collage exactly as Home draws it. It is laid out at Home's real size (same height, same
 * padding, the window's own width) and then scaled down as a whole, so every proportion, shape
 * size and gap matches; only the album art is swapped for tonal placeholders. The stage is keyed
 * on the style so choosing another replays the pieces settling into place.
 */
@Composable
private fun CollagePreview(
    pattern: CollagePattern,
    motion: CollageMotion,
    spacing: CollageSpacing,
    modifier: Modifier = Modifier,
) {
    val placeholders = collagePlaceholderColors()
    val useNavigationRail = currentWindowAdaptiveInfo().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val homeHeight = homeCollageHeight(useNavigationRail)
    val homeWidth = homeCollageWidth(LocalConfiguration.current.screenWidthDp.dp, useNavigationRail)

    val placeholder: @Composable (Int) -> Unit = { index ->
        val (fill, onFill) = placeholders[index % placeholders.size]
        Box(Modifier.fillMaxSize().background(fill), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.rounded_music_note_24),
                null,
                Modifier.fillMaxSize(0.42f),
                tint = onFill.copy(alpha = 0.78f),
            )
        }
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(28.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
            val scale = minOf(maxWidth / homeWidth, PreviewMaxHeight / homeHeight).coerceAtMost(1f)
            Box(
                Modifier
                    .clearAndSetSemantics {}
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(
                            Constraints.fixed(homeWidth.roundToPx(), homeHeight.roundToPx())
                        )
                        layout((placeable.width * scale).roundToInt(), (placeable.height * scale).roundToInt()) {
                            placeable.placeWithLayer(0, 0) {
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(0f, 0f)
                            }
                        }
                    }
            ) {
                key(pattern) {
                    CollageContent(
                        pattern = pattern,
                        motion = motion,
                        spacing = spacing,
                        height = homeHeight,
                        padding = homeCollagePadding(useNavigationRail),
                        slotContent = placeholder,
                    )
                }
            }
        }
    }
}

/**
 * A flat drawing of a style, for its choice tile and the Appearance row. Picked, it takes the
 * accent colours; otherwise it stays a quiet tonal silhouette.
 */
@Composable
private fun CollageGlyph(pattern: CollagePattern, picked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fills = if (picked) {
        listOf(colors.primary, colors.tertiary, colors.secondary)
    } else {
        listOf(
            colors.onSurfaceVariant.copy(alpha = 0.55f),
            colors.onSurfaceVariant.copy(alpha = 0.38f),
            colors.onSurfaceVariant.copy(alpha = 0.26f),
        )
    }
    Canvas(
        modifier.drawWithCache {
            val side = size.minDimension
            val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)
            val pieces = if (pattern.isShapePattern) {
                CollageLayouts.slotsFor(pattern).map { slot ->
                    val w = side * slot.w * GlyphShrink
                    val h = side * slot.h * GlyphShrink
                    CollageShapes.path(slot.shape, Size(w, h)) to
                        origin + Offset(side * slot.cx - w / 2f, side * slot.cy - h / 2f)
                }
            } else {
                emptyList()
            }
            onDrawBehind {
                if (pattern.isShapePattern) {
                    pieces.forEachIndexed { i, (path, at) ->
                        translate(at.x, at.y) { drawPath(path, fills[i % fills.size]) }
                    }
                } else {
                    drawClassicGlyph(origin, side, fills)
                }
            }
        }
    ) {}
}

private const val GlyphShrink = 0.9f

private fun DrawScope.drawClassicGlyph(origin: Offset, side: Float, fills: List<Color>) {
    fun at(x: Float, y: Float) = Offset(origin.x + side * x, origin.y + side * y)
    // The tilted pill with a circle on each side and two pieces underneath, like the layout itself.
    val pillW = side * 0.2f
    val pillH = side * 0.5f
    val pillCenter = at(0.5f, 0.38f)
    rotate(45f, pillCenter) {
        drawRoundRect(
            fills[0],
            topLeft = Offset(pillCenter.x - pillW / 2f, pillCenter.y - pillH / 2f),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillW / 2f),
        )
    }
    drawCircle(fills[1], radius = side * 0.1f, center = at(0.17f, 0.2f))
    drawCircle(fills[1], radius = side * 0.1f, center = at(0.85f, 0.6f))
    val tileCenter = at(0.22f, 0.8f)
    rotate(-20f, tileCenter) {
        drawRoundRect(
            fills[2],
            topLeft = Offset(tileCenter.x - side * 0.11f, tileCenter.y - side * 0.11f),
            size = Size(side * 0.22f, side * 0.22f),
            cornerRadius = CornerRadius(side * 0.06f),
        )
    }
    drawCircle(fills[2], radius = side * 0.14f, center = at(0.68f, 0.82f))
}

/** Appearance row that opens [CollageSettingsScreen], showing the current style and its drawing. */
@Composable
fun CollageSelectorItem(
    label: String,
    description: String,
    pattern: CollagePattern,
    onClick: () -> Unit,
    leadingIcon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 16.dp).size(24.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = CircleShape,
                ) {
                    Text(
                        text = stringResource(pattern.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            CollageGlyph(pattern, picked = true, modifier = Modifier.padding(start = 12.dp).size(48.dp))
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
