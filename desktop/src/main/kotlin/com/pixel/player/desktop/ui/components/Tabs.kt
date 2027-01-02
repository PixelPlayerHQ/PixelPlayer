package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.PhotoColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import kotlinx.coroutines.CoroutineScope

/**
 * Two or more choices that share an edge, such as tabs. A pill moves to the selected one.
 * As far as [overPhoto] says, from 0 to 1, they have the fixed colours for a photograph below them.
 * A [glyph] comes before the word. With [shares] they divide the whole width that way.
 */
@Composable
fun <T> Tabs(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    overPhoto: () -> Float = { 0f },
    height: Dp = 32.dp,
    padding: Dp = 16.dp,
    style: TextStyle = Type.Tab,
    selectedStyle: TextStyle = Type.TabSelected,
    quietFill: ColorProducer = ColorRole.StageButton.producer(),
    quietColor: ColorProducer = ColorRole.StageText.producer(),
    quietEdge: ColorProducer? = null,
    glyph: ((T) -> Glyph)? = null,
    chosenFill: ColorRole = ColorRole.Primary,
    chosenColor: ColorRole = ColorRole.OnPrimary,
    shares: List<Float>? = null,
) {
    val index = options.indexOfFirst { it.first == selected }
    val scope = rememberCoroutineScope()
    val pill = chosenFill.producer()
    val onPill = chosenColor.producer()
    val plate = remember(options.size) { TabPlate(options.size, index) }
    LaunchedEffect(plate, index) { plate.moveTo(scope, index) }
    val fill = ColorProducer { lerp(quietFill(), PhotoColors.Quiet, overPhoto()) }
    val color = ColorProducer { lerp(quietColor(), PhotoColors.OnQuiet, overPhoto()) }
    val ring = ColorRole.Primary.producer()
    val plateColor = ColorProducer { lerp(pill(), PhotoColors.Selected, overPhoto()) }
    val plateText = ColorProducer { lerp(onPill(), PhotoColors.OnSelected, overPhoto()) }
    Layout(
        content = {
            options.forEachIndexed { tab, (value, text) ->
                Row(
                    Modifier
                        .control(
                            onClick = { onSelect(value) },
                            foreground = color,
                            isSelected = tab == index,
                            role = Role.Tab,
                            feedback = Feedback.None,
                            contact = plate.contacts[tab],
                        )
                        .fillMaxHeight()
                        .padding(horizontal = padding),
                    Arrangement.spacedBy(5.dp, if (shares == null) Alignment.Start else Alignment.CenterHorizontally),
                    Alignment.CenterVertically,
                ) {
                    if (glyph != null) Icon(glyph(value), 18.dp, { lerp(color(), plateText(), plate.chosen[tab].value) })
                    ChoiceLabel(text, style, selectedStyle, color, plateText) { plate.chosen[tab].value }
                }
            }
        },
        modifier = modifier.drawBehind {
            for (tab in options.indices) {
                with(plate) { drawTab(tab, fill(), (if (tab == index) plateText else color)(), quietEdge?.invoke() ?: Color.Transparent) }
            }
            with(plate) {
                drawPlate(plateColor())
                drawRing(ring(), plateText())
            }
        },
    ) { measurables, constraints ->
        val gap = TAB_GAP.roundToPx()
        val rowHeight = height.roundToPx()
        val isBounded = constraints.hasBoundedWidth
        val room = if (isBounded) (constraints.maxWidth - gap * (measurables.size - 1)).coerceAtLeast(0) else Constraints.Infinity
        var free = room
        val placeables = measurables.mapIndexed { tab, measurable ->
            val width = shares?.let { (room * it[tab] / it.sum()).toInt() }
            measurable.measure(Constraints(width ?: 0, width ?: free, rowHeight, rowHeight)).also { if (isBounded) free -= it.width }
        }
        val whole = (placeables.sumOf { it.width + gap } - gap).coerceAtLeast(0)
        var x = 0
        placeables.forEachIndexed { tab, placeable ->
            plate.lefts[tab] = (if (layoutDirection.isMirrored) whole - x - placeable.width else x).toFloat()
            plate.widths[tab] = placeable.width.toFloat()
            x += placeable.width + gap
        }
        layout(whole, rowHeight) {
            placeables.forEachIndexed { tab, placeable -> placeable.place(plate.lefts[tab].toInt(), 0) }
        }
    }
}

