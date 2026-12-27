package com.pixel.player.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.BottomNavItem
import com.pixel.player.R
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

private val ItemIconSize = 24.dp
private val ItemLabelGap = 8.dp
private val SelectionPadding = 20.dp
private val SelectionHeight = 52.dp

/** An unselected item gets at least this much, however long the selected one's label is. */
private val ItemMinWidth = 56.dp

/** Space around the selection inside the collapsed bar. */
private val DockedSelectionInset = 6.dp

/**
 * Where the items of the expressive bar and the pill behind the selected one are, in px from the
 * start of the open bar.
 */
internal class ExpressiveNavItemsGeometry(private val count: Int) {
    val starts = FloatArray(count)
    val widths = FloatArray(count)
    private val selectionStarts = FloatArray(count)
    private val selectionEnds = FloatArray(count)

    /**
     * @param selectionWidths width of the pill for each item.
     * @param selection how far each item is selected, 0 to 1. A spring may pass both ends.
     */
    fun update(barWidth: Float, itemMinWidth: Float, selectionWidths: IntArray, selection: (Int) -> Float) {
        var used = 0f
        for (index in 0 until count) {
            widths[index] = lerp(itemMinWidth, selectionWidths[index].toFloat(), selection(index))
            used += widths[index]

            val spare = (barWidth - selectionWidths[index] - itemMinWidth * (count - 1)) / count
            selectionStarts[index] = (itemMinWidth + spare) * index + spare / 2f
            selectionEnds[index] = selectionStarts[index] + selectionWidths[index]
        }
        val spare = (barWidth - used) / count
        var start = 0f
        for (index in 0 until count) {
            widths[index] += spare
            starts[index] = start
            start += widths[index]
        }
    }

    /** Start of the pill at [position], where 0.5 is halfway between the first two items. */
    fun selectionStart(position: Float): Float = between(selectionStarts, position)

    fun selectionEnd(position: Float): Float = between(selectionEnds, position)

    private fun between(edges: FloatArray, position: Float): Float {
        if (count == 1) return edges[0]
        val index = position.toInt().coerceIn(0, count - 2)
        return lerp(edges[index], edges[index + 1], position - index)
    }
}

/**
 * Items of the expressive bar. The selected one is a pill with its icon and label side by side, the
 * others are icons. While [dock] collapses the bar, the row slides until the selected icon stands in
 * the middle of what is left and everything else fades.
 *
 * Every animation is read while laying out or drawing, so neither a new tab nor a scroll recomposes
 * the items while they move.
 *
 * @param selectedIndex -1 while no tab is known yet.
 * @param openWidth width of the open bar. The items keep it when the bar gets narrower.
 */
@Composable
internal fun ExpressiveNavigationItems(
    navItems: ImmutableList<BottomNavItem>,
    selectedIndex: Int,
    dock: NavBarDock,
    openWidth: Dp,
    onItemClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    // The first known tab is selected at once instead of sliding in from the first item.
    key(selectedIndex >= 0) {
        ExpressiveNavigationItemsContent(
            navItems, selectedIndex, dock, openWidth, onItemClick, modifier, enabled
        )
    }
}

