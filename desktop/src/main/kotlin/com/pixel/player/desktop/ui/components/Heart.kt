package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings
import kotlinx.coroutines.launch

/** Makes a song a favorite. The heart pops when it was this one that was clicked. */
@Composable
fun HeartButton(
    isSaved: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: DpSize = DpSize(36.dp, 36.dp),
    iconSize: Dp = 21.dp,
    quiet: ColorRole = ColorRole.Text,
    saved: ColorRole = ColorRole.Accent,
    fill: ColorProducer? = null,
) {
    val contact = remember { Contact() }
    Spacer(
        modifier
            .size(size)
            .control(
                onToggle,
                quiet.producer(),
                if (isSaved) Strings.RemoveFromFavorites else Strings.AddToFavorites,
                fill,
                isSelected = isSaved,
                feedback = Feedback.Icon,
                contact = contact,
            )
            .heart(isSaved, iconSize, quiet.producer(), saved.producer(), contact),
    )
}

/** Draws the heart in the middle of a control, which shares its [contact]. */
internal fun Modifier.heart(isSaved: Boolean, size: Dp, quiet: ColorProducer, saved: ColorProducer, contact: Contact): Modifier =
    this then HeartElement(isSaved, size, quiet, saved, contact)

private data class HeartElement(
    val isSaved: Boolean,
    val size: Dp,
    val quiet: ColorProducer,
    val saved: ColorProducer,
    val contact: Contact,
) : ModifierNodeElement<HeartNode>() {
    override fun create() = HeartNode(this)
    override fun update(node: HeartNode) = node.update(this)
    override fun InspectorInfo.inspectableProperties() {
        name = "heart"
    }
}

private class HeartNode(private var params: HeartElement) : Modifier.Node(), DrawModifierNode {
    private val filled = AnimatedFloat(if (params.isSaved) 1f else 0f)
    private val scale = AnimatedFloat(1f)
    private var seenClicks = params.contact.clicks

    fun update(next: HeartElement) {
        val isOther = params.contact !== next.contact
        val hasChanged = params.isSaved != next.isSaved
        params = next
        if (isOther) seenClicks = next.contact.clicks
        if (!hasChanged) return
        val isClicked = next.contact.clicks != seenClicks
        seenClicks = next.contact.clicks
        when {
            next.isSaved && isClicked -> {
                filled.snapTo(1f)
                coroutineScope.launch {
                    scale.animateTo(POP, Motion.enter(85))
                    if (filled.target == 1f) scale.animateTo(1f, Motion.move(125))
                }
            }
            else -> {
                filled.animateTo(coroutineScope, if (next.isSaved) 1f else 0f, Motion.fade(if (next.isSaved) 95 else 105))
                scale.animateTo(coroutineScope, 1f, Motion.move(105))
            }
        }
    }

    override fun onReset() {
        filled.snapTo(if (params.isSaved) 1f else 0f)
        scale.snapTo(1f)
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // The control makes it smaller too while it is held: to 0.88 together.
        val side = params.size.toPx() * scale.value * (1f - PRESSED * params.contact.press)
        val corner = Offset((size.width - side) / 2, (size.height - side) / 2)
        val filled = filled.value
        if (filled < 1f) with(Glyph.Heart) { draw(params.quiet().let { it.copy(alpha = it.alpha * (1f - filled)) }, side, corner) }
        if (filled > 0f) with(Glyph.HeartFilled) { draw(params.saved().let { it.copy(alpha = it.alpha * filled) }, side, corner) }
    }

    private companion object {
        const val POP = 1.18f
        const val PRESSED = 0.0435f
    }
}
