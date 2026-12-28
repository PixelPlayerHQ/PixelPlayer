package com.pixel.player.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.data.preferences.TitleFont
import java.util.concurrent.ConcurrentHashMap


private data class VariableFontCacheKey(
    val resId: Int,
    val weight: Int,
    val widthTenths: Int,
    val grade: Int,
    val rondTenths: Int
)

private val cachedFlexFonts = ConcurrentHashMap<VariableFontCacheKey, FontFamily>()

@OptIn(ExperimentalTextApi::class)
internal fun cachedGflexFont(
    weight: Int,
    width: Float = 100f,
    rond: Float = 100f,
    grade: Int = 0
): FontFamily {
    val clampedWidth = width.coerceIn(25f, 151f)
    val key = VariableFontCacheKey(
        resId = R.font.gflex_variable,
        weight = weight,
        widthTenths = (clampedWidth * 10f).toInt(),
        grade = grade,
        rondTenths = (rond * 10f).toInt()
    )
    return cachedFlexFonts.getOrPut(key) {
        val settings = if (grade != 0) {
            FontVariation.Settings(
                FontVariation.weight(weight),
                FontVariation.width(clampedWidth),
                FontVariation.grade(grade),
                FontVariation.Setting("ROND", rond)
            )
        } else {
            FontVariation.Settings(
                FontVariation.weight(weight),
                FontVariation.width(clampedWidth),
                FontVariation.Setting("ROND", rond)
            )
        }
        FontFamily(
            androidx.compose.ui.text.font.Font(
                resId = R.font.gflex_variable,
                weight = FontWeight(weight),
                variationSettings = settings
            )
        )
    }
}

@OptIn(ExperimentalTextApi::class)
internal fun cachedGenreFont(
    weight: Int,
    width: Float = 100f,
    grade: Int = 0
): FontFamily {
    val clampedWidth = width.coerceIn(25f, 151f)
    val key = VariableFontCacheKey(
        resId = R.font.genre_variable,
        weight = weight,
        widthTenths = (clampedWidth * 10f).toInt(),
        grade = grade,
        rondTenths = Int.MIN_VALUE
    )
    return cachedFlexFonts.getOrPut(key) {
        FontFamily(
            androidx.compose.ui.text.font.Font(
                resId = R.font.genre_variable,
                weight = FontWeight(weight),
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight),
                    FontVariation.width(clampedWidth),
                    FontVariation.grade(grade)
                )
            )
        )
    }
}


@OptIn(ExperimentalTextApi::class)
val MontserratFamily = FontFamily(
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Black,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Black.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.ExtraBold.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Bold.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.SemiBold.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Medium.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Normal.weight))
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Light,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Light.weight))
    ),
)

val ExpTitleTypography: Typography
    @Composable @ReadOnlyComposable
    get() = if (LocalUseSystemFont.current) SystemExpTitleTypography else BundledExpTitleTypography

private val BundledExpTitleTypography = expressTitleTypography(MontserratFamily)
private val SystemExpTitleTypography = expressTitleTypography(FontFamily.Default)

private fun expressTitleTypography(fontFamily: FontFamily) = Typography(
    displayLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 60.sp,
        textGeometricTransform = TextGeometricTransform(scaleX = 1.5f),
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    ),
    displayMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 50.sp,
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    ),
    titleMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        textGeometricTransform = TextGeometricTransform(scaleX = 1.3f),
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
)

private const val RoundedSansFlexRond = 100f

val RoundedSans: FontFamily
    @Composable @ReadOnlyComposable
    get() = if (LocalUseSystemFont.current) FontFamily.Default else BundledRoundedSans

@Composable
internal fun rememberDisplayFont(vararg keys: Any, bundledFont: () -> FontFamily): FontFamily =
    if (LocalUseSystemFont.current) FontFamily.Default else remember(*keys, calculation = bundledFont)

@Composable
internal fun TextStyle.withInterfaceFont(): TextStyle =
    if (LocalUseSystemFont.current) remember(this) { copy(fontFamily = FontFamily.Default) } else this

/** The font the user chose for the large titles. */
internal val LocalTitleFont = staticCompositionLocalOf { TitleFont.DEFAULT }

/** Whether album titles differ in width, weight and slant while no title font is chosen. */
internal val LocalVariedAlbumTitles = staticCompositionLocalOf { true }

/** A font for all large titles and the weight it is drawn in. */
internal class TitleFontFace(val family: FontFamily, val weight: FontWeight)

/**
 * One font per choice, shared by all titles: every set of axes is a typeface of its own, built on
 * the main thread, and Compose keeps only 16.
 */
