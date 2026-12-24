package com.pixel.player.presentation.components.player

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.PlayerToolbarButton
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.presentation.components.LocalMaterialTheme
import com.pixel.player.presentation.components.TimerOptionsBottomSheet
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Colours of the toolbar on the player, whose background is primaryContainer. Controls that are
 * on use the strong accent roles: the Fixed ones share the background's tone in the light theme,
 * which made a switched-on control disappear.
 */
@Immutable
internal class PlayerToolbarColors(scheme: ColorScheme) {
    val container = scheme.onPrimary
    val content = scheme.onSurface
    val primary = TransportButtonColors(scheme.primary, scheme.onPrimary)
    val secondary = TransportButtonColors(scheme.secondary, scheme.onSecondary)
    val tertiary = TransportButtonColors(scheme.tertiary, scheme.onTertiary)
}

/** One secondary player control: a toggle when it has an on state, else an action. */
@Immutable
internal class PlayerToolbarAction(
    val icon: Painter,
    val label: String,
    val checked: Boolean,
    val checkedContainerColor: Color,
    val checkedContentColor: Color,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@get:StringRes
internal val PlayerToolbarButton.labelRes: Int
    get() = when (this) {
        PlayerToolbarButton.SHUFFLE -> R.string.cd_shuffle
        PlayerToolbarButton.REPEAT -> R.string.cd_repeat
        PlayerToolbarButton.FAVORITE -> R.string.cd_favorite
        PlayerToolbarButton.LYRICS -> R.string.presentation_batch_g_player_cd_lyrics
        PlayerToolbarButton.QUEUE -> R.string.presentation_batch_g_player_cd_queue
        PlayerToolbarButton.SLEEP_TIMER -> R.string.presentation_batch_e_cd_sleep_timer
        PlayerToolbarButton.EQUALIZER -> R.string.settings_category_equalizer_title
    }

/** The button's icon while it is off. */
@Composable
internal fun PlayerToolbarButton.icon(): Painter = when (this) {
    PlayerToolbarButton.SHUFFLE -> painterResource(R.drawable.rounded_shuffle_24)
    PlayerToolbarButton.REPEAT -> painterResource(R.drawable.rounded_repeat_24)
    PlayerToolbarButton.FAVORITE -> painterResource(R.drawable.rounded_favorite_24)
    PlayerToolbarButton.LYRICS -> painterResource(R.drawable.rounded_lyrics_24)
    PlayerToolbarButton.QUEUE -> painterResource(R.drawable.rounded_queue_music_24)
    PlayerToolbarButton.SLEEP_TIMER -> rememberVectorPainter(Icons.Rounded.Timer)
    PlayerToolbarButton.EQUALIZER -> rememberVectorPainter(Icons.Rounded.GraphicEq)
}

/**
 * The player's secondary controls as a Material 3 Expressive connected button group
 * (Metrolist's player toolbar): toggle buttons whose shape morphs when checked or pressed,
 * sized to share the row. A connected group keeps its widths while pressed. [menuActions], and
 * any of [actions] that do not fit, are in the menu of the last button.
 */
@Composable
internal fun PlayerControlsToolbar(
    actions: ImmutableList<PlayerToolbarAction>,
    menuActions: ImmutableList<PlayerToolbarAction>,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    if (actions.isEmpty() && menuActions.isEmpty()) return
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val layout = remember(constraints.maxWidth, actions.size, menuActions.isEmpty(), density) {
            with(density) {
                computeToolbarLayout(
                    availableWidthPx = constraints.maxWidth,
                    buttonCount = actions.size,
                    hasMenuItems = menuActions.isNotEmpty(),
                    gapPx = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx(),
                    minItemWidthPx = ToolbarMinItemWidth.roundToPx(),
                    maxItemWidthPx = ToolbarMaxItemWidth.roundToPx()
                )
            }
        }
        val itemWidth = with(density) { layout.itemWidthPx.toDp() }
        val inMenu = actions.drop(layout.visibleCount) + menuActions
        val itemModifier = Modifier.width(itemWidth).height(ToolbarHeight)

        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (index in 0 until layout.visibleCount) {
                val action = actions[index]
                ToolbarButton(
                    icon = action.icon,
                    label = action.label,
                    checked = action.checked,
                    enabled = action.enabled,
                    shapes = toolbarShapes(index, layout.slotCount),
                    containerColor = containerColor,
                    contentColor = contentColor,
                    checkedContainerColor = action.checkedContainerColor,
                    checkedContentColor = action.checkedContentColor,
                    onClick = action.onClick,
                    modifier = itemModifier
                )
            }
            if (inMenu.isNotEmpty()) {
                ToolbarMenuButton(
                    actions = inMenu,
                    shapes = toolbarShapes(layout.visibleCount, layout.slotCount),
                    containerColor = containerColor,
                    contentColor = contentColor,
                    modifier = itemModifier
                )
            }
        }
    }
}

