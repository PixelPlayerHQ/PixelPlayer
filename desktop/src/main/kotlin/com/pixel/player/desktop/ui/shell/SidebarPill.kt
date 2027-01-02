package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.components.ChoiceLabel
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the sidebar calls the entry of [screen] in its list. */
internal fun entryKey(screen: Screen): String = screen.toString()

/** The colours and the weight of an entry, on its way to the chosen one or back. */
@Stable
internal class Chosen(private val palette: Palette, isChosen: Boolean) : ColorProducer {
    val fraction = AnimatedFloat(if (isChosen) 1f else 0f)
    override fun invoke(): Color = lerp(palette[ColorRole.Text], palette[ColorRole.OnTonal], fraction.value)
}

@Composable
internal fun rememberChosen(isChosen: Boolean): Chosen {
    val palette = LocalPalette.current
    val chosen = remember(palette) { Chosen(palette, isChosen) }
    LaunchedEffect(chosen, isChosen) { chosen.fraction.animateTo(if (isChosen) 1f else 0f, Motion.fade(105)) }
    return chosen
}

@Composable
internal fun ChosenLabel(text: String, style: TextStyle, chosenStyle: TextStyle, chosen: Chosen, modifier: Modifier = Modifier) =
    ChoiceLabel(text, style, chosenStyle, chosen, chosen, modifier.words()) { chosen.fraction.value }

/** What a sidebar that was just opened has more than the collapsed one comes up when there is room for it. */
internal val LocalWords = staticCompositionLocalOf { AnimatedFloat(1f) }

@Composable
internal fun rememberWords(isCollapsed: Boolean): AnimatedFloat {
    val first = remember { booleanArrayOf(true) }
    val words = remember(isCollapsed) { AnimatedFloat(if (first[0]) 1f else 0f).also { first[0] = false } }
    LaunchedEffect(words) { words.animateTo(1f, Motion.fade(90, after = if (isCollapsed) 30 else 75)) }
    return words
}

@Composable
internal fun Modifier.words(): Modifier {
    val words = LocalWords.current
    return graphicsLayer { alpha = words.value }
}

/**
 * Draws the pill behind the entry of the list that is called [active]. It slides to one nearby, and
 * goes out and comes up again at one further away. Its place is that of the entry, also while it scrolls.
 */
@Composable
internal fun rememberSidebarPill(list: LazyListState, active: String?): Modifier {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val pill = remember(list, metrics.isCollapsed) { SidebarPill(list, active) }
    LaunchedEffect(pill, active) { pill.goTo(active) }
    val below = if (metrics.isShort) 0.dp else 2.dp
    val width = if (metrics.isCollapsed) 42.dp else null
    return remember(pill, palette, below, width) {
        Modifier.drawBehind { with(pill) { draw(palette[ColorRole.Tonal], below.toPx(), width?.toPx() ?: size.width) } }
    }
}

@Stable
private class SidebarPill(private val list: LazyListState, private var active: String?) {
    private var before: String? = null

    /** The upper and the lower edge, from the entry before to the active one. */
    private val upper = AnimatedFloat(1f)
    private val lower = AnimatedFloat(1f)

    /** Of the entry before while the pill doesn't slide, and of the active one. */
    private val old = AnimatedFloat(0f)
    private val light = AnimatedFloat(1f)

    private fun find(key: String?): LazyListItemInfo? {
        if (key == null) return null
        val items = list.layoutInfo.visibleItemsInfo
        for (place in items.indices) if (items[place].key == key) return items[place]
        return null
    }

    suspend fun goTo(next: String?) {
        if (next == active) return
        val from = find(active)
        val to = find(next)
        before = active
        active = next
        val isNear = from != null && to != null && abs(from.offset - to.offset) <= from.size * NEAR
        if (isNear && light.value > 0f) {
            val isDown = to!!.offset > from!!.offset
            old.snapTo(0f)
            light.snapTo(1f)
            upper.snapTo(0f)
            lower.snapTo(0f)
            coroutineScope {
                launch { (if (isDown) lower else upper).animateTo(1f, Motion.travel) }
                launch {
                    if (!Motion.isReduced) delay(TRAIL)
                    (if (isDown) upper else lower).animateTo(1f, Motion.travel)
                }
            }
        } else {
            upper.snapTo(1f)
            lower.snapTo(1f)
            old.snapTo(if (from == null) 0f else light.value)
            light.snapTo(0f)
            coroutineScope {
                launch { old.animateTo(0f, Motion.fade(65)) }
                launch { light.animateTo(1f, Motion.fade(85, after = if (from == null) 0 else 65)) }
            }
        }
    }

    fun DrawScope.draw(color: Color, below: Float, width: Float) {
        if (old.value > 0f) find(before)?.let { drawPill(color, it.offset.toFloat(), it.offset + it.size - below, width, old.value) }
        val to = find(active) ?: return
        val from = find(before) ?: to
        var top = lerp(from.offset.toFloat(), to.offset.toFloat(), upper.value)
        var bottom = lerp(from.offset + from.size - below, to.offset + to.size - below, lower.value)
        // Not longer than it has to be, when the edge that goes first is far ahead.
        val longest = maxOf(from.size, to.size) - below + STRETCH.toPx()
        if (bottom - top > longest) if (lower.value > upper.value) top = bottom - longest else bottom = top + longest
        drawPill(color, top, bottom, width, light.value)
    }

    private fun DrawScope.drawPill(color: Color, top: Float, bottom: Float, width: Float, alpha: Float) {
        // The space above the first entry is not part of the offsets.
        val start = list.layoutInfo.beforeContentPadding.toFloat()
        val corner = CornerRadius(minOf(bottom - top, width) / 2)
        drawRoundRect(color, Offset((size.width - width) / 2, start + top), Size(width, bottom - top), corner, alpha = alpha)
    }

    private companion object {
        /** In entries. */
        const val NEAR = 3.2f
        const val TRAIL = 22L
        val STRETCH = 10.dp
    }
}
