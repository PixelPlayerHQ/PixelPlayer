package com.pixel.player.presentation.screens.search.components

import android.util.LruCache
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.presentation.components.WholeWordAutoSize
import java.text.BreakIterator

object GenreTypography {

    /**
     * A genre tile title: the name, its display style, how many lines it may take, and the
     * bounds [autoSize] shrinks the style within so the name fits the tile.
     */
    data class TitlePresentation(
        val text: String,
        val style: TextStyle,
        val maxLines: Int,
        val autoSize: WholeWordAutoSize
    )

    /** The style of a title on its own line. Unless [isVaried], all titles share one font. */
    fun getGenreStyle(genreId: String, genreName: String, isVaried: Boolean): TextStyle {
        val profile = GenreTitleProfile.from(normalize(genreName))
        return buildStyle(
            id = if (isVaried) genreId else "",
            profile = profile,
            isGridView = true,
            // A title of its own line keeps a wide font, also when the name is long.
            face = if (profile.isDense || !isVaried) TitleFace.MEDIUM else TitleFace.WIDE
        )
    }

    /**
     * Resolves the card title without synchronous text measurement.
     *
     * An earlier card path tried several variable-font styles and every word break through
     * TextMeasurer during composition, loading a typeface per style; a handful of visible cards
     * was enough to block a low-end device's first Search frame. This picks one style from the
     * name's shape instead, and [WholeWordAutoSize] fits it to the tile in the layout phase by
     * changing only the font size: grid tiles may wrap onto a second line between words, list
     * rows keep one line, and a name that still does not fit at the smallest size ellipsizes.
     */
    fun resolveTitlePresentationFast(
        genreId: String,
        genreName: String,
        isGridView: Boolean,
    ): TitlePresentation {
        val normalizedName = normalize(genreName)
        val profile = GenreTitleProfile.from(normalizedName)
        val style = buildStyle(
            id = genreId,
            profile = profile,
            isGridView = isGridView,
            face = when {
                profile.isVeryDense -> TitleFace.NARROW
                profile.isDense -> TitleFace.MEDIUM
                else -> TitleFace.WIDE
            }
        )
        val maxFontSizeSp = style.fontSize.value
        // A name with nowhere to break gets one line: past the smallest size, the line breaker
        // would split it inside the word, and one line ellipsizes instead.
        val maxLines = if (isGridView && hasLineBreakOpportunity(normalizedName)) {
            GRID_TITLE_MAX_LINES
        } else {
            SINGLE_TITLE_LINE
        }
        return TitlePresentation(
            text = normalizedName,
            style = style.scalingWithFontSize(),
            maxLines = maxLines,
            autoSize = WholeWordAutoSize(
                maxFontSizeSp = maxFontSizeSp,
                minFontSizeSp = (maxFontSizeSp * MIN_TITLE_SCALE)
                    .coerceAtLeast(MIN_TITLE_FONT_SIZE_SP)
                    .coerceAtMost(maxFontSizeSp),
                singleLineMinFontSizeSp = maxFontSizeSp * SINGLE_LINE_MIN_TITLE_SCALE
            )
        )
    }

    private val whitespace = Regex("\\s+")

    private fun normalize(genreName: String): String = genreName.trim().replace(whitespace, " ")

    private fun hasLineBreakOpportunity(text: String): Boolean {
        if (text.isEmpty()) return false
        val lineBreaks = BreakIterator.getLineInstance().apply { setText(text) }
        val firstBreak = lineBreaks.following(0)
        return firstBreak != BreakIterator.DONE && firstBreak < text.length
    }

    /**
     * Expresses the spacing in em so it follows the size auto-sizing picks, and wraps only at
     * word boundaries with no inserted hyphens.
     */
    private fun TextStyle.scalingWithFontSize(): TextStyle = copy(
        lineHeight = TITLE_LINE_HEIGHT_EM.em,
        letterSpacing = (letterSpacing.value / fontSize.value).em,
        lineBreak = LineBreak.Simple,
        hyphens = Hyphens.None
    )

    private const val GRID_TITLE_MAX_LINES = 2
    private const val SINGLE_TITLE_LINE = 1
    private const val TITLE_LINE_HEIGHT_EM = 0.92f
    private const val SINGLE_LINE_MIN_TITLE_SCALE = 0.8f
    private const val MIN_TITLE_SCALE = 0.35f
    private const val MIN_TITLE_FONT_SIZE_SP = 10f

    private fun buildStyle(id: String, profile: GenreTitleProfile, isGridView: Boolean, face: TitleFace): TextStyle {
        val baseFontSize = when {
            isGridView && profile.isVeryDense -> 24f
            isGridView && profile.isDense -> 26f
            isGridView && profile.isCompact -> 30f
            isGridView -> 28f
            profile.isVeryDense -> 24f
            profile.isDense -> 27f
            else -> 30f
        }
        val fontSize = baseFontSize + when {
            face == TitleFace.NARROW -> -4f
            face == TitleFace.MEDIUM -> 0f
            profile.isCompact -> 1.5f
            else -> 0.5f
        }
        val font = face.fonts[Math.floorMod(id.hashCode(), face.fonts.size)]
        return TextStyle(
            fontFamily = font.family,
            fontWeight = FontWeight(font.weight),
            fontSize = fontSize.sp,
            lineHeight = (fontSize * TITLE_LINE_HEIGHT_EM).sp,
            letterSpacing = when (face) {
                TitleFace.WIDE -> (-0.7).sp
                TitleFace.MEDIUM -> (-0.45).sp
                TitleFace.NARROW -> (-0.18).sp
            }
        )
    }

