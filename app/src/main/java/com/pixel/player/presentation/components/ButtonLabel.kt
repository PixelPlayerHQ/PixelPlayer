package com.pixel.player.presentation.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * The label of a button that shares a row with others: one line that shrinks down to
 * [minFontSize] before it is cut off, instead of breaking inside a word.
 *
 * Buttons that may also stand below each other need none of this. In a `FlowRow` with
 * `weight(1f)` they stay side by side only while their longest words fit.
 */
@Composable
fun ButtonLabel(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    minFontSize: TextUnit = 12.sp
) {
    val autoSize = remember(style.fontSize, minFontSize) {
        TextAutoSize.StepBased(
            minFontSize = minFontSize,
            maxFontSize = style.fontSize,
            stepSize = 0.5.sp
        )
    }
    Text(
        text = text,
        modifier = modifier,
        style = style,
        fontWeight = fontWeight,
        autoSize = autoSize,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
