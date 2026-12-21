package com.lostf1sh.pixelplayeross.presentation.components.subcomps

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

@Composable
fun AutoSizingTextToFill(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    minFontSize: TextUnit = 8.sp,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
    maxFontSizeLimit: TextUnit = 100.sp,
    lineHeightRatio: Float = 1.2f,
    maxLines: Int = Int.MAX_VALUE
) {
    val textMeasurer = rememberTextMeasurer()

    var currentFontSize by remember { mutableStateOf(minFontSize) }
    var readyToDraw by remember { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    // Measure with the family and weight the final Text draws with: a size picked for the
    // regular face can wrap past maxLines once the text is drawn bold.
    val measuredStyle = remember(style, fontFamily, fontWeight) {
        style.merge(TextStyle(fontFamily = fontFamily, fontWeight = fontWeight))
    }

    Box(
        modifier = modifier.onSizeChanged { next ->
            if (next != boxSize) boxSize = next
        }
    ) {
        val maxWidthPx = boxSize.width
        val maxHeightPx = boxSize.height

        LaunchedEffect(text, measuredStyle, minFontSize, maxFontSizeLimit, lineHeightRatio, maxLines, maxWidthPx, maxHeightPx) {
            if (maxWidthPx <= 0 || maxHeightPx <= 0) return@LaunchedEffect
            readyToDraw = false
            var bestFitFontSize = minFontSize

            var lowerBoundSp = minFontSize.value
            var upperBoundSp = maxFontSizeLimit.value.coerceAtLeast(minFontSize.value)

            if (lowerBoundSp > upperBoundSp + 0.01f) {
                currentFontSize = minFontSize
                readyToDraw = true
                return@LaunchedEffect
            }

            val annotatedText = AnnotatedString(text)
            val measureConstraints = Constraints(
                maxWidth = maxWidthPx,
                maxHeight = maxHeightPx
            )

            val minFontEffectiveLineHeight = minFontSize * lineHeightRatio
            val minFontEffectiveStyle = measuredStyle.copy(
                fontSize = minFontSize,
                lineHeight = minFontEffectiveLineHeight
            )
            val minFontLayoutResult = textMeasurer.measure(
                text = annotatedText,
                style = minFontEffectiveStyle,
                overflow = TextOverflow.Clip,
                softWrap = true,
                maxLines = maxLines,
                constraints = measureConstraints
            )

            if (minFontLayoutResult.hasVisualOverflow) {
                currentFontSize = minFontSize
                readyToDraw = true
                return@LaunchedEffect
            } else {
                bestFitFontSize = minFontSize
            }

            repeat(15) {
                if (upperBoundSp - lowerBoundSp < 0.1f) {
                    currentFontSize = bestFitFontSize
                    readyToDraw = true
                    return@LaunchedEffect
                }

                val midSp = (lowerBoundSp + upperBoundSp) / 2f
                val candidateFontSize = midSp.sp

                if (candidateFontSize.value < bestFitFontSize.value && candidateFontSize.value < midSp) {
                    lowerBoundSp = midSp + 0.01f
                    return@repeat
                }

                val currentEffectiveLineHeight = candidateFontSize * lineHeightRatio
                val candidateStyle = measuredStyle.copy(
                    fontSize = candidateFontSize,
                    lineHeight = currentEffectiveLineHeight
                )

                val layoutResult = textMeasurer.measure(
                    text = annotatedText,
                    style = candidateStyle,
                    overflow = TextOverflow.Clip,
                    softWrap = true,
                    maxLines = maxLines,
                    constraints = measureConstraints
                )

                if (layoutResult.hasVisualOverflow) {
                    upperBoundSp = midSp - 0.01f
                } else {
                    bestFitFontSize = candidateFontSize
                    lowerBoundSp = midSp + 0.01f
                }
            }

            currentFontSize = bestFitFontSize
            readyToDraw = true
        }

        if (readyToDraw) {
            val finalEffectiveLineHeight = currentFontSize * lineHeightRatio
            Text(
                text = text,
                modifier = Modifier,
                style = style.copy(
                    fontSize = currentFontSize,
                    lineHeight = finalEffectiveLineHeight
                ),
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                overflow = TextOverflow.Ellipsis,
                softWrap = true,
                maxLines = maxLines
            )
        }
    }
}