private val titleFontFaces: Map<TitleFont, TitleFontFace> by lazy(LazyThreadSafetyMode.NONE) {
    TitleFont.entries.mapNotNull { font -> buildTitleFontFace(font)?.let { font to it } }.toMap()
}

private fun buildTitleFontFace(font: TitleFont): TitleFontFace? = when (font) {
    TitleFont.DEFAULT -> null
    TitleFont.ROUNDED -> flexTitleFace(weight = 750, width = 108f, rond = 100f)
    TitleFont.WIDE -> flexTitleFace(weight = 900, width = 151f)
    TitleFont.CONDENSED -> flexTitleFace(weight = 750, width = 30f)
    TitleFont.SLANTED -> flexTitleFace(weight = 700, width = 112f, slant = -10f, rond = 100f)
    // Another design, not only a thinner one.
    TitleFont.LIGHT -> TitleFontFace(cachedGenreFont(weight = 250), FontWeight(250))
    TitleFont.GEOMETRIC -> flexTitleFace(weight = 500, width = 100f)
    TitleFont.SERIF -> TitleFontFace(FontFamily.Serif, FontWeight.Bold)
}

@OptIn(ExperimentalTextApi::class)
private fun flexTitleFace(weight: Int, width: Float, slant: Float = 0f, rond: Float = 0f): TitleFontFace {
    val fontWeight = FontWeight(weight)
    val font = androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = fontWeight,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.width(width),
            FontVariation.slant(slant),
            FontVariation.Setting("ROND", rond)
        )
    )
    return TitleFontFace(FontFamily(font), fontWeight)
}

/** The font chosen for large titles, or null while each keeps its own or the system font is used. */
@Composable
@ReadOnlyComposable
internal fun chosenTitleFontFace(): TitleFontFace? =
    if (LocalUseSystemFont.current) null else titleFontFaces[LocalTitleFont.current]

/**
 * This style of a large title in the font the user chose. Its size and line height stay. Titles
 * that ask for a bolder weight are not made bold artificially.
 */
@Composable
internal fun TextStyle.withTitleFont(): TextStyle {
    val face = chosenTitleFontFace() ?: return withInterfaceFont()
    return remember(this, face) {
        copy(fontFamily = face.family, fontWeight = face.weight, fontSynthesis = FontSynthesis.None)
    }
}

@OptIn(ExperimentalTextApi::class)
private val BundledRoundedSans = FontFamily(
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Light,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.Light.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.Normal.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.Medium.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.SemiBold.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.Bold.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
    androidx.compose.ui.text.font.Font(
        resId = R.font.gflex_variable,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(FontWeight.ExtraBold.weight),
            FontVariation.Setting("ROND", RoundedSansFlexRond)
        )
    ),
)

val Typography = appTypography(BundledRoundedSans).withEmphasizedStyles()
internal val SystemTypography = appTypography(FontFamily.Default).withEmphasizedStyles()

/**
 * Derives the emphasized styles from the baseline ones. Material copies the baseline into every
 * emphasized style it is not given, which would make the two look the same.
 */
private fun Typography.withEmphasizedStyles() = copy(
    displayLargeEmphasized = displayLarge.copy(fontWeight = FontWeight.ExtraBold),
    displayMediumEmphasized = displayMedium.copy(fontWeight = FontWeight.ExtraBold),
    displaySmallEmphasized = displaySmall.copy(fontWeight = FontWeight.SemiBold),
    headlineLargeEmphasized = headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMediumEmphasized = headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmallEmphasized = headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLargeEmphasized = titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMediumEmphasized = titleMedium.copy(fontWeight = FontWeight.Bold),
    titleSmallEmphasized = titleSmall.copy(fontWeight = FontWeight.Bold),
    bodyLargeEmphasized = bodyLarge.copy(fontWeight = FontWeight.Medium),
    bodyMediumEmphasized = bodyMedium.copy(fontWeight = FontWeight.Medium),
    bodySmallEmphasized = bodySmall.copy(fontWeight = FontWeight.Medium),
    labelLargeEmphasized = labelLarge.copy(fontWeight = FontWeight.Bold),
    labelMediumEmphasized = labelMedium.copy(fontWeight = FontWeight.Bold),
    labelSmallEmphasized = labelSmall.copy(fontWeight = FontWeight.Bold)
)

private fun appTypography(fontFamily: FontFamily) = Typography(
    displayLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 56.sp,
        letterSpacing = 0.sp
    ),
    displayMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 38.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)
