package com.pixel.player.desktop.ui.screens

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.isCommandPressed
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** The columns of a mixer of [width], in dp from its start. */
private class MixerColumns(width: Dp) {
    private val share = (width - ScaleWidth) / SHARES

    /** Too narrow for the large thumbs. The preamp keeps what its name needs then. */
    private val isNarrow = share < 44.dp

    /** The preamp keeps a third of its column free for the line after it. */
    private val preamp = if (isNarrow) 32.dp else share * PREAMP_SHARE * 0.67f / 2
    private val bands = if (isNarrow) 64.dp else share * PREAMP_SHARE
    private val band = (width - ScaleWidth - bands) / BandNames.size

    val divider = ScaleWidth + if (isNarrow) bands else share * DIVIDER_AT
    val fader = minOf(44.dp, band)
    val thumb = if (isNarrow) 26.dp else 34.dp

    fun centre(index: Int): Dp = ScaleWidth + if (index == 0) preamp else bands + band * (index - 0.5f)
}

/**
 * The preamp and the ten bands as vertical faders over common lines, [width] wide. The preamp column
 * is half as wide again as a band, with a divider at its end. While the equalizer is off everything
 * is pale and still, with the values kept.
 */
@Composable
internal fun Mixer(settings: EqualizerSettings, width: Dp, onChange: (EqualizerSettings) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val columns = remember(width) { MixerColumns(width) }
    val current by rememberUpdatedState(settings)
    val change by rememberUpdatedState(onChange)
    val accent = ColorRole.Accent.producer()
    val primary = ColorRole.Primary.producer()
    val text = ColorRole.Text.producer()
    val gains = listOf(settings.preampDb) + settings.bandsDb
    // More than one at once is a preset, which goes over the mixer from left to right.
    val before = remember { arrayOf(gains) }
    val isPreset = remember(gains) { gains.indices.count { gains[it] != before[0].getOrNull(it) } > 1 }
    SideEffect { before[0] = gains }
    val light = remember { AnimatedFloat(if (settings.isEnabled) 1f else BYPASSED_ALPHA) }
    LaunchedEffect(settings.isEnabled) { light.animateTo(if (settings.isEnabled) 1f else BYPASSED_ALPHA, Motion.tintLarge) }
    Layout(
        content = {
            Scale.forEach { Label(it, Type.SmallTime, ColorRole.Muted, Modifier.clearAndSetSemantics {}) }
            gains.forEachIndexed { index, gain ->
                val color = if (index == 0) accent else primary
                val name = if (index == 0) Strings.Preamp else BandNames[index - 1]
                Label(Strings.gain(gain.roundToInt()), Type.LargeFigure, color, Modifier.clearAndSetSemantics {})
                Fader(
                    gain.roundToInt(),
                    name = if (index == 0) name else Strings.band(name),
                    color = color,
                    thumbWidth = columns.thumb,
                    isEnabled = settings.isEnabled,
                    motion = if (isPreset) Motion.move(155, after = 6 * index) else Motion.move(105),
                    onChange = { level -> change(current.withLevel(index, level)) },
                )
                Label(name, Type.Frequency, text, Modifier.clearAndSetSemantics {})
            }
        },
        modifier = modifier
            // Over it in the colour of the page: an alpha of its own would keep a texture as large as this.
            .drawWithContent {
                drawContent()
                if (light.value < 1f) drawRect(palette[ColorRole.Surface], alpha = 1f - light.value)
            }
            .drawBehind {
                val line = 1.dp.toPx()
                val start = ScaleWidth.toPx()
                val top = LabelHeight.toPx()
                val range = size.height - top * 2
                for (row in 0..<SCALE_LINES) {
                    val y = top + row * (range - line) / (SCALE_LINES - 1)
                    val isZero = row == SCALE_LINES / 2
                    drawRect(
                        palette[if (isZero) ColorRole.Line else ColorRole.Ink],
                        Offset(start + 10.dp.toPx(), y),
                        Size(size.width - start - 10.dp.toPx(), line),
                        alpha = if (isZero) 1f else SHADE_ALPHA,
                    )
                }
                drawRect(palette[ColorRole.Line], Offset(columns.divider.toPx() - line, 0f), Size(line, size.height))
            },
    ) { measurables, constraints ->
        val labels = LabelHeight.roundToPx()
        val range = constraints.maxHeight - labels * 2
        val overhang = ThumbHeight.toPx() / 2
        val faderWidth = columns.fader.roundToPx()
        val faderHeight = (range + overhang * 2).roundToInt()
        val free = Constraints()
        val placeables = measurables.mapIndexed { index, measurable ->
            val isFader = index >= SCALE_LINES && (index - SCALE_LINES) % PARTS == 1
            measurable.measure(if (isFader) Constraints.fixed(faderWidth, faderHeight) else free)
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            for (row in 0..<SCALE_LINES) {
                val label = placeables[row]
                val y = labels + range * row / (SCALE_LINES - 1f) - label.height / 2f
                label.place(36.dp.roundToPx() - label.width, y.roundToInt())
            }
            for (band in 0..BandNames.size) {
                val first = SCALE_LINES + band * PARTS
                val centre = columns.centre(band).toPx()
                fun left(width: Int) = (centre - width / 2f).roundToInt()
                val gain = placeables[first]
                val fader = placeables[first + 1]
                val name = placeables[first + 2]
                gain.place(left(gain.width), 8.dp.roundToPx() - gain.height / 2)
                fader.place(left(fader.width), (labels - overhang).roundToInt())
                name.place(left(name.width), constraints.maxHeight - labels + 32.dp.roundToPx() - name.height / 2)
            }
        }
    }
}

