package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.pixel.player.desktop.ui.PlaybackClock
import com.pixel.player.desktop.ui.Strings

/**
 * The elapsed time of [clock]. It lays the digits out in the draw phase, once a second, so that
 * a running clock composes and measures nothing. [background] is the plain colour behind it.
 */
@Composable
fun TimeLabel(
    clock: PlaybackClock,
    style: TextStyle,
    color: ColorProducer,
    background: ColorProducer,
    width: Dp,
    isEndAligned: Boolean,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val height = with(LocalDensity.current) {
        remember(style, this) { measurer.measure("0", style).size.height.toDp() }
    }
    val last = remember(style) { arrayOfNulls<TextLayoutResult>(1) }
    val lastSecond = remember(style) { intArrayOf(-1) }
    fun DrawScope.drawTime(layout: TextLayoutResult, color: Color) {
        drawText(layout, color, Offset(if (isEndAligned) size.width - layout.size.width else 0f, 0f))
    }
    val handover = rememberHandover(clock, { if (clock.isRunning && !clock.isScrubbing && !clock.isGliding) SteadyLook(background(), color(), style) else null }) { look ->
        while (true) {
            val position = clock.now()
            val layout = measurer.measure(Strings.time(position / 1000 * 1000), style)
            LayerBridge.update { base(look.background) { drawTime(layout, look.color) } }
            clock.awaitSeek(1000 - position % 1000)
        }
    }
    Spacer(
        modifier.size(width, height).clipToBounds().then(handover.modifier(outset = 0)).drawBehind {
            val second = if (handover.isOver) Snapshot.withoutReadObservation { (clock.now() / 1000).toInt() } else clock.seconds
            if (lastSecond[0] != second) {
                lastSecond[0] = second
                last[0] = measurer.measure(Strings.time(second * 1000L), style)
            }
            last[0]?.let { drawTime(it, color()) }
        },
    )
}