@Composable
private fun ExpressiveNavigationItemsContent(
    navItems: ImmutableList<BottomNavItem>,
    selectedIndex: Int,
    dock: NavBarDock,
    openWidth: Dp,
    onItemClick: (Int) -> Unit,
    modifier: Modifier,
    enabled: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelLarge.copy(
        color = colors.onSecondaryContainer,
        fontWeight = FontWeight.SemiBold
    )
    val labels = navItems.map { stringResource(it.labelResId) }

    val textMeasurer = rememberTextMeasurer()
    val selectionWidths = remember(labels, labelStyle, textMeasurer, density, openWidth) {
        with(density) {
            val maxWidth = (openWidth - ItemMinWidth * (navItems.size - 1)).roundToPx()
            val widthAroundLabel = (SelectionPadding * 2 + ItemIconSize + ItemLabelGap).roundToPx()
            IntArray(labels.size) { index ->
                val label = textMeasurer.measure(labels[index], labelStyle, softWrap = false, maxLines = 1)
                (widthAroundLabel + label.size.width).coerceAtMost(maxWidth)
            }
        }
    }
    val geometry = remember(navItems.size) { ExpressiveNavItemsGeometry(navItems.size) }

    val selection = navItems.mapIndexed { index, _ ->
        animateFloatAsState(
            targetValue = if (index == selectedIndex) 1f else 0f,
            animationSpec = motion.defaultSpatialSpec(),
            visibilityThreshold = 0.002f,
            label = "NavItemSelection"
        )
    }
    // The edge in front hurries ahead of the one behind, which stretches the pill on its way.
    val startEdge = remember { Animatable(selectedIndex.toFloat()) }
    val endEdge = remember { Animatable(selectedIndex.toFloat()) }
    val leadingSpec = motion.defaultSpatialSpec<Float>()
    val trailingSpec = motion.slowSpatialSpec<Float>()
    LaunchedEffect(selectedIndex) {
        val target = selectedIndex.toFloat()
        val movesToEnd = target > endEdge.value
        launch {
            startEdge.animateTo(target, (if (movesToEnd) trailingSpec else leadingSpec).settlingWithin(0.002f))
        }
        launch {
            endEdge.animateTo(target, (if (movesToEnd) leadingSpec else trailingSpec).settlingWithin(0.002f))
        }
    }

    val hasSelection = selectedIndex >= 0
    val expandLabel = stringResource(R.string.nav_expressive_show_tabs, labels.getOrElse(selectedIndex) { "" })

    Layout(
        modifier = modifier.selectableGroup(),
        content = {
            Box(Modifier.background(colors.secondaryContainer, CircleShape))
            navItems.forEachIndexed { index, item ->
                val isSelected = index == selectedIndex
                val label = labels[index]
                Box(
                    Modifier
                        .selectable(
                            selected = isSelected,
                            interactionSource = null,
                            indication = null,
                            enabled = enabled,
                            role = Role.Tab,
                            onClick = { onItemClick(index) }
                        )
                        .semantics { contentDescription = label }
                )
                val itemSelection = selection[index]
                Icon(
                    painter = painterResource(
                        item.selectedIconResId?.takeIf { isSelected } ?: item.iconResId
                    ),
                    tint = remember(colors, itemSelection) {
                        ColorProducer {
                            lerp(
                                colors.onSurfaceVariant,
                                colors.onSecondaryContainer,
                                itemSelection.value.coerceIn(0f, 1f)
                            )
                        }
                    },
                    contentDescription = null,
                    modifier = Modifier.size(ItemIconSize)
                )
                Text(
                    text = label,
                    style = labelStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics { }
                )
            }
            Box(
                Modifier
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClick = dock.collapse::expand
                    )
                    .semantics { contentDescription = expandLabel }
            )
        }
    ) { measurables, constraints ->
        val barWidth = constraints.maxWidth
        val barHeight = constraints.maxHeight
        val docked = dock.progress
        val isCollapsed = dock.collapse.isCollapsed
        val iconSize = ItemIconSize.roundToPx()
        val labelGap = ItemLabelGap.roundToPx()
        val widthAroundLabel = (SelectionPadding * 2 + ItemIconSize + ItemLabelGap).roundToPx()

        geometry.update(openWidth.toPx(), ItemMinWidth.toPx(), selectionWidths) { selection[it].value }

        val pill = if (hasSelection) {
            val inset = DockedSelectionInset.toPx()
            val start = lerp(geometry.selectionStart(startEdge.value), inset, docked)
            val end = lerp(
                geometry.selectionEnd(endEdge.value),
                ExpressiveNavBarDockedWidth.toPx() - inset,
                docked
            )
            val height = SelectionHeight.roundToPx()
            measurables[0].measure(
                Constraints.fixed((end - start).roundToInt().coerceAtLeast(height), height)
            ) to start.roundToInt()
        } else {
            null
        }

        val count = navItems.size
        val targets = arrayOfNulls<Placeable>(count)
        val icons = arrayOfNulls<Placeable>(count)
        val itemLabels = arrayOfNulls<Placeable>(count)
        for (index in 0 until count) {
            val first = 1 + index * CHILDREN_PER_ITEM
            targets[index] = measurables[first].measure(
                Constraints.fixed(
                    geometry.widths[index].roundToInt().coerceAtLeast(0),
                    ExpressiveNavBarHeight.roundToPx()
                )
            )
            icons[index] = measurables[first + 1].measure(Constraints())
            itemLabels[index] = measurables[first + 2].measure(
                Constraints(maxWidth = (selectionWidths[index] - widthAroundLabel).coerceAtLeast(0))
            )
        }
        val expandButton = measurables.last().measure(Constraints.fixed(barWidth, barHeight))

        // Start of an item's icon in the open bar, which makes room for the label as it is selected.
        fun iconStart(index: Int): Float {
            val labelRoom = (labelGap + itemLabels[index]!!.width) * selection[index].value
            return geometry.starts[index] + (geometry.widths[index] - iconSize - labelRoom) / 2f
        }

        val slide = if (hasSelection) {
            ((ExpressiveNavBarDockedWidth.toPx() - iconSize) / 2f - iconStart(selectedIndex)) * docked
        } else {
            0f
        }
        val othersAlpha = (1f - docked * 2f).coerceIn(0f, 1f)

        fun Placeable.PlacementScope.placeCentered(placeable: Placeable, x: Float, alpha: Float) {
            val y = (barHeight - placeable.height) / 2
            if (alpha >= 1f) {
                placeable.placeRelative(x.roundToInt(), y)
            } else if (alpha > 0f) {
                placeable.placeRelativeWithLayer(x.roundToInt(), y) { this.alpha = alpha }
            }
        }

        layout(barWidth, barHeight) {
            pill?.let { (placeable, x) -> placeable.placeRelative(x, (barHeight - placeable.height) / 2) }
            for (index in 0 until count) {
                val iconX = iconStart(index) + slide
                placeCentered(icons[index]!!, iconX, if (index == selectedIndex) 1f else othersAlpha)
                placeCentered(
                    itemLabels[index]!!,
                    iconX + iconSize + labelGap,
                    selection[index].value.coerceIn(0f, 1f) * othersAlpha
                )
                // What is not placed takes no taps and is hidden from accessibility services.
                if (!isCollapsed) {
                    placeCentered(targets[index]!!, geometry.starts[index] + slide, 1f)
                }
            }
            if (isCollapsed) expandButton.placeRelative(0, 0)
        }
    }
}

/** Tap target, icon and label. */
private const val CHILDREN_PER_ITEM = 3
