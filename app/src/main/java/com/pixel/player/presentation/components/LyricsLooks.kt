package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.data.preferences.LyricsFont
import com.pixel.player.data.preferences.LyricsLineLook
import com.pixel.player.data.preferences.LyricsTextEffect
import com.pixel.player.data.preferences.LyricsTypography

/**
 * The styles of synced lyrics when the user changed how they look. [waiting] is null when lines that
 * are not being sung look like the current one.
 */
@Immutable
internal data class LyricLooks(val current: TextStyle, val waiting: TextStyle?)

/**
 * The looks [typography] makes of this style. With [keepsOneWeight] a line whose weight the user did
 * not choose is bold before it is sung too.
 */
internal fun TextStyle.lyricLooks(
    typography: LyricsTypography,
    keepsOneWeight: Boolean,
    density: Density
): LyricLooks {
    val waiting = withLook(
        look = typography.upcoming,
        automaticWeight = if (keepsOneWeight) FontWeight.Bold else FontWeight.Normal,
        density = density
    )
    val current = enlargedBy(typography.currentExtraSizeSp).withLook(typography.current, FontWeight.Bold, density)
    return LyricLooks(current = current, waiting = waiting.takeIf { it != current })
}

/** The style of lyrics without timings, which look like lines waiting to be sung. */
internal fun TextStyle.plainLyricsStyle(typography: LyricsTypography, density: Density): TextStyle =
    if (typography.upcoming.isPlain) {
        this
    } else {
        withLook(typography.upcoming, automaticWeight = fontWeight ?: FontWeight.Normal, density = density)
    }

private fun TextStyle.enlargedBy(extraSizeSp: Float): TextStyle {
    if (extraSizeSp == 0f) return this
    val factor = (fontSize.value + extraSizeSp) / fontSize.value
    return copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
}

private fun TextStyle.withLook(look: LyricsLineLook, automaticWeight: FontWeight, density: Density): TextStyle = copy(
    fontFamily = look.font.family(appFont = fontFamily),
    fontWeight = look.weight?.let(::FontWeight) ?: automaticWeight,
    drawStyle = if (look.effect == LyricsTextEffect.OUTLINE) {
        lyricOutline(widthPx = with(density) { fontSize.toPx() } * OUTLINE_WIDTH_EM * look.outlineStrength)
    } else {
        null
    }
)

/** Romanization and translation below a line in this style. */
internal fun TextStyle.asSecondaryLyrics(): TextStyle = copy(
    fontSize = (fontSize.value * SECONDARY_FONT_SCALE).sp,
    fontWeight = FontWeight.Normal,
    drawStyle = outlineScaledBy(SECONDARY_FONT_SCALE)
)

/** Backing vocals below a line in this style. */
internal fun TextStyle.asBackgroundVocals(): TextStyle = copy(
    fontSize = (fontSize.value * BACKGROUND_VOCALS_FONT_SCALE).sp,
    lineHeight = (lineHeight.value * BACKGROUND_VOCALS_FONT_SCALE).sp,
    fontWeight = FontWeight.Normal,
    drawStyle = outlineScaledBy(BACKGROUND_VOCALS_FONT_SCALE)
)

private const val SECONDARY_FONT_SCALE = 0.75f

/** Backing vocals are drawn smaller than the line they accompany. */
private const val BACKGROUND_VOCALS_FONT_SCALE = 0.72f

/** Width of an outline for each step of its strength, relative to the font size. */
private const val OUTLINE_WIDTH_EM = 0.012f

/** Half of the stroke falls inside the letters, where it is erased, so it is twice as wide. */
private fun lyricOutline(widthPx: Float) = Stroke(width = widthPx * 2f, join = StrokeJoin.Round)

private fun TextStyle.outlineScaledBy(factor: Float) =
    (drawStyle as? Stroke)?.let { Stroke(width = it.width * factor, join = it.join) } ?: drawStyle

internal val TextStyle.isOutlined: Boolean get() = drawStyle is Stroke

/**
 * Erasing the inside of outlined letters needs a layer, or it would erase what is behind the lyrics.
 * It has to be large enough for everything the lyrics draw, because it clips to its bounds.
 */