    /**
     * The fonts of the titles, by how much room the name needs. Android builds a typeface for every
     * combination of axes while the first text with it is measured, and Compose keeps only 16, so
     * all titles share these twelve.
     */
    private enum class TitleFace(val fonts: List<GenreFont>) {
        WIDE(
            listOf(
                GenreFont(weight = 730, width = 148f, slant = 0f, grade = 40, rond = 40f, xtra = 534f, yopq = 100f, ytlc = 516f),
                GenreFont(weight = 640, width = 136f, slant = -4f, grade = 0, rond = 90f, xtra = 520f, yopq = 92f, ytlc = 500f),
                GenreFont(weight = 690, width = 142f, slant = -8f, grade = -40, rond = 62f, xtra = 508f, yopq = 84f, ytlc = 522f),
                GenreFont(weight = 590, width = 130f, slant = -12f, grade = 55, rond = 24f, xtra = 528f, yopq = 96f, ytlc = 494f)
            )
        ),
        MEDIUM(
            listOf(
                GenreFont(weight = 680, width = 130f, slant = 0f, grade = 20, rond = 50f, xtra = 528f, yopq = 98f, ytlc = 508f),
                GenreFont(weight = 620, width = 122f, slant = -4f, grade = 0, rond = 100f, xtra = 514f, yopq = 90f, ytlc = 494f),
                GenreFont(weight = 650, width = 126f, slant = -8f, grade = -20, rond = 74f, xtra = 504f, yopq = 82f, ytlc = 514f),
                GenreFont(weight = 570, width = 116f, slant = -12f, grade = 28, rond = 38f, xtra = 522f, yopq = 94f, ytlc = 488f)
            )
        ),
        NARROW(
            listOf(
                GenreFont(weight = 600, width = 84f, slant = 0f, grade = 12, rond = 34f, xtra = 508f, yopq = 88f, ytlc = 498f),
                GenreFont(weight = 540, width = 76f, slant = -2f, grade = 0, rond = 64f, xtra = 498f, yopq = 82f, ytlc = 484f),
                GenreFont(weight = 570, width = 80f, slant = -4f, grade = -14, rond = 46f, xtra = 490f, yopq = 78f, ytlc = 504f),
                GenreFont(weight = 510, width = 74f, slant = -6f, grade = 16, rond = 26f, xtra = 502f, yopq = 86f, ytlc = 478f)
            )
        )
    }

    /** One set of `gflex_variable` axes. */
    @OptIn(ExperimentalTextApi::class)
    private class GenreFont(
        val weight: Int,
        width: Float,
        slant: Float,
        grade: Int,
        rond: Float,
        xtra: Float,
        yopq: Float,
        ytlc: Float
    ) {
        val family = FontFamily(
            Font(
                resId = R.font.gflex_variable,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight),
                    FontVariation.width(width),
                    FontVariation.slant(slant),
                    FontVariation.grade(grade),
                    FontVariation.Setting("ROND", rond),
                    FontVariation.Setting("XTRA", xtra),
                    FontVariation.Setting("YOPQ", yopq),
                    FontVariation.Setting("YTLC", ytlc)
                )
            )
        )
    }

    private data class GenreTitleProfile(
        val totalChars: Int,
        val wordCount: Int,
        val longestWord: Int
    ) {
        val isCompact: Boolean = totalChars <= 8 && wordCount <= 2 && longestWord <= 8
        val isDense: Boolean = totalChars >= 14 || wordCount >= 3 || longestWord >= 10
        val isVeryDense: Boolean = totalChars >= 18 || wordCount >= 4 || longestWord >= 13

        companion object {
            fun from(text: String): GenreTitleProfile {
                val words = text.split(" ").filter { it.isNotBlank() }
                return GenreTitleProfile(
                    totalChars = text.length,
                    wordCount = words.size,
                    longestWord = words.maxOfOrNull { it.length } ?: text.length
                )
            }
        }
    }
}

/**
 * [autoSize] that remembers the size it found for a title in [style], also after the title left the
 * screen: finding it lays the title out several times.
 */
internal data class RememberedTitleSize(
    private val autoSize: WholeWordAutoSize,
    private val style: TextStyle,
    private val maxLines: Int
) : TextAutoSize {

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        val title = MeasuredTitle(this@RememberedTitleSize, text.text, constraints, density, fontScale)
        foundSizes.get(title)?.let { size ->
            // Compose draws this scope's last layout if its font size matches, even if it was made
            // for another width.
            performLayout(constraints, text, size)
            return size
        }
        val scope = this
        return with(autoSize) { scope.getFontSize(constraints, text) }.also { foundSizes.put(title, it) }
    }

    /** Everything that decides whether a title fits at a size. */
    private data class MeasuredTitle(
        val title: RememberedTitleSize,
        val text: String,
        val constraints: Constraints,
        val density: Float,
        val fontScale: Float
    )

    private companion object {
        val foundSizes = LruCache<MeasuredTitle, TextUnit>(256)
    }
}
