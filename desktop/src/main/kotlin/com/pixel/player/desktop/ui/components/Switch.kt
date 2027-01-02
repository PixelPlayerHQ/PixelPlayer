package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer

/** On or off, at once. Only the track reacts to the pointer. [label] is its name for accessibility and its tooltip. */
@Composable
fun Switch(
    isOn: Boolean,
    label: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: DpSize = DpSize(44.dp, 26.dp),
    thumb: Dp = 20.dp,
) {
    val palette = LocalPalette.current
    val position = animateFloatAsState(if (isOn) 1f else 0f, Motion.tween(Motion.STATE))
    val track = fadingColor(if (isOn) ColorRole.Primary else ColorRole.Raised)
    val knob = fadingColor(if (isOn) ColorRole.OnPrimary else ColorRole.Muted)
    Spacer(
        modifier
            .size(size)
            .control(onToggle, ColorRole.Ink.producer(), label = label, fill = track, role = Role.Switch)
            .semantics { toggleableState = if (isOn) ToggleableState.On else ToggleableState.Off }
            .drawBehind {
                val middle = this.size.height / 2
                val x = middle + (this.size.width - this.size.height) * position.value
                drawCircle(knob(), thumb.toPx() / 2, Offset(x, middle))
                if (isOn) {
                    val side = (thumb * CHECK).toPx()
                    with(Glyph.Check) {
                        draw(palette[ColorRole.Primary].copy(alpha = position.value), side, Offset(x - side / 2, middle - side / 2))
                    }
                }
            },
    )
}

private const val CHECK = 0.72f