internal fun Modifier.outlinedLyricsLayer(isOutlined: Boolean): Modifier =
    if (isOutlined) graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else this

/**
 * Leaves only what is outside the letters of [layout]. The letters of variable fonts are built from
 * parts that overlap, and stroking them alone would also show the edges of those parts.
 */
internal fun DrawScope.eraseLetters(layout: TextLayoutResult) {
    // The paint of a text keeps the shadow of the glow drawn before, so it has to be cleared here.
    drawText(layout, color = Color.Black, shadow = Shadow.None, drawStyle = Fill, blendMode = BlendMode.DstOut)
}

/** Emoji have no outline to leave behind, so erasing the letters of this text would remove them. */
internal fun String.holdsEmoji(): Boolean = any { it in '\uD83C'..'\uD83E' || it == '\uFE0F' }

/** A text of the lyrics, filled or outlined as its [style] says. */
@Composable
internal fun LyricText(
    text: String,
    style: TextStyle,
    color: ColorProducer,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    if (!style.isOutlined) {
        Text(
            text = text,
            style = style,
            color = color,
            textAlign = textAlign,
            onTextLayout = onTextLayout,
            modifier = modifier
        )
        return
    }

    val holder = remember { LatestTextLayout() }
    val erasesLetters = remember(text) { !text.holdsEmoji() }
    Text(
        text = text,
        style = style,
        color = color,
        textAlign = textAlign,
        onTextLayout = { layout ->
            holder.layout = layout
            onTextLayout?.invoke(layout)
        },
        modifier = modifier.drawWithContent {
            drawContent()
            if (erasesLetters) holder.layout?.let { eraseLetters(it) }
        }
    )
}

private class LatestTextLayout {
    var layout: TextLayoutResult? = null
}

/**
 * The [waiting] look a line fades out of while [focus] goes from 0 to 1. Both looks are laid out all
 * the time and only their opacity changes, so a line is as tall before it is sung as during it and
 * the list neither jumps nor measures anything when the current line changes.
 */
@Stable
internal class LyricLookFade(val waiting: TextStyle, val focus: State<Float>)

