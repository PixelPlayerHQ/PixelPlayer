package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer

/** Text whose colour is read when it draws. One line with an ellipsis unless [maxLines] says more. */
@Composable
fun Label(
    text: String,
    style: TextStyle,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    BasicText(text, modifier, style.forWindow(), overflow = TextOverflow.Ellipsis, maxLines = maxLines, color = color)
}

@Composable
fun Label(text: String, style: TextStyle, color: ColorRole, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Label(text, style, color.producer(), modifier, maxLines)
}

/** A [Label] whose text dissolves into another one. */
@Composable
fun FadingLabel(text: String, style: TextStyle, color: ColorProducer, modifier: Modifier = Modifier) =
    Swap(text, { _, _ -> TextDissolve }, modifier) { Label(it, style, color) }

private val TextDissolve = SwapMotion(
    Passage(move = { Motion.fade(90) }, fade = { Motion.fade(90) }),
    Passage(move = { Motion.fade(90) }, fade = { Motion.fade(90) }),
)

/** A [Label] for names from the library. When it had to be cut, pointing at it shows all of it. */
@Composable
fun NameLabel(text: String, style: TextStyle, color: ColorProducer, modifier: Modifier = Modifier) {
    val cut = remember { CutNames() }
    NameLabel(text, style, color, cut, modifier.tooltip { cut.text })
}

/** A name whose tooltip belongs to something larger, such as a tile. [cut] gets to know whether it fits. */
@Composable
fun NameLabel(
    text: String,
    style: TextStyle,
    color: ColorProducer,
    cut: CutNames,
    modifier: Modifier = Modifier,
    place: Int = 0,
    maxLines: Int = 1,
) {
    BasicText(
        text,
        modifier,
        style.forWindow(),
        onTextLayout = { cut[place] = if (it.hasVisualOverflow) text else null },
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
        color = color,
    )
}

/** The names of a label or a tile that did not fit, in full. */
class CutNames(size: Int = 1) {
    private val names = arrayOfNulls<String>(size)

    /** One name per line, or null when all of them fit. */
    val text: String? get() = names.filterNotNull().joinToString("\n").ifEmpty { null }

    internal operator fun set(place: Int, name: String?) {
        names[place] = name
    }
}
