package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion

/**
 * A thumb at the right edge of a list whose rows all have the same height. Like the ones of the
 * system it shows up while the list scrolls or the pointer is over it, and can be dragged.
 */
@Composable
fun ListScrollbar(list: LazyListState, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    var isDragged by remember { mutableStateOf(false) }
    val alpha = animateFloatAsState(
        if (isHovered || isDragged || list.isScrollInProgress) 1f else 0f,
        tween(Motion.STATE, easing = Motion.Easing),
    )
    Spacer(
        modifier
            .fillMaxHeight()
            .width(10.dp)
            .hoverable(interactions)
            .pointerInput(list) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val thumb = list.thumb(size.height.toFloat(), MinThumb.toPx()) ?: return@awaitEachGesture
                    down.consume()
                    isDragged = true
                    val isOnThumb = down.position.y in thumb.start..thumb.start + thumb.length
                    val grip = if (isOnThumb) down.position.y - thumb.start else thumb.length / 2
                    fun moveTo(y: Float) = list.scrollToFraction((y - grip) / (size.height - thumb.length))
                    if (!isOnThumb) moveTo(down.position.y)
                    drag(down.id) {
                        it.consume()
                        moveTo(it.position.y)
                    }
                    isDragged = false
                }
            }
            .drawBehind {
                val shown = alpha.value
                if (shown == 0f) return@drawBehind
                val thumb = list.thumb(size.height, MinThumb.toPx()) ?: return@drawBehind
                val width = 6.dp.toPx()
                drawRoundRect(
                    palette[ColorRole.Muted],
                    Offset(size.width - width - 1.dp.toPx(), thumb.start),
                    Size(width, thumb.length),
                    CornerRadius(width / 2),
                    alpha = shown * 0.6f,
                )
            },
    )
}

private val MinThumb = 32.dp

private class Thumb(val start: Float, val length: Float)

/** Null when everything fits. */
private fun LazyListState.thumb(track: Float, minLength: Float): Thumb? {
    val layout = layoutInfo
    val row = layout.visibleItemsInfo.firstOrNull() ?: return null
    val viewport = (layout.viewportEndOffset - layout.viewportStartOffset).toFloat()
    val content = row.size.toFloat() * layout.totalItemsCount
    if (content <= viewport) return null
    val length = (track * viewport / content).coerceAtLeast(minLength)
    val scrolled = (row.index.toFloat() * row.size - row.offset) / (content - viewport)
    return Thumb((track - length) * scrolled.coerceIn(0f, 1f), length)
}

private fun LazyListState.scrollToFraction(fraction: Float) {
    val layout = layoutInfo
    val row = layout.visibleItemsInfo.firstOrNull() ?: return
    val viewport = layout.viewportEndOffset - layout.viewportStartOffset
    val target = fraction.coerceIn(0f, 1f) * (row.size.toFloat() * layout.totalItemsCount - viewport)
    val index = (target / row.size).toInt()
    requestScrollToItem(index, (target - index * row.size).toInt())
}