/** For text in the look of the line being sung. */
internal fun Modifier.sungLook(fade: LyricLookFade): Modifier = graphicsLayer {
    alpha = fade.focus.value
    // Does not clip the glow and the rise of the words, unlike a buffer of their own.
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** For the same text in the waiting look. */
internal fun Modifier.waitingLook(fade: LyricLookFade): Modifier = graphicsLayer {
    alpha = 1f - fade.focus.value
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** One of the texts below or in a line: in [style], or fading between that and the waiting look. */
@Composable
internal fun LyricLookText(
    text: String,
    style: TextStyle,
    fade: LyricLookFade?,
    color: ColorProducer,
    lyricsAlignment: String,
    modifier: Modifier = Modifier
) {
    val textAlign = lyricsTextAlign(lyricsAlignment)
    if (fade == null) {
        LyricText(text = text, style = style, color = color, textAlign = textAlign, modifier = modifier)
        return
    }

    val rows = remember(text, style, fade.waiting) { SharedLyricRows(text) }
    val sungText = remember(rows, rows.currentBreaks) { rows.broken(rows.currentBreaks) }
    val waitingText = remember(rows, rows.waitingBreaks) { rows.broken(rows.waitingBreaks) }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = lookAlignment(lyricsAlignment)) {
        LyricText(
            text = sungText,
            style = style,
            color = color,
            textAlign = textAlign,
            onTextLayout = rows::onCurrentLayout,
            modifier = Modifier
                .sungLook(fade)
                .clearAndSetSemantics { this.text = AnnotatedString(text) }
        )
        LyricText(
            text = waitingText,
            style = fade.waiting,
            color = color,
            textAlign = textAlign,
            onTextLayout = rows::onWaitingLayout,
            modifier = Modifier
                .waitingLook(fade)
                .clearAndSetSemantics { }
        )
    }
}

private fun lookAlignment(lyricsAlignment: String): Alignment = when (lyricsAlignment) {
    "center" -> Alignment.Center
    "right" -> AbsoluteAlignment.CenterRight
    else -> AbsoluteAlignment.CenterLeft
}

/**
 * Where [text] breaks into rows in two looks. The look that needs more room breaks by itself and the
 * other one breaks where it does, so no word moves to another row when the line changes its look.
 */
@Stable
internal class SharedLyricRows(private val text: String) {
    private var current: NaturalRows? = null
    private var waiting: NaturalRows? = null
    private var directionMark = LEFT_TO_RIGHT_MARK

    /** The breaks to write into the text of each look; none for the one that breaks by itself. */
    var currentBreaks by mutableStateOf(NoBreaks, SameBreaks)
        private set
    var waitingBreaks by mutableStateOf(NoBreaks, SameBreaks)
        private set

    fun onCurrentLayout(layout: TextLayoutResult) {
        current = naturalRows(layout) ?: return
        share()
    }

    fun onWaitingLayout(layout: TextLayoutResult) {
        waiting = naturalRows(layout) ?: return
        share()
    }

    fun broken(breaks: IntArray): String =
        if (breaks.isEmpty()) text else WrappedLyricText(text, breaks, directionMark).text

    /** Null for a text that was already broken for the other look. */
    private fun naturalRows(layout: TextLayoutResult): NaturalRows? {
        if (layout.layoutInput.text.text != text) return null
        directionMark = if (layout.getParagraphDirection(0) == ResolvedTextDirection.Rtl) {
            RIGHT_TO_LEFT_MARK
        } else {
            LEFT_TO_RIGHT_MARK
        }
        return NaturalRows(widthPx = layout.multiParagraph.maxIntrinsicWidth, breaks = layout.softWraps())
    }

    private fun share() {
        val current = current ?: return
        val waiting = waiting ?: return
        val currentIsWider = current.widthPx >= waiting.widthPx
        currentBreaks = if (currentIsWider) NoBreaks else waiting.breaks
        waitingBreaks = if (currentIsWider) current.breaks else NoBreaks
    }

    /** The rows of the unbroken text, and how wide it is on a single one. */
    private class NaturalRows(val widthPx: Float, val breaks: IntArray)

    private object SameBreaks : SnapshotMutationPolicy<IntArray> {
        override fun equivalent(a: IntArray, b: IntArray): Boolean = a.contentEquals(b)
    }

    private companion object {
        val NoBreaks = IntArray(0)
    }
}

/** The family for this choice, whose typefaces are only built for the weights that are shown. */
private fun LyricsFont.family(appFont: FontFamily?): FontFamily? = when (this) {
    LyricsFont.APP -> appFont
    LyricsFont.SYSTEM -> FontFamily.Default
    LyricsFont.CLEAN -> CleanFont
    LyricsFont.WIDE -> WideFont
    LyricsFont.NARROW -> NarrowFont
    LyricsFont.SLANTED -> SlantedFont
    LyricsFont.POSTER -> PosterFont
    LyricsFont.TALL -> TallFont
}

private val CleanFont by lazy { flexFamily() }
private val WideFont by lazy { flexFamily(width = 135f, roundness = 100f) }
private val NarrowFont by lazy { flexFamily(width = 72f, roundness = 100f) }
private val SlantedFont by lazy { flexFamily(slant = -10f, roundness = 100f) }
private val PosterFont by lazy { genreFamily(width = 151f, grade = 100) }
private val TallFont by lazy { genreFamily(width = 45f, grade = 0) }

@OptIn(ExperimentalTextApi::class)
private fun flexFamily(width: Float = 100f, slant: Float = 0f, roundness: Float = 0f) =
    variableFamily(R.font.gflex_variable) { weight ->
        FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.width(width),
            FontVariation.slant(slant),
            FontVariation.Setting("ROND", roundness)
        )
    }

@OptIn(ExperimentalTextApi::class)
private fun genreFamily(width: Float, grade: Int) = variableFamily(R.font.genre_variable) { weight ->
    FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.width(width),
        FontVariation.grade(grade)
    )
}

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int, axes: (weight: Int) -> FontVariation.Settings) = FontFamily(
    LyricsLineLook.WEIGHTS.map { weight ->
        Font(resId = resId, weight = FontWeight(weight), variationSettings = axes(weight))
    }
)
