package com.pixel.player.presentation.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.MainNavItems
import com.pixel.player.R
import com.pixel.player.data.preferences.DEFAULT_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.MAX_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.MIN_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.data.preferences.sanitizeNavBarCornerRadius
import com.pixel.player.presentation.components.ButtonLabel
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.ExpressiveNavBarDockedHeight
import com.pixel.player.presentation.components.ExpressiveNavBarHeight
import com.pixel.player.presentation.components.ExpressiveNavBarMiniPlayerDrop
import com.pixel.player.presentation.components.ExpressiveNavBarMiniPlayerShift
import com.pixel.player.presentation.components.ExpressiveNavBarSideGap
import com.pixel.player.presentation.components.ExpressiveNavigationItems
import com.pixel.player.presentation.components.MiniPlayerBottomSpacer
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.NavBarCollapseMode
import com.pixel.player.presentation.components.NavBarDock
import com.pixel.player.presentation.components.NavBarLabelMinFontSize
import com.pixel.player.presentation.components.expressiveNavBarBounds
import com.pixel.player.presentation.components.rememberNavBarDock
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.sliderSemantics
import com.pixel.player.presentation.components.resolveNavBarBottomGap
import com.pixel.player.presentation.components.resolveNavBarContentHeight
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.sanitizeNavigationBarBottomInset
import com.pixel.player.presentation.components.scoped.collapsedCardSidePadding
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.presentation.viewmodel.ExpressiveNavBarSettingsViewModel
import com.pixel.player.presentation.viewmodel.SettingsViewModel
import kotlin.math.roundToInt
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** Stable keys: these are the persisted `nav_bar_style` values. */
private val navBarStyleOptions = listOf(NavBarStyle.DEFAULT, NavBarStyle.FULL_WIDTH, NavBarStyle.EXPRESSIVE)

/** Extra fade above the preview, so the list slides under it instead of being cut off. */
private val PreviewScrimFade = 36.dp

@Composable
private fun navBarStyleName(key: String): String = stringResource(
    when (key) {
        NavBarStyle.FULL_WIDTH -> R.string.setcat_navbar_style_full_width
        NavBarStyle.EXPRESSIVE -> R.string.nav_expressive_name
        else -> R.string.setcat_navbar_style_default
    }
)

@Composable
private fun navBarStyleDescription(key: String): String = stringResource(
    when (key) {
        NavBarStyle.FULL_WIDTH -> R.string.navbar_style_settings_full_width_description
        NavBarStyle.EXPRESSIVE -> R.string.nav_expressive_description
        else -> R.string.navbar_style_settings_default_description
    }
)

/**
 * Picks the navigation bar style, compact mode and corner radius, and for the expressive style when
 * it collapses. Its preview collapses while this list scrolls, as the bar does in the app.
 *
 * The preview is the bar itself, drawn where the real one lives: flush with the bottom of this
 * screen, above the system inset, at its real size. That is what makes the radius adjustable
 * against the physical corners of the device. Nothing is written until Apply, so every
 * combination can be tried first.
 */
