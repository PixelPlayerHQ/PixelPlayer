package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.theme.PhotoColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer

/** A button that is only an icon. [label] is its tooltip and its name for accessibility. Another [glyph] fades in. */
@Composable
fun IconButton(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: DpSize = DpSize(36.dp, 36.dp),
    iconSize: Dp = 20.dp,
    color: ColorProducer = ColorRole.Text.producer(),
    fill: ColorProducer? = null,
    corners: Corners = Corners.Pill,
    isEnabled: Boolean = true,
    isSelected: Boolean? = null,
) {
    Box(
        modifier.size(size).control(onClick, color, label, fill, corners, isEnabled = isEnabled, isSelected = isSelected, feedback = Feedback.Icon),
        contentAlignment = Alignment.Center,
    ) {
        FadingIcon(glyph, iconSize, color)
    }
}

/** An icon button that stays on: tonal with a dot while [isOn], in the [quiet] colour otherwise. */
@Composable
fun ToggleIconButton(
    glyph: Glyph,
    label: String,
    isOn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: DpSize = DpSize(36.dp, 36.dp),
    iconSize: Dp = 20.dp,
    quiet: ColorRole = ColorRole.Text,
    isEnabled: Boolean = true,
) {
    val color = fadingColor(if (isOn) ColorRole.OnTonal else quiet)
    val dotColor = ColorRole.Primary.producer()
    val dot = remember { AnimatedFloat(if (isOn) 1f else 0f) }
    LaunchedEffect(isOn) { dot.animateTo(if (isOn) 1f else 0f, if (isOn) Motion.shapeBack else Motion.fade(80)) }
    Box(
        modifier
            .size(size)
            .control(
                onClick, color, label, fadingColor(if (isOn) ColorRole.Tonal else null),
                isEnabled = isEnabled, isSelected = isOn, feedback = Feedback.Icon,
            )
            .drawBehind {
                if (dot.value <= 0f) return@drawBehind
                // In a small target the icon reaches down to where the dot is in a large one.
                val fromBottom = if (this.size.height < 48.dp.toPx()) 5.dp else 8.dp
                drawCircle(
                    dotColor(),
                    2.dp.toPx() * (0.5f + 0.5f * dot.value),
                    Offset(this.size.width / 2, this.size.height - fromBottom.toPx()),
                    alpha = dot.value.coerceAtMost(1f),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        FadingIcon(glyph, iconSize, color)
    }
}

/** A button with a word. [glyph] sits 2 further out than the padding, as the design draws it. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    fill: ColorProducer? = null,
    height: Dp = 38.dp,
    padding: Dp = 17.dp,
    iconSize: Dp = 18.dp,
    gap: Dp = 8.dp,
    style: TextStyle = Type.Action,
    corners: Corners = Corners.Pill,
    isEnabled: Boolean = true,
) {
    Row(
        modifier
            .control(onClick, color, fill = fill, corners = corners, isEnabled = isEnabled)
            .height(height)
            .padding(start = if (glyph != null) padding - 2.dp else padding, end = padding),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Icon(glyph, iconSize, color)
        Label(text, style, color)
    }
}

/** The role's colour, faded to from the one before when [role] changes. Null is clear. */
@Composable
fun fadingColor(role: ColorRole?): ColorProducer {
    val palette = LocalPalette.current
    val fade = remember(palette) { RoleFade(palette, role) }
    LaunchedEffect(fade, role) { fade.to(role) }
    return fade
}

private class RoleFade(private val palette: Palette, private var role: ColorRole?) : ColorProducer {
    private val fraction = AnimatedFloat(1f)
    private var start = Color.Transparent

    suspend fun to(role: ColorRole?) {
        if (role == this.role) return
        // What is visible now, also in the middle of the fade before.
        start = invoke()
        this.role = role
        fraction.snapTo(0f)
        fraction.animateTo(1f, Motion.tint)
    }

    override fun invoke(): Color {
        val end = role?.let { palette[it] }
        val fraction = fraction.value
        if (fraction >= 1f) return end ?: Color.Transparent
        return when {
            end == null -> start.copy(alpha = start.alpha * (1f - fraction))
            start.alpha == 0f -> end.copy(alpha = fraction)
            else -> lerp(start, end, fraction)
        }
    }
}

val QuietPhoto = ColorProducer { PhotoColors.Quiet }
val OnQuietPhoto = ColorProducer { PhotoColors.OnQuiet }