/** A [NameLabel] in two styles that dissolve into each other. It takes the room of the wider one from the start. */
@Composable
internal fun ChoiceLabel(
    text: String,
    style: TextStyle,
    chosenStyle: TextStyle,
    color: ColorProducer,
    chosenColor: ColorProducer,
    modifier: Modifier = Modifier,
    chosen: () -> Float,
) {
    val cut = remember { CutNames() }
    Box(modifier.tooltip { cut.text }, Alignment.CenterStart) {
        NameLabel(text, style, { color().let { it.copy(alpha = it.alpha * (1f - chosen())) } }, cut)
        Label(text, chosenStyle, { chosenColor().let { it.copy(alpha = it.alpha * chosen()) } }, Modifier.clearAndSetSemantics {})
    }
}

@Stable
private class TabPlate(count: Int, private var index: Int) {
    val lefts = FloatArray(count)
    val widths = FloatArray(count)
    val contacts = List(count) { Contact() }
    val chosen = List(count) { AnimatedFloat(if (it == index) 1f else 0f) }

    /** From [fromLeft] and [fromRight] to the tab at [index]. */
    private val way = AnimatedFloat(1f)
    private var fromLeft = 0f
    private var fromRight = 0f
    private val path = Path()
    private var edgeLine = Stroke()

    private val left get() = lerp(fromLeft, lefts[index], way.value)
    private val right get() = lerp(fromRight, lefts[index] + widths[index], way.value)

    fun moveTo(scope: CoroutineScope, next: Int) {
        if (next == index) return
        if (index >= 0) {
            fromLeft = left
            fromRight = right
            way.snapTo(0f)
            way.animateTo(scope, 1f, Motion.move(155))
        }
        index = next
        chosen.forEachIndexed { tab, fraction -> fraction.animateTo(scope, if (tab == next) 1f else 0f, Motion.fade(100)) }
    }

    /** One quiet tab. Its corners are round like the pill where that is over it. */
    fun DrawScope.drawTab(tab: Int, fill: Color, foreground: Color, edge: Color) {
        val contact = contacts[tab]
        val chosen = chosen[tab].value
        val round = size.height / 2
        val outer = OUTER.toPx().coerceAtMost(round)
        val (leftmost, rightmost) = if (layoutDirection.isMirrored) lefts.lastIndex to 0 else 0 to lefts.lastIndex
        val start = lerp(if (tab == leftmost) outer else INNER.toPx(), round, chosen)
        val end = lerp(if (tab == rightmost) outer else INNER.toPx(), round, chosen)
        fun corner(rest: Float) = CornerRadius(lerp(rest, size.height * 0.28f, contact.press.coerceAtLeast(0f)))
        path.rewind()
        path.addRoundRect(
            RoundRect(lefts[tab], 0f, lefts[tab] + widths[tab], size.height, corner(start), corner(end), corner(end), corner(start)),
        )
        if (chosen < 1f) drawPath(path, fill)
        if (chosen < 1f && edge.alpha > 0f) {
            val line = 1.dp.toPx()
            if (edgeLine.width != line) edgeLine = Stroke(line)
            drawPath(path, edge, style = edgeLine)
        }
        drawPath(path, foreground.copy(alpha = foreground.alpha * HOVER_ALPHA * contact.hover))
        drawPath(path, Color.Black.copy(alpha = PRESS_ALPHA * contact.shade))
    }

    fun DrawScope.drawPlate(color: Color) {
        if (index < 0) return
        val contact = contacts[index]
        val radius = CornerRadius(lerp(size.height / 2, size.height * 0.28f, contact.press.coerceAtLeast(0f)))
        val place = Offset(left, 0f)
        val area = Size(right - left, size.height)
        drawRoundRect(color, place, area, radius)
        drawRoundRect(Color.Black, place, area, radius, alpha = PRESS_ALPHA * contact.shade)
    }

    fun DrawScope.drawRing(color: Color, onPlate: Color) {
        val inset = 1.dp.toPx()
        for (tab in contacts.indices) {
            val ring = contacts[tab].ring
            if (ring == 0f) continue
            drawRoundRect(
                if (tab == index) onPlate else color,
                Offset(lefts[tab] + inset, inset),
                Size(widths[tab] - inset * 2, size.height - inset * 2),
                CornerRadius(size.height / 2 - inset),
                Stroke(inset * 2),
                alpha = ring,
            )
        }
    }
}

private val TAB_GAP = 3.dp
private val OUTER = 24.dp
private val INNER = 7.dp