private fun EqualizerSettings.withLevel(index: Int, level: Int): EqualizerSettings =
    if (index == 0) {
        copy(preampDb = level.toFloat())
    } else {
        copy(bandsDb = bandsDb.toMutableList().also { it[index - 1] = level.toFloat() })
    }

/** One fader. Its box is half a thumb taller than the range at both ends. */
@Composable
private fun Fader(gain: Int, name: String, color: ColorProducer, thumbWidth: Dp, isEnabled: Boolean, motion: FiniteAnimationSpec<Float>, onChange: (Int) -> Unit) {
    val palette = LocalPalette.current
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val isHovered by interactions.collectIsHoveredAsState()
    var isHeld by remember { mutableStateOf(false) }
    var isDragged by remember { mutableStateOf(false) }
    val grown = animateFloatAsState(
        if (isHeld) 1.1f else if (isHovered && isEnabled) 1.04f else 1f,
        if (isHovered || isHeld) Motion.react else Motion.travel,
    )
    val shown = remember { AnimatedFloat(gain.toFloat()) }
    LaunchedEffect(gain) { if (isDragged || !isEnabled) shown.snapTo(gain.toFloat()) else shown.animateTo(gain.toFloat(), motion) }
    val inputMode = LocalInputModeManager.current
    val focus = remember { FocusRequester() }
    val now by rememberUpdatedState(gain)
    val change by rememberUpdatedState(onChange)
    fun set(level: Int) {
        val next = level.coerceIn(-MAX_GAIN, MAX_GAIN)
        if (next != now) change(next)
    }
    Spacer(
        Modifier
            .semantics {
                contentDescription = name
                stateDescription = Strings.decibels(gain)
                progressBarRangeInfo = ProgressBarRangeInfo(gain.toFloat(), -MAX_GAIN.toFloat()..MAX_GAIN.toFloat(), 2 * MAX_GAIN - 1)
                if (!isEnabled) disabled()
                setProgress {
                    if (isEnabled) set(it.roundToInt())
                    isEnabled
                }
            }
            .onKeyEvent { event ->
                if (event.isCommandPressed) return@onKeyEvent false
                val target = when (event.key) {
                    Key.DirectionUp, Key.DirectionRight -> now + 1
                    Key.DirectionDown, Key.DirectionLeft -> now - 1
                    Key.MoveHome -> -MAX_GAIN
                    Key.MoveEnd -> MAX_GAIN
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) set(target)
                true
            }
            .focusRequester(focus)
            .hoverable(interactions)
            .focusable(isEnabled, interactions)
            .pointerInput(isEnabled) {
                if (!isEnabled) return@pointerInput
                val overhang = ThumbHeight.toPx() / 2
                fun gainAt(y: Float) = (MAX_GAIN - (y - overhang) / (size.height - overhang * 2) * 2 * MAX_GAIN).roundToInt()
                var lastClickAt = Long.MIN_VALUE / 2
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // Unlike a button, so that the arrow keys go on from where the pointer left it.
                    focus.requestFocus()
                    val isDouble = down.uptimeMillis - lastClickAt < viewConfiguration.doubleTapTimeoutMillis
                    lastClickAt = if (isDouble) Long.MIN_VALUE / 2 else down.uptimeMillis
                    if (isDouble) {
                        set(0)
                        return@awaitEachGesture
                    }
                    isHeld = true
                    set(gainAt(down.position.y))
                    drag(down.id) {
                        it.consume()
                        isDragged = true
                        set(gainAt(it.position.y))
                    }
                    isHeld = false
                    isDragged = false
                }
            }
            .drawBehind {
                val tint = color()
                val overhang = ThumbHeight.toPx() / 2
                val range = size.height - overhang * 2
                val centre = size.width / 2
                val rail = RailWidth.toPx()
                val railRadius = CornerRadius(rail / 2)
                val over = 6.dp.toPx()
                drawRoundRect(palette[ColorRole.Raised], Offset(centre - rail / 2, overhang - over), Size(rail, range + over * 2), railRadius)
                val zero = overhang + range / 2
                val y = overhang + range * (MAX_GAIN - shown.value) / (2f * MAX_GAIN)
                if (y != zero) {
                    drawRoundRect(tint, Offset(centre - rail / 2, min(y, zero)), Size(rail, abs(zero - y)), railRadius)
                }
                val thumb = Size(thumbWidth.toPx(), ThumbHeight.toPx()) * grown.value
                val corner = Offset(centre - thumb.width / 2, y - thumb.height / 2)
                fun outline(distance: Float) = Size(thumb.width + distance * 2, thumb.height + distance * 2)
                val clearance = 3.dp.toPx()
                val radius = 6.dp.toPx()
                drawRoundRect(palette[ColorRole.Surface], corner - Offset(clearance, clearance), outline(clearance), CornerRadius(radius + clearance))
                drawRoundRect(tint, corner, thumb, CornerRadius(radius))
                val notch = 2.dp.toPx()
                drawRoundRect(
                    palette[ColorRole.OnPrimary],
                    Offset(centre - thumbWidth.toPx() / 4, y - notch / 2),
                    Size(thumbWidth.toPx() / 2, notch),
                    CornerRadius(notch / 2),
                )
                if (isFocused && inputMode.inputMode == InputMode.Keyboard) {
                    val ring = clearance + 1.dp.toPx()
                    drawRoundRect(tint, corner - Offset(ring, ring), outline(ring), CornerRadius(radius + ring), Stroke(2.dp.toPx()))
                }
            },
    )
}

private const val MAX_GAIN = 12
private const val PREAMP_SHARE = 1.5f
private const val SHARES = PREAMP_SHARE + 10

/** Where the line after the preamp is, in shares from the start of the mixer. */
private const val DIVIDER_AT = PREAMP_SHARE * 0.67f * 1.22f

/** Gain, fader and name of one band. */
private const val PARTS = 3
private val Scale get() = listOf("+12", "+6", Strings.decibels(0), "−6", "−12")
private const val SCALE_LINES = 5
private val BandNames = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
private val ScaleWidth = 44.dp
private val LabelHeight = 46.dp
private val RailWidth = 12.dp
private val ThumbHeight = 18.dp