@Composable
fun NavBarStyleSettingsScreen(
    onBackClick: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    expressiveViewModel: ExpressiveNavBarSettingsViewModel = hiltViewModel(),
    highlightKey: String? = null,
) {
    val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val appliedExpressive by expressiveViewModel.preferences.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    val haptic: (Int) -> Unit = { performAppCompatHapticFeedback(view, appHapticsConfig, it) }

    val appliedStyle = state.navBarStyle
    val appliedCompact = state.navBarCompactMode
    val appliedRadius = sanitizeNavBarCornerRadius(state.navBarCornerRadius)

    var pendingStyle by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCompact by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pendingRadius by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingCollapseOnScroll by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pendingAlwaysCollapsed by rememberSaveable { mutableStateOf<Boolean?>(null) }

    // A pick that has landed in the settings stops being a draft, so later changes made
    // elsewhere show up here instead of being shadowed.
    LaunchedEffect(appliedStyle) { if (pendingStyle == appliedStyle) pendingStyle = null }
    LaunchedEffect(appliedCompact) { if (pendingCompact == appliedCompact) pendingCompact = null }
    LaunchedEffect(appliedRadius) { if (pendingRadius == appliedRadius) pendingRadius = null }
    LaunchedEffect(appliedExpressive) {
        if (pendingCollapseOnScroll == appliedExpressive.collapseOnScroll) pendingCollapseOnScroll = null
        if (pendingAlwaysCollapsed == appliedExpressive.alwaysCollapsed) pendingAlwaysCollapsed = null
    }

    val style = pendingStyle ?: appliedStyle
    val compact = pendingCompact ?: appliedCompact
    val radius = pendingRadius ?: appliedRadius
    val expressive = appliedExpressive.copy(
        collapseOnScroll = pendingCollapseOnScroll ?: appliedExpressive.collapseOnScroll,
        alwaysCollapsed = pendingAlwaysCollapsed ?: appliedExpressive.alwaysCollapsed
    )
    val hasChanges = style != appliedStyle || compact != appliedCompact || radius != appliedRadius ||
        expressive != appliedExpressive
    val dock = rememberNavBarDock(NavBarCollapseMode.of(style, expressive), animatesModeChanges = true)
    val dockScrollConnection = remember(dock) { dock.scrollConnection { true } }

    var previewTab by rememberSaveable { mutableIntStateOf(0) }

    val onApply: () -> Unit = {
        if (style != appliedStyle) settingsViewModel.setNavBarStyle(style)
        if (compact != appliedCompact) settingsViewModel.setNavBarCompactMode(compact)
        if (radius != appliedRadius) settingsViewModel.setNavBarCornerRadius(radius)
        if (expressive != appliedExpressive) expressiveViewModel.setPreferences(expressive)
        haptic(HapticFeedbackConstantsCompat.CONFIRM)
    }

    val density = LocalDensity.current
    val lazyListState = rememberLazyListState()

    // The preview stack (mini player + bar) is measured, so the list always clears it and the
    // Apply button rides just above it whatever style or inset is in play.
    var previewStackPx by remember { mutableIntStateOf(0) }
    val previewStackHeight = with(density) { previewStackPx.toDp() }
    val pageColor = colors.background

    CollapsibleTopBarScreen(
        title = stringResource(R.string.setcat_navbar_style_label),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .then(if (dockScrollConnection != null) Modifier.nestedScroll(dockScrollConnection) else Modifier)
                .fillMaxSize(),
            contentPadding = screenContentPadding(
                start = 16.dp,
                end = 16.dp,
                topBar = topBar,
                top = 8.dp,
                bottom = previewStackHeight + 96.dp
            )
        ) {
            // One item: the search highlight scrolls with bringIntoView, which needs the row
            // below the fold to be composed already.
            item(key = "content") {
                Column {
                    NavBarSectionHeader(stringResource(R.string.navbar_style_settings_styles_section))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .settingHighlight(
                                itemKey = "item_appearance_navbar_style",
                                highlightKey = highlightKey,
                                shape = RoundedCornerShape(24.dp)
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        navBarStyleOptions.forEachIndexed { index, key ->
                            NavBarStyleChoiceRow(
                                name = navBarStyleName(key),
                                description = navBarStyleDescription(key),
                                isFirst = index == 0,
                                isLast = index == navBarStyleOptions.lastIndex,
                                picked = key == style,
                                onClick = {
                                    if (key != style) haptic(HapticFeedbackConstantsCompat.SEGMENT_TICK)
                                    pendingStyle = key
                                }
                            ) {
                                NavBarStyleGlyph(key, colors, Modifier.fillMaxSize())
                            }
                        }
                    }

                    NavBarSectionHeader(stringResource(R.string.navbar_style_settings_options_section))
                    Column(
                        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        SwitchSettingItem(
                            title = stringResource(R.string.setcat_compact_mode_title),
                            subtitle = stringResource(R.string.setcat_compact_mode_subtitle),
                            checked = compact,
                            onCheckedChange = { pendingCompact = it },
                            // The expressive bar has one height.
                            enabled = style != NavBarStyle.EXPRESSIVE,
                            leadingIcon = {
                                Icon(painterResource(R.drawable.rounded_view_week_24), null, tint = colors.secondary)
                            },
                            modifier = Modifier.settingHighlight("item_appearance_navbar_compact", highlightKey)
                        )
                        if (style == NavBarStyle.EXPRESSIVE) {
                            SwitchSettingItem(
                                title = stringResource(R.string.nav_expressive_collapse_title),
                                subtitle = stringResource(R.string.nav_expressive_collapse_subtitle),
                                checked = expressive.collapseOnScroll,
                                onCheckedChange = { pendingCollapseOnScroll = it },
                                enabled = !expressive.alwaysCollapsed,
                                leadingIcon = {
                                    Icon(Icons.Rounded.KeyboardDoubleArrowDown, null, tint = colors.secondary)
                                }
                            )
                            SwitchSettingItem(
                                title = stringResource(R.string.nav_expressive_always_title),
                                subtitle = stringResource(R.string.nav_expressive_always_subtitle),
                                checked = expressive.alwaysCollapsed,
                                onCheckedChange = { pendingAlwaysCollapsed = it },
                                leadingIcon = {
                                    Icon(Icons.Rounded.UnfoldLess, null, tint = colors.secondary)
                                }
                            )
                        }
                        NavBarRadiusSliderItem(
                            radius = radius,
                            onRadiusChange = { pendingRadius = it },
                            onReset = {
                                haptic(HapticFeedbackConstantsCompat.GESTURE_START)
                                pendingRadius = DEFAULT_NAV_BAR_CORNER_RADIUS
                            },
                            modifier = Modifier.settingHighlight("item_appearance_navbar_corner", highlightKey)
                        )
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        Text(
                            stringResource(R.string.navbar_style_settings_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // The list fades out behind the preview, down to the physical screen edge.
        if (previewStackPx > 0) {
            val scrimHeight = previewStackHeight + PreviewScrimFade
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(scrimHeight)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to pageColor.copy(alpha = 0f),
                                (PreviewScrimFade / scrimHeight) to pageColor,
                                1f to pageColor
                            )
                        )
                    )
                    // Taps on the faded strip must not reach the rows sliding under it.
                    .pointerInput(Unit) { detectTapGestures { } }
            )
        }

        NavBarApplyButton(
            hasChanges = hasChanges,
            onApply = onApply,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(LocalScreenSideMargins.current)
                .padding(end = 16.dp, bottom = previewStackHeight + 12.dp)
        )

        val onSelectPreviewTab: (Int) -> Unit = {
            if (it != previewTab) haptic(HapticFeedbackConstantsCompat.SEGMENT_TICK)
            previewTab = it
        }
        AnimatedContent(
            targetState = style == NavBarStyle.EXPRESSIVE,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            contentAlignment = Alignment.BottomCenter,
            label = "previewStack",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(LocalScreenSideMargins.current)
                .onSizeChanged { previewStackPx = it.height }
        ) { isExpressive ->
            if (isExpressive) {
                ExpressiveNavBarLivePreview(
                    dock = dock,
                    cornerRadius = radius,
                    selectedTab = previewTab,
                    onSelectTab = onSelectPreviewTab
                )
            } else {
                NavBarLivePreview(
                    // Only shown while it fades out then.
                    style = if (style == NavBarStyle.EXPRESSIVE) NavBarStyle.DEFAULT else style,
                    compact = compact,
                    cornerRadius = radius,
                    smoothCorners = state.useSmoothCorners,
                    selectedTab = previewTab,
                    onSelectTab = onSelectPreviewTab
                )
            }
        }
    }
}

@Composable
private fun NavBarSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp)
    )
}