@Composable
private fun toolbarShapes(index: Int, slotCount: Int): ToggleButtonShapes = when {
    slotCount == 1 -> ToggleButtonDefaults.shapesFor(ToolbarHeight)
    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    index == slotCount - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

@Composable
private fun ToolbarButton(
    icon: Painter,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    shapes: ToggleButtonShapes,
    containerColor: Color,
    contentColor: Color,
    checkedContainerColor: Color,
    checkedContentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        enabled = enabled,
        shapes = shapes,
        colors = ToggleButtonDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            checkedContainerColor = checkedContainerColor,
            checkedContentColor = checkedContentColor
        ),
        elevation = null,
        contentPadding = PaddingValues(0.dp),
        modifier = modifier.semantics { contentDescription = label }
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp)
        )
    }
}

/** Opens the menu of [actions]. It lights up like the first of them that is on. */
@Composable
private fun ToolbarMenuButton(
    actions: List<PlayerToolbarAction>,
    shapes: ToggleButtonShapes,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val activeAction = actions.firstOrNull { it.checked }
    // The menu is anchored to this box, so it opens at its own button.
    Box(modifier = modifier) {
        ToolbarButton(
            icon = rememberVectorPainter(Icons.Rounded.MoreHoriz),
            label = stringResource(R.string.presentation_batch_b_more_options),
            checked = activeAction != null,
            enabled = true,
            shapes = shapes,
            containerColor = containerColor,
            contentColor = contentColor,
            checkedContainerColor = activeAction?.checkedContainerColor ?: containerColor,
            checkedContentColor = activeAction?.checkedContentColor ?: contentColor,
            onClick = { isMenuOpen = true },
            modifier = Modifier.fillMaxSize()
        )
        DropdownMenuPopup(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
                actions.forEachIndexed { index, action ->
                    DropdownMenuItem(
                        onClick = {
                            isMenuOpen = false
                            action.onClick()
                        },
                        text = { Text(action.label) },
                        shape = MenuDefaults.itemShape(index = index, count = actions.size).shape,
                        leadingIcon = { Icon(action.icon, contentDescription = null) },
                        trailingContent = if (action.checked) {
                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        enabled = action.enabled
                    )
                }
            }
        }
    }
}

/**
 * How many buttons show in the row, how many places they and the menu button take, and how wide
 * each place is.
 */
internal data class ToolbarLayout(val visibleCount: Int, val slotCount: Int, val itemWidthPx: Int)

/**
 * Fits [buttonCount] buttons of at least [minItemWidthPx] into the row. When they do not all fit,
 * or [hasMenuItems], the last place goes to the menu button. All places share the width, up to
 * [maxItemWidthPx] each.
 */
internal fun computeToolbarLayout(
    availableWidthPx: Int,
    buttonCount: Int,
    hasMenuItems: Boolean,
    gapPx: Int,
    minItemWidthPx: Int,
    maxItemWidthPx: Int
): ToolbarLayout {
    val placesThatFit = ((availableWidthPx + gapPx) / (minItemWidthPx + gapPx)).coerceAtLeast(1)
    val hasMenuButton = hasMenuItems || buttonCount > placesThatFit
    val visibleCount = if (hasMenuButton) buttonCount.coerceAtMost(placesThatFit - 1) else buttonCount
    val slotCount = visibleCount + if (hasMenuButton) 1 else 0
    if (slotCount == 0) return ToolbarLayout(visibleCount = 0, slotCount = 0, itemWidthPx = minItemWidthPx)
    val width = (availableWidthPx - (slotCount - 1) * gapPx) / slotCount
    return ToolbarLayout(visibleCount, slotCount, width.coerceAtMost(maxItemWidthPx))
}

private val ToolbarHeight = 52.dp
private val ToolbarMinItemWidth = 48.dp
private val ToolbarMaxItemWidth = 72.dp

/** Gives a sheet opened from the player the colours of the playing album. */
@Composable
internal fun PlayerSheetTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LocalMaterialTheme.current, content = content)
}

/** The sleep timer sheet of the player; its countdown is collected only while shown. */
@Composable
internal fun PlayerSleepTimerSheet(
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    val durationTimer by playerViewModel.activeDurationTimer.collectAsStateWithLifecycle()
    val playCount by playerViewModel.playCount.collectAsStateWithLifecycle()
    val isEndOfTrackTimerActive by playerViewModel.isEndOfTrackTimerActive.collectAsStateWithLifecycle()
    val isLiveStation by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { RadioStationMedia.isStation(it.currentSong?.id) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    PlayerSheetTheme {
        TimerOptionsBottomSheet(
            durationTimer = durationTimer,
            isEndOfTrackTimerActive = isEndOfTrackTimerActive,
            playCount = playCount,
            isLiveStation = isLiveStation,
            onDismiss = onDismiss,
            onStartTimer = { minutes -> playerViewModel.setSleepTimer(minutes) },
            onPauseTimer = playerViewModel::pauseSleepTimer,
            onResumeTimer = playerViewModel::resumeSleepTimer,
            onExtendTimer = playerViewModel::extendSleepTimer,
            onCancelTimer = { playerViewModel.cancelSleepTimer() },
            onSetEndOfTrackTimer = { enable -> playerViewModel.setEndOfTrackTimer(enable) },
            onPlayCounter = { count -> playerViewModel.playCounted(count) },
            onCancelCountedPlay = { playerViewModel.cancelCountedPlay() },
        )
    }
}
