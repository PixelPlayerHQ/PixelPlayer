package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.R
import com.pixel.player.ui.theme.chosenTitleFontFace
import com.pixel.player.ui.theme.rememberDisplayFont
import com.pixel.player.ui.theme.withTitleFont
import kotlin.math.roundToInt

private const val DefaultTitleWidthAxis = 100f
private const val NarrowestTitleWidthAxis = 78f
private const val TitleRoundedAxis = 100f
private const val TitleXtraAxis = 520f
private const val TitleYopqAxis = 90f
private const val TitleYtlcAxis = 505f

private val CollapsedTitleStartPadding = 68.dp
private val CollapsedTitleHeight = 56.dp

private enum class TopBarSlot { ExpandedTitle, CollapsedTitle, Subtitle }

/** The font width that lets a title of [naturalWidthPx] fit on one line, as far as the font goes. */
internal fun topBarTitleWidthAxis(naturalWidthPx: Float, availableWidthPx: Float): Float =
    if (naturalWidthPx <= availableWidthPx) {
        DefaultTitleWidthAxis
    } else {
        (DefaultTitleWidthAxis * availableWidthPx / naturalWidthPx)
            .coerceIn(NarrowestTitleWidthAxis, DefaultTitleWidthAxis)
            .roundToInt()
            .toFloat()
    }

/** The same for a title font the user chose, which has one width: the title gets smaller instead. */
internal fun topBarTitleScale(naturalWidthPx: Float, availableWidthPx: Float): Float =
    if (naturalWidthPx <= availableWidthPx) {
        1f
    } else {
        // The measured text is rounded up to whole pixels.
        ((availableWidthPx - 2f) / naturalWidthPx).coerceIn(NarrowestTitleWidthAxis / DefaultTitleWidthAxis, 1f)
    }

/**
 * Title and subtitle of a collapsing bar, which has to give it the bar's full height. The title is
 * laid out for the open and for the collapsed bar only and scaled in between. A title that fits at
 * its normal width in both looks the same in both and is one text; otherwise the two cross-fade.
 */
