package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * What the rows of a list do when its content changes: one that comes, goes or changes its place by
 * up to two rows moves the others along, anything more comes out of the ground. Put [list] on the list and [row]
 * on each row, whose key has to stay the same.
 */
@Stable
class ListMotion internal constructor() {
    private val light = AnimatedFloat(1f)
    private var isSmall by mutableStateOf(true)
    private var moveMs = MOVE

    fun list(ground: ColorProducer): Modifier = Modifier.veiled(ground) { light.value }

    @Composable
    fun row(scope: LazyItemScope): Modifier = with(scope) {
        if (isSmall && !Motion.isReduced) {
            Modifier.animateItem(tween(120, easing = LinearEasing), Motion.place(moveMs), tween(80, easing = LinearEasing))
        } else {
            Modifier
        }
    }

    /** The visible keys before, and all of them now. */
    internal fun isSmallStep(list: LazyListState, before: List<Any>, now: List<Any>, moveMs: Int): Boolean {
        this.moveMs = moveMs
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return true
        val places = HashMap<Any, Int>(now.size * 2)
        now.forEachIndexed { index, key -> places[key] = index }
        isSmall = visible.all { row -> before.getOrNull(row.index)?.let(places::get)?.let { abs(it - row.index) <= FAR } ?: true } &&
            abs(now.size - before.size) <= FAR
        return isSmall
    }

    internal suspend fun dissolve(ms: Int) {
        light.snapTo(0f)
        light.animateTo(1f, Motion.fade(ms))
    }

    private companion object {
        const val MOVE = 155
        const val FAR = 2
    }
}

/** [keys] are those of all rows, in their order. */
@Composable
fun rememberListMotion(list: LazyListState, keys: List<Any>, moveMs: Int = 155, dissolveMs: Int = 105): ListMotion {
    val motion = remember(list) { ListMotion() }
    val before = remember(list) { arrayOf(keys) }
    val isSmall = remember(list, keys) { motion.isSmallStep(list, before[0], keys, moveMs).also { before[0] = keys } }
    LaunchedEffect(motion, keys) { if (!isSmall) motion.dissolve(dissolveMs) }
    return motion
}

/** For what comes up a little in an empty place, such as the message that there is nothing. */
@Composable
internal fun appearing(ground: ColorRole, rise: Dp = 4.dp, ms: Int = 125): Modifier {
    val color = ground.producer()
    val light = remember { AnimatedFloat(if (Motion.isReduced) 1f else 0f) }
    val way = remember { AnimatedFloat(if (Motion.isReduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { way.animateTo(1f, Motion.enter(ms)) }
        light.animateTo(1f, Motion.fade(ms))
    }
    return Modifier.veiled(color, rise) { light.value }.graphicsLayer { translationY = rise.toPx() * (1f - way.value) }
}

/**
 * The first rows of something that was just loaded, one shortly after the other. Only once: not when
 * a person comes back to it, and not for rows that scroll in.
 */
@Stable
class Entrance internal constructor(hasEntered: Boolean) {
    internal var isOver by mutableStateOf(hasEntered)

    /** Milliseconds, like the clock of an animation with several parts. */
    internal val time = AnimatedFloat(if (hasEntered) END else 0f)

    /** For the row or the group at [index]. */
    fun row(index: Int, ground: ColorProducer): Modifier {
        if (index >= ROWS || isOver) return Modifier
        return Modifier.veiled(ground, RISE) { lightOf(index) }.graphicsLayer {
            // Fast at first, like the curve of everything that comes in.
            val left = 1f - lightOf(index)
            translationY = RISE.toPx() * left * left * left
        }
    }

    private fun lightOf(index: Int) = ((time.value - index * STEP) / LENGTH).coerceIn(0f, 1f)

    internal companion object {
        const val ROWS = 5
        const val STEP = 14f
        const val LENGTH = 125f
        val RISE = 5.dp
        const val END = (ROWS - 1) * STEP + LENGTH
    }
}

/** Starts when [isLoaded] becomes true for the first time. */
@Composable
fun rememberEntrance(isLoaded: Boolean): Entrance {
    var hasEntered by rememberSaveable { mutableStateOf(Motion.isReduced) }
    val entrance = remember { Entrance(hasEntered) }
    LaunchedEffect(entrance, isLoaded) {
        if (!isLoaded || hasEntered) return@LaunchedEffect
        hasEntered = true
        entrance.time.animateTo(Entrance.END, tween(Entrance.END.toInt(), easing = LinearEasing))
        entrance.isOver = true
    }
    return entrance
}
