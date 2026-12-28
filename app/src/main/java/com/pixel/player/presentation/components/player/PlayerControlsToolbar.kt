package com.pixel.player.presentation.components.player

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Constraints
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

/**
 * One secondary player control. A click on a toggle switches [checked]; any other control opens
 * something, and [checked] only lights it up while what it opens is on.
 */
@Immutable
internal class PlayerToolbarAction(
    val icon: Painter,
    val label: String,
    val isToggle: Boolean,
    val checked: Boolean,
    val checkedContainerColor: Color,
    val checkedContentColor: Color,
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
        PlayerToolbarButton.VISUALIZER -> R.string.visualizer_title
        PlayerToolbarButton.ADD_TO_PLAYLIST -> R.string.cd_add_to_playlist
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
    PlayerToolbarButton.VISUALIZER -> rememberVectorPainter(Icons.Rounded.BubbleChart)
    PlayerToolbarButton.ADD_TO_PLAYLIST -> rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd)
}

/**
 * The player's secondary controls as a Material 3 Expressive connected button group
 * (Metrolist's player toolbar): buttons whose shape morphs when checked or pressed,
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
    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val gapPx = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val toolbar = computeToolbarLayout(
            availableWidthPx = constraints.maxWidth,
            buttonCount = actions.size,
            hasMenuItems = menuActions.isNotEmpty(),
            gapPx = gapPx,
            minItemWidthPx = ToolbarMinItemWidth.roundToPx(),
            maxItemWidthPx = ToolbarMaxItemWidth.roundToPx()
        )
        // The buttons are told how many fit but not how wide they are, so a pane that is being
        // resized only measures them again.
        val buttons = subcompose(Unit) {
            ToolbarButtons(
                actions = actions,
                menuActions = menuActions,
                visibleCount = toolbar.visibleCount,
                slotCount = toolbar.slotCount,
                containerColor = containerColor,
                contentColor = contentColor
            )
        }
        val height = ToolbarHeight.roundToPx()
        val buttonConstraints = Constraints.fixed(toolbar.itemWidthPx.coerceAtLeast(0), height)
        val placeables = buttons.map { it.measure(buttonConstraints) }
        val step = toolbar.itemWidthPx + gapPx
        layout(constraints.maxWidth, height) {
            val start = (constraints.maxWidth - (placeables.size * step - gapPx)) / 2
            placeables.forEachIndexed { index, button -> button.placeRelative(start + index * step, 0) }
        }
    }
}

/** The [visibleCount] first [actions] and, if anything is left over, the menu button. */
@Composable
private fun ToolbarButtons(
    actions: ImmutableList<PlayerToolbarAction>,
    menuActions: ImmutableList<PlayerToolbarAction>,
    visibleCount: Int,
    slotCount: Int,
    containerColor: Color,
    contentColor: Color
) {
    for (index in 0 until visibleCount) {
        val action = actions[index]
        ToolbarButton(
            icon = action.icon,
            label = action.label,
            isToggle = action.isToggle,
            checked = action.checked,
            shapes = toolbarShapes(index, slotCount),
            containerColor = containerColor,
            contentColor = contentColor,
            checkedContainerColor = action.checkedContainerColor,
            checkedContentColor = action.checkedContentColor,
            onClick = action.onClick
        )
    }
    val inMenu = actions.drop(visibleCount) + menuActions
    if (inMenu.isNotEmpty()) {
        ToolbarMenuButton(
            actions = inMenu,
            shapes = toolbarShapes(visibleCount, slotCount),
            containerColor = containerColor,
            contentColor = contentColor
        )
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
    isToggle: Boolean,
    checked: Boolean,
    shapes: ToggleButtonShapes,
    containerColor: Color,
    contentColor: Color,
    checkedContainerColor: Color,
    checkedContentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isToggle) {
        ToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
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
            ToolbarIcon(icon)
        }
    } else {
        val stateOn = stringResource(R.string.a11y_toggle_on)
        Button(
            onClick = onClick,
            shapes = ButtonShapes(
                shape = if (checked) shapes.checkedShape else shapes.shape,
                pressedShape = shapes.pressedShape
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (checked) checkedContainerColor else containerColor,
                contentColor = if (checked) checkedContentColor else contentColor
            ),
            elevation = null,
            contentPadding = PaddingValues(0.dp),
            modifier = modifier.semantics {
                contentDescription = label
                if (checked) stateDescription = stateOn
            }
        ) {
            ToolbarIcon(icon)
        }
    }
}

@Composable
private fun ToolbarIcon(icon: Painter) {
    Icon(
        painter = icon,
        contentDescription = null,
        modifier = Modifier.size(24.dp)
    )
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
            isToggle = false,
            checked = activeAction != null,
            shapes = shapes,
            containerColor = containerColor,
            contentColor = contentColor,
            checkedContainerColor = activeAction?.checkedContainerColor ?: containerColor,
            checkedContentColor = activeAction?.checkedContentColor ?: contentColor,
            onClick = { isMenuOpen = true },
            modifier = Modifier.fillMaxSize()
        )
        PlayerSheetTheme {
            DropdownMenuPopup(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
                    val stateOn = stringResource(R.string.a11y_toggle_on)
                    actions.forEachIndexed { index, action ->
                        DropdownMenuItem(
                            onClick = {
                                isMenuOpen = false
                                action.onClick()
                            },
                            text = { Text(action.label) },
                            shape = MenuDefaults.itemShape(index = index, count = actions.size).shape,
                            modifier = Modifier.semantics {
                                if (action.isToggle) {
                                    toggleableState = ToggleableState(action.checked)
                                } else if (action.checked) {
                                    stateDescription = stateOn
                                }
                            },
                            leadingIcon = { Icon(action.icon, contentDescription = null) },
                            trailingContent = if (action.checked) {
                                { Icon(Icons.Rounded.Check, contentDescription = null) }
                            } else {
                                null
                            }
                        )
                    }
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

/** Gives a menu, pane or sheet of the player the colours of the playing album. */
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