@Composable
internal fun ExpressiveTopBarContent(
    title: String,
    state: CollapsibleTopBarState,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    expandedTitleStartPadding: Dp = 20.dp,
    collapsedTitleEndPadding: Dp = 24.dp,
    expandedTitleEndPadding: Dp = 24.dp,
    expandedTitleHeight: Dp = 88.dp,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    titleFontSizeRange: Pair<TextUnit, TextUnit> = titleStyle.fontSize * 1.2f to titleStyle.fontSize * 0.8f,
    maxLines: Int = 2,
    collapsedMaxLines: Int = 1,
    expandedSubtitleMaxLines: Int = 1,
    titleColor: ColorProducer,
    titleAlpha: () -> Float = { 1f },
    subtitleAlpha: () -> Float = { 1f - state.collapseFraction },
    marqueeCollapsedTitle: Boolean = false
) {
    val isMostlyCollapsed by remember(state) { derivedStateOf { state.collapseFraction >= 0.5f } }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val (fullExpandedFontSize, fullCollapsedFontSize) = titleFontSizeRange
    val hasChosenFont = chosenTitleFontFace() != null
    val naturalStyle = titleStyle.forTitle(titleStyle.fontSize, DefaultTitleWidthAxis)
    val naturalWidthPx = remember(title, naturalStyle, textMeasurer) {
        textMeasurer.measure(text = title, style = naturalStyle, softWrap = false, maxLines = 1).size.width
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        fun availableWidthPx(start: Dp, end: Dp): Float =
            (constraints.maxWidth - with(density) { (start + end).toPx() }).coerceAtLeast(0f)

        val expandedWidthPx = availableWidthPx(expandedTitleStartPadding, expandedTitleEndPadding)
        val collapsedWidthPx = availableWidthPx(CollapsedTitleStartPadding, collapsedTitleEndPadding)
        val expandedNaturalWidthPx = naturalWidthPx * (fullExpandedFontSize.value / titleStyle.fontSize.value)
        val collapsedNaturalWidthPx = naturalWidthPx * (fullCollapsedFontSize.value / titleStyle.fontSize.value)
        val expandedFontSize = if (hasChosenFont) {
            fullExpandedFontSize * topBarTitleScale(expandedNaturalWidthPx, expandedWidthPx)
        } else {
            fullExpandedFontSize
        }
        val collapsedFontSize = if (hasChosenFont) {
            fullCollapsedFontSize * topBarTitleScale(collapsedNaturalWidthPx, collapsedWidthPx)
        } else {
            fullCollapsedFontSize
        }
        val isOneText = expandedNaturalWidthPx <= expandedWidthPx && collapsedNaturalWidthPx <= collapsedWidthPx
        val collapsedScale = collapsedFontSize.value / expandedFontSize.value

        val currentTitleAlpha by rememberUpdatedState(titleAlpha)
        val isTitleMoving by remember(state, marqueeCollapsedTitle, collapsedMaxLines) {
            derivedStateOf {
                marqueeCollapsedTitle && collapsedMaxLines == 1 &&
                    state.collapseFraction == 1f && currentTitleAlpha() > 0f
            }
        }

        Layout(
            content = {
                BasicText(
                    text = title,
                    style = titleStyle.forTitle(
                        expandedFontSize,
                        topBarTitleWidthAxis(expandedNaturalWidthPx, expandedWidthPx)
                    ),
                    color = titleColor,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .layoutId(TopBarSlot.ExpandedTitle)
                        .hiddenFromScreenReaders(!isOneText && isMostlyCollapsed)
                )
                if (!isOneText) {
                    BasicText(
                        text = title,
                        style = titleStyle.forTitle(
                            collapsedFontSize,
                            topBarTitleWidthAxis(collapsedNaturalWidthPx, collapsedWidthPx)
                        ),
                        color = titleColor,
                        maxLines = collapsedMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .layoutId(TopBarSlot.CollapsedTitle)
                            .hiddenFromScreenReaders(!isMostlyCollapsed)
                            .albumTitleMarquee(title, isTitleMoving)
                    )
                }
                if (!subtitle.isNullOrEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (isMostlyCollapsed) 1 else expandedSubtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.layoutId(TopBarSlot.Subtitle)
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        ) { measurables, constraints ->
            fun measure(slot: TopBarSlot, maxWidth: Int, height: Dp): Placeable? =
                measurables.find(slot)?.measure(
                    Constraints(maxWidth = maxWidth, maxHeight = height.roundToPx())
                )

            val expandedTitle = measure(
                TopBarSlot.ExpandedTitle,
                // Known to fit, so a rounded pixel must not cut it off.
                if (isOneText) Constraints.Infinity else expandedWidthPx.toInt(),
                expandedTitleHeight
            )!!
            val collapsedTitle =
                measure(TopBarSlot.CollapsedTitle, collapsedWidthPx.toInt(), CollapsedTitleHeight)
            val subtitleText = measure(
                TopBarSlot.Subtitle,
                (if (isMostlyCollapsed) collapsedWidthPx else expandedWidthPx).toInt(),
                expandedTitleHeight
            )
            val collapsedTitleHeightPx = collapsedTitle?.height ?: (expandedTitle.height * collapsedScale).roundToInt()
            val isSubtitleKept =
                collapsedTitleHeightPx + (subtitleText?.height ?: 0) <= CollapsedTitleHeight.roundToPx()
            val textOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Rtl) 1f else 0f, 0f)

            layout(constraints.maxWidth, constraints.maxHeight) {
                val fraction = state.collapseFraction
                val barHeight = constraints.maxHeight - (state.maxHeightPx - state.heightPx)
                val boxHeight = lerp(expandedTitleHeight.toPx(), CollapsedTitleHeight.toPx(), fraction)
                val titleHeight = lerp(
                    expandedTitle.height.toFloat(),
                    collapsedTitleHeightPx.toFloat(),
                    fraction
                )
                // At large font sizes the collapsed bar only has room for the title.
                val subtitleVisibility = if (isSubtitleKept) 1f else 1f - fraction
                val subtitleHeight = (subtitleText?.height ?: 0) * subtitleVisibility
                // The box travels from the bottom of the open bar to the top, the texts centered in it.
                val top = (barHeight - boxHeight) * (1f - fraction) +
                    (boxHeight - titleHeight - subtitleHeight) / 2f
                val start = lerp(expandedTitleStartPadding.toPx(), CollapsedTitleStartPadding.toPx(), fraction)

                fun Placeable.placeTitle(scaleFrom: Float, scaleTo: Float, visibility: Float) =
                    placeRelativeWithLayer(start.roundToInt(), top.roundToInt()) {
                        scaleX = lerp(scaleFrom, scaleTo, fraction)
                        scaleY = scaleX
                        transformOrigin = textOrigin
                        alpha = visibility * titleAlpha()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }

                val collapsedVisibility =
                    if (collapsedTitle == null) 0f else ((fraction - 0.4f) / 0.2f).coerceIn(0f, 1f)
                expandedTitle.placeTitle(1f, collapsedScale, 1f - collapsedVisibility)
                collapsedTitle?.placeTitle(1f / collapsedScale, 1f, collapsedVisibility)
                subtitleText?.placeRelativeWithLayer(start.roundToInt(), (top + titleHeight).roundToInt()) {
                    alpha = subtitleAlpha() * subtitleVisibility
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            }
        }
    }
}

private fun List<Measurable>.find(slot: TopBarSlot): Measurable? = firstOrNull { it.layoutId == slot }

private fun Modifier.hiddenFromScreenReaders(hidden: Boolean): Modifier =
    if (hidden) clearAndSetSemantics { } else this

/** The bar's bold variable-font look of this style, spaced evenly while it is scaled. */
@Composable
private fun TextStyle.forTitle(fontSize: TextUnit, widthAxis: Float): TextStyle {
    val fontFamily = rememberTitleFont(widthAxis)
    return remember(this, fontSize, fontFamily) {
        copy(
            fontSize = fontSize,
            lineHeight = fontSize * 1.1f,
            fontWeight = FontWeight.Bold,
            fontFamily = fontFamily,
            textMotion = TextMotion.Animated
        )
    }.withTitleFont()
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun rememberTitleFont(widthAxis: Float): FontFamily =
    rememberDisplayFont(FontWeight.Bold, widthAxis) {
        FontFamily(
            Font(
                resId = R.font.gflex_variable,
                weight = FontWeight.Bold,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(FontWeight.Bold.weight),
                    FontVariation.width(widthAxis),
                    FontVariation.Setting("ROND", TitleRoundedAxis),
                    FontVariation.Setting("XTRA", TitleXtraAxis),
                    FontVariation.Setting("YOPQ", TitleYopqAxis),
                    FontVariation.Setting("YTLC", TitleYtlcAxis)
                )
            )
        )
    }
