package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings

/** The sizes of a [TransportGroup]. The full window player, the footer and the mini player have their own. */
@Immutable
data class TransportSizes(
    val skip: DpSize,
    val play: DpSize,
    val gap: Dp = 5.dp,
    val skipIcon: Dp = 22.dp,
    val playIcon: Dp = 24.dp,
    /** The corners of the pause button. Play is a pill. */
    val pauseRadius: Dp = 15.dp,
    /** How far a pressed button may push its neighbour. */
    val push: Dp = 8.dp,
)

/**
 * Previous, play or pause, and next as one group: the one that is pressed gets wider at the cost of
 * those beside it, while the ends of the group and what can be clicked stay where they are.
 */
@Composable
fun TransportGroup(
    isPlaying: Boolean,
    isEnabled: Boolean,
    sizes: TransportSizes,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val group = remember { TransportShapes(isPlaying) }
    LaunchedEffect(isPlaying) { group.glyph.animateTo(if (isPlaying) 1f else 0f, Motion.through(if (isPlaying) 165 else 145)) }
    LaunchedEffect(isPlaying) { group.shape.animateTo(if (isPlaying) 1f else 0f, Motion.tint) }
    val primary = ColorRole.Primary.producer()
    val onPrimary = ColorRole.OnPrimary.producer()
    val accent = ColorRole.Accent.producer()
    val onAccent = ColorRole.OnAccent.producer()
    Row(
        modifier.dimmed(!isEnabled).drawBehind { with(group) { draw(sizes, primary(), onPrimary(), accent(), onAccent()) } },
        Arrangement.spacedBy(sizes.gap),
        Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(sizes.skip).part(onPrevious, onPrimary, Strings.PreviousSong, isEnabled, group.contacts[0]))
        Spacer(Modifier.size(sizes.play).part(onToggle, onAccent, if (isPlaying) Strings.Pause else Strings.Play, isEnabled, group.contacts[1]))
        Spacer(Modifier.size(sizes.skip).part(onNext, onPrimary, Strings.NextSong, isEnabled, group.contacts[2]))
    }
}

private fun Modifier.part(onClick: () -> Unit, color: ColorProducer, label: String, isEnabled: Boolean, contact: Contact) =
    control(onClick, color, label, isEnabled = isEnabled, feedback = Feedback.None, contact = contact)

private class TransportShapes(isPlaying: Boolean) {
    val contacts = List(3) { Contact() }

    /** From play at 0 to pause at 1. */
    val glyph = AnimatedFloat(if (isPlaying) 1f else 0f)
    val shape = AnimatedFloat(if (isPlaying) 1f else 0f)
    private val morph = PlayMorph()
    private val path = Path()

    fun DrawScope.draw(sizes: TransportSizes, skip: Color, onSkip: Color, play: Color, onPlay: Color) {
        val gap = sizes.gap.toPx()
        val skipWidth = sizes.skip.width.toPx()
        val playWidth = sizes.play.width.toPx()
        val push = minOf(sizes.push.toPx(), skipWidth * 0.12f)
        val (previous, middle, next) = contacts
        val first = push * (previous.press - middle.press)
        val second = push * (middle.press - next.press)
        val playStart = skipWidth + gap
        val nextStart = playStart + playWidth + gap
        val skipHeight = sizes.skip.height.toPx()
        val skipIcon = sizes.skipIcon.toPx()
        drawButton(previous, 0f, skipWidth + first, skipHeight, skip, onSkip, null, middle, skipIcon) { side, corner ->
            with(Glyph.Previous) { draw(onSkip, side, corner) }
        }
        val playHeight = sizes.play.height.toPx()
        drawButton(
            middle, playStart + first, playStart + playWidth + second, playHeight, play, onPlay, previous, next, sizes.playIcon.toPx(),
            rest = lerp(playHeight / 2, sizes.pauseRadius.toPx(), shape.value),
        ) { side, corner -> with(morph) { draw(onPlay, side, corner, glyph.value) } }
        drawButton(next, nextStart + second, nextStart + skipWidth, skipHeight, skip, onSkip, middle, null, skipIcon) { side, corner ->
            with(Glyph.Next) { draw(onSkip, side, corner) }
        }
    }

    /** [before] and [after] are the neighbours. Held down, they make the corners on their side tighter. */
    private inline fun DrawScope.drawButton(
        contact: Contact,
        left: Float,
        right: Float,
        height: Float,
        fill: Color,
        foreground: Color,
        before: Contact?,
        after: Contact?,
        icon: Float,
        rest: Float = height / 2,
        glyph: DrawScope.(side: Float, corner: Offset) -> Unit,
    ) {
        val top = (size.height - height) / 2
        val start = corner(rest, height, contact, before)
        val end = corner(rest, height, contact, after)
        outline(left, top, right, top + height, start, end)
        drawPath(path, fill)
        drawPath(path, foreground.copy(alpha = HOVER_ALPHA * contact.hover))
        drawPath(path, Color.Black.copy(alpha = PRESS_ALPHA * contact.shade))
        if (contact.ring > 0f) {
            val inset = 1.dp.toPx()
            outline(left + inset, top + inset, right - inset, top + height - inset, start - inset, end - inset)
            drawPath(path, foreground.copy(alpha = contact.ring), style = Stroke(inset * 2))
        }
        val side = icon * (1f - 0.06f * contact.press)
        glyph(side, Offset((left + right - side) / 2, (size.height - side) / 2))
    }

    private fun corner(rest: Float, height: Float, contact: Contact, neighbour: Contact?): Float {
        val besides = if (neighbour == null) rest else lerp(rest, minOf(rest, height * 0.32f), neighbour.press)
        return lerp(besides, minOf(rest, height * 0.26f), contact.press).coerceIn(0f, height / 2)
    }

    private fun outline(left: Float, top: Float, right: Float, bottom: Float, start: Float, end: Float) {
        val from = CornerRadius(start.coerceAtLeast(0f))
        val to = CornerRadius(end.coerceAtLeast(0f))
        path.rewind()
        path.addRoundRect(RoundRect(left, top, right, bottom, from, to, to, from))
    }
}
