package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.theme.PhotoColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings

/** A button that is only an icon. [label] is its tooltip and its name for accessibility. [dot] marks a toggle that is on. */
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
    dot: ColorProducer? = null,
) {
    Box(
        modifier
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .size(size)
            .control(onClick, color, label, fill, corners, isEnabled = isEnabled, isSelected = isSelected)
            .then(if (dot != null) Modifier.toggleDot(dot) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph, iconSize, color)
    }
}

private fun Modifier.toggleDot(color: ColorProducer) = drawBehind {
    // In a small target the icon reaches down to where the dot is in a large one.
    val fromBottom = if (size.height < 48.dp.toPx()) 5.dp else 8.dp
    drawCircle(color(), 2.dp.toPx(), Offset(size.width / 2, size.height - fromBottom.toPx()))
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
    IconButton(
        glyph, label, onClick, modifier, size, iconSize,
        color = fadingColor(if (isOn) ColorRole.OnTonal else quiet),
        fill = fadingColor(if (isOn) ColorRole.Tonal else null),
        isEnabled = isEnabled,
        isSelected = isOn,
        dot = fadingColor(if (isOn) ColorRole.Primary else null),
    )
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
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .control(onClick, color, fill = fill, corners = corners, isEnabled = isEnabled)
            .height(height)
            .padding(start = if (glyph != null) padding - 2.dp else padding, end = padding),
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Icon(glyph, iconSize, color)
        Label(text, style, color)
    }
}

/** Two or more tabs that share an edge. The selected one is a pill. [isOverPhoto] uses the fixed pairs, [glyph] comes before the word. */
@Composable
fun <T> Tabs(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    isOverPhoto: Boolean = false,
    height: Dp = 32.dp,
    padding: Dp = 16.dp,
    style: TextStyle = Type.Tab,
    selectedStyle: TextStyle = Type.TabSelected,
    quietFill: ColorProducer = ColorRole.StageButton.producer(),
    quietColor: ColorProducer = ColorRole.StageText.producer(),
    glyph: ((T) -> Glyph)? = null,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { index, (value, text) ->
            val isSelected = value == selected
            val color = when {
                isOverPhoto -> if (isSelected) OnSelectedPhoto else OnQuietPhoto
                isSelected -> ColorRole.OnPrimary.producer()
                else -> quietColor
            }
            val fill = when {
                isOverPhoto -> if (isSelected) SelectedPhoto else QuietPhoto
                isSelected -> ColorRole.Primary.producer()
                else -> quietFill
            }
            Row(
                Modifier
                    .control(
                        onClick = { onSelect(value) },
                        foreground = color,
                        fill = fill,
                        corners = when {
                            isSelected -> Corners.Pill
                            index == 0 -> Corners.LeadingTab
                            index == options.lastIndex -> Corners.TrailingTab
                            else -> MiddleTab
                        },
                        isSelected = isSelected,
                        role = Role.Tab,
                    )
                    .height(height)
                    .padding(horizontal = padding),
                Arrangement.spacedBy(5.dp),
                Alignment.CenterVertically,
            ) {
                if (glyph != null) Icon(glyph(value), 18.dp, color)
                Label(text, if (isSelected) selectedStyle else style, color)
            }
        }
    }
}

/** Play or pause. A pill at rest, [playingRadius] while it plays; the centre stays where it is. */
@Composable
fun PlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    size: DpSize,
    modifier: Modifier = Modifier,
    playingRadius: Dp = 15.dp,
    iconSize: Dp = 24.dp,
    isEnabled: Boolean = true,
) {
    val radius by animateDpAsState(
        if (isPlaying) playingRadius else size.height / 2,
        Motion.tween(Motion.PLAY_SHAPE),
    )
    val color = ColorRole.OnAccent.producer()
    Box(
        modifier
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .size(size)
            .control(
                onClick,
                color,
                label = if (isPlaying) Strings.Pause else Strings.Play,
                fill = ColorRole.Accent.producer(),
                radius = { radius },
                isEnabled = isEnabled,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (isPlaying) Glyph.Pause else Glyph.Play, iconSize, color)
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

private class RoleFade(private val palette: Palette, private var target: ColorRole?) : ColorProducer {
    private var start: ColorRole? = null
    private var fraction by mutableFloatStateOf(1f)

    suspend fun to(role: ColorRole?) {
        if (role == target) return
        start = target
        target = role
        fraction = 0f
        animate(0f, 1f, animationSpec = Motion.tween(Motion.STATE)) { now, _ -> fraction = now }
    }

    override fun invoke(): Color {
        val end = target?.let { palette[it] }
        if (fraction == 1f) return end ?: Color.Transparent
        val from = start?.let { palette[it] }
        return when {
            end == null -> from?.copy(alpha = 1f - fraction) ?: Color.Transparent
            from == null -> end.copy(alpha = fraction)
            else -> lerp(from, end, fraction)
        }
    }
}

private val MiddleTab = Corners(7.dp)
private val SelectedPhoto = ColorProducer { PhotoColors.Selected }
private val OnSelectedPhoto = ColorProducer { PhotoColors.OnSelected }
val QuietPhoto = ColorProducer { PhotoColors.Quiet }
val OnQuietPhoto = ColorProducer { PhotoColors.OnQuiet }
