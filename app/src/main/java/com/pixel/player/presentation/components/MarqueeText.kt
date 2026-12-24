package com.pixel.player.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import com.pixel.player.presentation.utils.LocalCoveredByPlayer

internal fun Modifier.albumTitleMarquee(enabled: Boolean = true): Modifier =
    if (enabled) basicMarquee(iterations = 1, velocity = 36.dp) else this

@Composable
fun AutoScrollingTextOnDemand(
    text: String,
    style: TextStyle,
    gradientEdgeColor: Color,
    expansionFractionProvider: () -> Float,
    modifier: Modifier = Modifier,
    canScroll: Boolean = true
) {
    var overflow by remember(text, style) { mutableStateOf(false) }
    val canStart by remember(text, style) { derivedStateOf { expansionFractionProvider() > 0.99f && overflow } }


    if (!overflow) {
        Text(
            text = text,
            style = style,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { res: TextLayoutResult -> overflow = res.hasVisualOverflow },
            modifier = modifier
        )
    } else {
        AutoScrollingText(
            text = text,
            style = style,
            textAlign = TextAlign.Start,
            gradientEdgeColor = gradientEdgeColor,
            modifier = modifier,
            canScroll = canScroll && canStart
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AutoScrollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle,
    textAlign: TextAlign? = null,
    gradientEdgeColor: Color,
    gradientWidth: Dp = 24.dp,
    canScroll: Boolean = true
) {
    val isScrollAllowed = canScroll && !LocalCoveredByPlayer.current.value
    SubcomposeLayout(modifier = modifier.clipToBounds()) { constraints ->
        val textPlaceable = subcompose("text") {
            Text(text = text, style = style, maxLines = 1)
        }[0].measure(constraints.copy(maxWidth = Int.MAX_VALUE))

        val isOverflowing = textPlaceable.width > constraints.maxWidth

        val content = @Composable {
            if (isOverflowing && isScrollAllowed) {
                val initialDelayMillis = 2000
                val fadeAnimationDuration = 500

                var isScrolling by remember(text) { mutableStateOf(false) }
                LaunchedEffect(text) {
                    isScrolling = false
                    kotlinx.coroutines.delay(initialDelayMillis.toLong())
                    isScrolling = true
                }

                val leftFadeProgressState = animateFloatAsState(
                    targetValue = if (isScrolling) 1f else 0f,
                    animationSpec = tween(durationMillis = fadeAnimationDuration),
                    label = "LeftGradientFadeProgress"
                )

                Box(
                    modifier = Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithCache {
                            val gradientWidthPx = gradientWidth.toPx()
                            val rightBrush = Brush.horizontalGradient(
                                colors = listOf(gradientEdgeColor, Color.Transparent),
                                startX = (size.width - gradientWidthPx).coerceAtLeast(0f),
                                endX = size.width
                            )
                            val leftFadeOutBrush = Brush.horizontalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startX = 0f,
                                endX = gradientWidthPx
                            )
                            onDrawWithContent {
                                drawContent()
                                val leftFadeAlpha = leftFadeProgressState.value
                                if (leftFadeAlpha > 0f) {
                                    drawRect(
                                        brush = leftFadeOutBrush,
                                        alpha = leftFadeAlpha,
                                        blendMode = BlendMode.DstOut
                                    )
                                }
                                drawRect(
                                    brush = rightBrush,
                                    blendMode = BlendMode.DstIn
                                )
                            }
                        }
                ) {
                    Text(
                        text = text,
                        style = style,
                        textAlign = textAlign,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            spacing = MarqueeSpacing(gradientWidth + 6.dp),
                            velocity = 25.dp,
                            initialDelayMillis = initialDelayMillis
                        )
                    )
                }
            } else if (isOverflowing) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithCache {
                            val gradientWidthPx = gradientWidth.toPx()
                            val rightBrush = Brush.horizontalGradient(
                                colors = listOf(gradientEdgeColor, Color.Transparent),
                                startX = (size.width - gradientWidthPx).coerceAtLeast(0f),
                                endX = size.width
                            )
                            onDrawWithContent {
                                drawContent()
                                drawRect(
                                    brush = rightBrush,
                                    blendMode = BlendMode.DstIn
                                )
                            }
                        }
                ) {
                    Text(
                        text = text,
                        style = style,
                        textAlign = textAlign,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Text(
                    text = text,
                    style = style,
                    textAlign = textAlign,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        val contentPlaceable = subcompose("content", content)[0].measure(constraints)
        val targetWidth = constraints.maxWidth.takeIf { it != Constraints.Infinity } ?: contentPlaceable.width
        val xOffset = when (textAlign) {
            TextAlign.Center -> ((targetWidth - contentPlaceable.width) / 2).coerceAtLeast(0)
            TextAlign.End -> (targetWidth - contentPlaceable.width).coerceAtLeast(0)
            else -> 0
        }

        layout(targetWidth, contentPlaceable.height) {
            contentPlaceable.placeRelative(xOffset, 0)
        }
    }
}
