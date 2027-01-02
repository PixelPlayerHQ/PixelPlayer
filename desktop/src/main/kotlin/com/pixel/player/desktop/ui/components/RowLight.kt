package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.theme.AnimatedFloat

/**
 * A light on some rows of a list, which goes out on the rows that had it while it comes on those that
 * get it. One for the whole list: rows that it has nothing to do with read nothing that moves.
 */
@Stable
internal class RowLight<T>(lit: T) {
    internal var before by mutableStateOf(lit)
    internal var now by mutableStateOf(lit)

    /** How bright the ones before were when the next ones took over. */
    internal var beforeLight by mutableFloatStateOf(1f)
    internal val way = AnimatedFloat(1f)

    suspend fun moveTo(next: T, spec: FiniteAnimationSpec<Float>) {
        if (next == now) return way.animateTo(1f, spec)
        before = now
        beforeLight = way.value
        now = next
        way.snapTo(0f)
        way.animateTo(1f, spec)
    }

    /** From 0 to 1, for the row that [isIn] tells by. */
    inline fun of(isIn: (T) -> Boolean): Float {
        val isNow = isIn(now)
        val wasBefore = isIn(before)
        return when {
            isNow && wasBefore -> 1f
            isNow -> way.value
            wasBefore -> beforeLight * (1f - way.value)
            else -> 0f
        }
    }
}