/** One style option: its glyph, name and description, filled with the primary container when picked. */
@Composable
private fun NavBarStyleChoiceRow(
    name: String,
    description: String,
    isFirst: Boolean,
    isLast: Boolean,
    picked: Boolean,
    onClick: () -> Unit,
    visual: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val outer = 24.dp
    val inner = 10.dp
    val shape = RoundedCornerShape(
        topStart = if (isFirst) outer else inner,
        topEnd = if (isFirst) outer else inner,
        bottomStart = if (isLast) outer else inner,
        bottomEnd = if (isLast) outer else inner,
    )
    val container by animateColorAsState(
        if (picked) colors.primaryContainer else colors.surfaceContainer, label = "navBarChoiceContainer"
    )
    val content by animateColorAsState(
        if (picked) colors.onPrimaryContainer else colors.onSurface, label = "navBarChoiceContent"
    )
    val supporting by animateColorAsState(
        if (picked) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
        label = "navBarChoiceSupporting"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .selectable(selected = picked, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { visual() }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (picked) FontWeight.Bold else FontWeight.SemiBold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = supporting,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        AnimatedVisibility(visible = picked, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(colors.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.onPrimary)
            }
        }
    }
}

@Composable
private fun NavBarRadiusSliderItem(
    radius: Int,
    onRadiusChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Rounded.RoundedCorner, null, tint = colors.secondary)
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.presentation_batch_b_corner_radius_label),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                        )
                        Surface(
                            color = colors.secondaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.heightIn(min = 24.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.presentation_batch_b_corner_dp_format, radius),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.navbar_style_settings_corner_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
                if (radius != DEFAULT_NAV_BAR_CORNER_RADIUS) {
                    FilledTonalIconButton(
                        onClick = onReset,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer
                        ),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_reset),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Slider(
                state = rememberSyncedSliderState(
                    value = radius.toFloat(),
                    valueRange = MIN_NAV_BAR_CORNER_RADIUS.toFloat()..MAX_NAV_BAR_CORNER_RADIUS.toFloat()
                ),
                onValueChange = { onRadiusChange(it.roundToInt()) },
                modifier = Modifier.sliderSemantics(
                    name = stringResource(R.string.presentation_batch_b_corner_radius_label),
                    value = stringResource(R.string.presentation_batch_b_corner_dp_format, radius)
                )
            )
        }
    }
}

