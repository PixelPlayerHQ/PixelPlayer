package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.pixel.player.desktop.theme.ColorRole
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
    BasicText(text, modifier, style, overflow = TextOverflow.Ellipsis, maxLines = maxLines, color = color)
}

@Composable
fun Label(text: String, style: TextStyle, color: ColorRole, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Label(text, style, color.producer(), modifier, maxLines)
}

/** A [Label] for names from the library. When it had to be cut, pointing at it shows all of it. */
@Composable
fun NameLabel(text: String, style: TextStyle, color: ColorProducer, modifier: Modifier = Modifier) {
    val isCut = remember { BooleanArray(1) }
    BasicText(
        text,
        modifier.tooltip(text) { isCut[0] },
        style,
        onTextLayout = { isCut[0] = it.hasVisualOverflow },
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        color = color,
    )
}
