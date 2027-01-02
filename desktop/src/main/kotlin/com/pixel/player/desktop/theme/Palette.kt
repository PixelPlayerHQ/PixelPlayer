package com.pixel.player.desktop.theme

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer

/**
 * The colours on screen now, in the middle of a crossfade too.
 *
 * Read them in draw lambdas or through [producer]: then a crossfade only draws again. A read in
 * composition composes that scope for every frame of it.
 */
@Stable
class Palette(initial: PlayerColors) {
    var colors: PlayerColors by mutableStateOf(initial)
        private set

    private val producers = Array(ColorRole.entries.size) { index ->
        val role = ColorRole.entries[index]
        ColorProducer { colors[role] }
    }

    operator fun get(role: ColorRole): Color = colors[role]

    /** The same object for the same role, so that it can be a stable parameter. */
    fun producer(role: ColorRole): ColorProducer = producers[role.ordinal]

    fun snapTo(target: PlayerColors) {
        colors = target
    }

    /**
     * One crossfade of all roles. Starts from what is visible when it interrupts another one. Between
     * the dark and the light theme there is nothing in which text could be read, so that is a cut.
     */
    suspend fun fadeTo(target: PlayerColors) {
        val start = colors
        if (start == target) return
        if (start.isDark != target.isDark) return snapTo(target)
        animate(0f, 1f, animationSpec = if (Motion.isReduced) snap() else Motion.move(205)) { fraction, _ ->
            colors = start.mix(target, fraction)
        }
    }
}

val LocalPalette = staticCompositionLocalOf<Palette> { error("No PlayerTheme") }

/** What to pass as the colour of text and icons: read when they draw. */
@Composable
fun ColorRole.producer(): ColorProducer = LocalPalette.current.producer(this)