/** Apply while there is a draft; a muted, inert "Applied" once everything shown is saved. */
@Composable
private fun NavBarApplyButton(
    hasChanges: Boolean,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (hasChanges) colors.primary else colors.surfaceContainerHighest, label = "navBarApplyContainer"
    )
    val content by animateColorAsState(
        if (hasChanges) colors.onPrimary else colors.onSurfaceVariant, label = "navBarApplyContent"
    )
    ExtendedFloatingActionButton(
        onClick = { if (hasChanges) onApply() },
        containerColor = container,
        contentColor = content,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = if (hasChanges) 6.dp else 0.dp),
        icon = {
            Icon(
                Icons.Rounded.Check,
                contentDescription = stringResource(
                    if (hasChanges) R.string.navbar_style_settings_apply else R.string.navbar_style_settings_applied
                )
            )
        },
        text = {
            AnimatedContent(
                targetState = hasChanges,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "navBarApplyLabel"
            ) { pending ->
                Text(
                    stringResource(
                        if (pending) R.string.navbar_style_settings_apply else R.string.navbar_style_settings_applied
                    )
                )
            }
        },
        modifier = modifier
    )
}

private fun previewBarShape(top: Dp, bottom: Dp, smooth: Boolean): Shape =
    if (smooth) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = top, smoothnessAsPercentTL = 60,
            cornerRadiusTR = top, smoothnessAsPercentTR = 60,
            cornerRadiusBL = bottom, smoothnessAsPercentBL = 60,
            cornerRadiusBR = bottom, smoothnessAsPercentBR = 60,
        )
    } else {
        RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    }

/**
 * The bar where it really lives: the same system inset, the same side gap, the same heights and
 * the same corner rules as the app's bar, so its corners can be matched to the device's. The
 * mini player above it is a stand-in, because in the default style its top corners follow the
 * radius and the pair reads as one card.
 */
@Composable
private fun NavBarLivePreview(
    style: String,
    compact: Boolean,
    cornerRadius: Int,
    smoothCorners: Boolean,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val systemInset = sanitizeNavigationBarBottomInset(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    )
    // The app's own rule for the default style's side gap.
    val sideGap = if (systemInset > 30.dp) 14.dp else systemInset
    val radiusDp = cornerRadius.dp
    val contentHeight by animateDpAsState(resolveNavBarContentHeight(style, compact), label = "previewBarHeight")

    Column(modifier.fillMaxWidth()) {
        val miniShape = if (style == NavBarStyle.DEFAULT) {
            previewBarShape(top = radiusDp.coerceAtMost(MiniPlayerHeight / 2), bottom = 10.dp, smooth = smoothCorners)
        } else {
            RoundedCornerShape(MiniPlayerHeight / 2)
        }
        PreviewMiniPlayer(
            shape = miniShape,
            modifier = Modifier.padding(horizontal = collapsedCardSidePadding(style, sideGap))
        )
        Spacer(Modifier.height(MiniPlayerBottomSpacer))

        AnimatedContent(
            targetState = style,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "previewBar"
        ) { barStyle ->
            if (barStyle == NavBarStyle.FULL_WIDTH) {
                Surface(
                    color = colors.surfaceContainer,
                    shape = previewBarShape(top = radiusDp, bottom = 0.dp, smooth = smoothCorners),
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth().height(contentHeight + systemInset)
                ) {
                    PreviewNavItems(
                        compact = compact,
                        selectedTab = selectedTab,
                        onSelectTab = onSelectTab,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = systemInset)
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = sideGap)
                        .padding(bottom = systemInset)
                ) {
                    Surface(
                        color = colors.surfaceContainer,
                        shape = previewBarShape(top = 10.dp, bottom = radiusDp, smooth = smoothCorners),
                        shadowElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth().height(contentHeight)
                    ) {
                        PreviewNavItems(
                            compact = compact,
                            selectedTab = selectedTab,
                            onSelectTab = onSelectTab,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The expressive bar with the app's own items and motion, and the stand-in mini player that moves
 * beside it. The space for both stays as high as with the bar open.
 */
@Composable
private fun ExpressiveNavBarLivePreview(
    dock: NavBarDock,
    cornerRadius: Int,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bottomGap = resolveNavBarBottomGap(
        NavBarStyle.EXPRESSIVE,
        sanitizeNavigationBarBottomInset(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    )
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .padding(bottom = bottomGap)
            .height(MiniPlayerHeight + ExpressiveNavBarMiniPlayerDrop)
    ) {
        val openWidth = maxWidth - ExpressiveNavBarSideGap * 2
        PreviewMiniPlayer(
            shape = CircleShape,
            modifier = Modifier.layout { measurable, constraints ->
                val progress = dock.progress
                val start = (ExpressiveNavBarSideGap + ExpressiveNavBarMiniPlayerShift * progress).roundToPx()
                val width = (constraints.maxWidth - start - ExpressiveNavBarSideGap.roundToPx()).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) {
                    placeable.placeRelative(start, (ExpressiveNavBarMiniPlayerDrop * progress).roundToPx())
                }
            }
        )
        val openRadius = cornerRadius.dp.coerceAtMost(ExpressiveNavBarHeight / 2)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .expressiveNavBarBounds(dock)
                .graphicsLayer {
                    shape = RoundedCornerShape(
                        lerp(openRadius, ExpressiveNavBarDockedHeight / 2, dock.progress.coerceIn(0f, 1f))
                    )
                    clip = true
                    shadowElevation = 3.dp.toPx()
                }
        ) {
            ExpressiveNavigationItems(
                navItems = MainNavItems,
                selectedIndex = selectedTab,
                dock = dock,
                openWidth = openWidth,
                onItemClick = { index ->
                    dock.collapse.onTabPicked()
                    onSelectTab(index)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun PreviewMiniPlayer(shape: Shape, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = shape,
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth().height(MiniPlayerHeight)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.onPrimaryContainer.copy(alpha = 0.2f))
            )
            Column(
                Modifier.weight(1f).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    Modifier.fillMaxWidth(0.6f).height(10.dp).clip(CircleShape)
                        .background(colors.onPrimaryContainer.copy(alpha = 0.7f))
                )
                Box(
                    Modifier.fillMaxWidth(0.35f).height(8.dp).clip(CircleShape)
                        .background(colors.onPrimaryContainer.copy(alpha = 0.35f))
                )
            }
            Box(Modifier.size(36.dp).clip(CircleShape).background(colors.primary))
        }
    }
}

/** The app's top-level destinations as the bar draws them: indicator pill, icon, label. */
@Composable
private fun PreviewNavItems(
    compact: Boolean,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MainNavItems.forEachIndexed { index, item ->
            val selected = index == selectedTab
            val tint by animateColorAsState(
                if (selected) colors.primary else colors.onSurfaceVariant, label = "previewItemTint"
            )
            val indicator by animateColorAsState(
                if (selected) colors.secondaryContainer else Color.Transparent, label = "previewItemIndicator"
            )
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelectTab(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier
                        .size(width = 64.dp, height = 32.dp)
                        .padding(horizontal = 4.dp)
                        .background(indicator, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(
                            if (selected) item.selectedIconResId ?: item.iconResId else item.iconResId
                        ),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(24.dp)
                    )
                }
                if (!compact) {
                    ButtonLabel(
                        text = stringResource(item.labelResId),
                        style = MaterialTheme.typography.labelMedium.copy(color = tint, fontSize = 13.sp),
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        minFontSize = NavBarLabelMinFontSize,
                        modifier = Modifier.padding(start = 2.dp, top = 8.dp, end = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * A tiny phone glyph of a style, for the choice rows and the settings entry: a floating bar
 * for the default style, an edge to edge bar for full width, a pill with a selection for expressive.
 */
@Composable
private fun NavBarStyleGlyph(
    style: String,
    scheme: ColorScheme,
    modifier: Modifier = Modifier,
) {
    val ink = scheme.onPrimary
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 34.dp, height = 46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.primary)
        ) {
            Column(
                Modifier.padding(start = 5.dp, end = 5.dp, top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(Modifier.fillMaxWidth(0.6f).height(3.dp).clip(CircleShape).background(ink.copy(alpha = 0.55f)))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(3.dp)).background(ink.copy(alpha = 0.25f)))
            }
            if (style == NavBarStyle.FULL_WIDTH) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(ink.copy(alpha = 0.85f))
                )
            } else if (style == NavBarStyle.EXPRESSIVE) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, bottom = 5.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(ink.copy(alpha = 0.85f))
                        .padding(2.dp)
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(0.5f).clip(CircleShape).background(scheme.primary))
                }
            } else {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                        .height(9.dp)
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(ink.copy(alpha = 0.85f))
                )
            }
        }
    }
}

/** The Appearance entry: the current style, with its glyph, opening the style screen. */
@Composable
fun NavBarStyleSelectorItem(
    selectedStyle: String,
    onOpenScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onOpenScreen)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 16.dp).size(24.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Style, null, tint = colors.secondary)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.setcat_navbar_style_label),
                    style = settingsTitleStyle(),
                    color = colors.onSurface
                )
                Spacer(Modifier.height(SettingsTextSpacing))
                Text(
                    stringResource(R.string.setcat_navbar_style_desc),
                    style = settingsSubtitleStyle(),
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Surface(color = colors.surfaceContainerLowest, shape = CircleShape) {
                    Text(
                        text = navBarStyleName(selectedStyle),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            NavBarStyleGlyph(
                style = selectedStyle,
                scheme = colors,
                modifier = Modifier.padding(start = 12.dp).size(48.dp)
            )
        }
    }
}
