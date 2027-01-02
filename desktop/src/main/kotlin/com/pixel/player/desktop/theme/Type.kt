package com.pixel.player.desktop.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Typeface
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation
import org.jetbrains.skia.Typeface as SkiaTypeface

/**
 * The text styles of the design, all in Google Sans Flex. Figures that change or stand in a column
 * have one width. Every combination of axes is a typeface of its own that shares the data of the file.
 *
 * Sizes that follow the window are set with [TextStyle.copy] where they are used.
 */
object Type {
    val Wordmark = words(20, 740, width = 112, round = 100, line = 1.12, tracking = -0.045)
    val Section = words(38, 755, width = 112, round = 100, line = 1.12, tracking = -0.035)
    val AlbumHeading = Section
    val FirstRun = words(65, 755, width = 112, round = 100, line = 1.02, tracking = -0.05)
    val SongTitle = words(36, 740, round = 95, line = 1.12, tracking = -0.03)
    val QueueTitle = words(24, 730, round = 90, line = 1.12, tracking = -0.025)
    val UpNext = words(17, 755, width = 112, round = 100, line = 1.12, tracking = -0.02)
    val DialogTitle = UpNext.copy(fontSize = 23.sp)
    val SettingsSection = UpNext.copy(fontSize = 18.sp)
    val SettingsLabel = words(14.5, 540)
    val SettingsDetail = words(12.5, 450)
    val FieldLabel = words(13, 560)
    val Field = words(15, 465)
    val FieldStatus = words(13, 550, line = 1.3)
    val ServerName = words(18, 680, line = 1.3, tracking = -0.015)
    val Navigation = words(15, 520)
    val NavigationSelected = words(15, 690)
    val SidebarHeading = words(13, 600)
    val Playlist = words(14, 520)
    val Action = words(14, 650)
    val Button = words(14, 580)
    val Tab = words(13, 580)
    val TabSelected = words(13, 720)
    val Menu = words(14, 510)
    val MenuHint = words(12, 450)
    val MenuSource = words(15, 620)
    val Body = words(14, 450)
    val Shortcut = words(12, 500)
    val ColumnHeader = words(12.5, 575)
    val RowTitle = words(14, 585)
    val RowTitlePlaying = words(14, 740)
    val RowText = words(14, 440)
    val GridTitle = words(15.5, 665, width = 95, round = 70, tracking = -0.01)
    val GridArtist = Body
    val ArtistName = RowTitle.copy(lineHeight = 18.sp)
    val Initials = words(16, 650)
    val Monogram = words(18, 665)
    val EmptyTitle = words(17, 630)
    /** Explains an [EmptyTitle], and a name that was cut in its tooltip. */
    val Note = Body.copy(lineHeight = 19.sp)
    /** In place of the queue or the lyrics. */
    val StageMessage = words(16, 520).copy(lineHeight = 22.sp)
    val QueueItem = words(14, 630, line = 1.26)
    val QueueArtist = words(13, 450, line = 1.26)
    val FooterTitle = words(17, 680, line = 1.26, tracking = -0.02)
    val FooterArtist = words(14, 450, line = 1.26)
    val MiniTitle = words(16, 680, line = 1.26)
    /** From 560 at rest to 780 for the current line, and the weights between them that it passes. */
    fun lyric(weight: Int) = words(31, weight, round = 92, line = 1.23, tracking = -0.022)

    val RowFigure = figures(13, 480)
    val RowFormat = words(13, 480)
    val SmallTime = figures(12, 450)
    /** The times of the full window player and the values of the equalizer. */
    val LargeFigure = figures(14, 550)
    /** A number that changes in a line of a form, such as the minutes of the sleep timer. */
    val FormFigure = figures(14, 540)
    val Summary = words(13, 450)
    val Frequency = words(14, 550)
    val Quality = words(12, 590, line = 1.0)
    val FileFacts = words(14, 450).copy(lineHeight = 19.sp)
}

private val centered = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Plain grey edges. The default asks macOS for its font smoothing, which makes every weight look heavier. */
@OptIn(ExperimentalTextApi::class)
private val plainEdges = PlatformTextStyle(
    spanStyle = null,
    paragraphStyle = PlatformParagraphStyle(
        FontRasterizationSettings(
            smoothing = FontSmoothing.AntiAlias,
            hinting = FontHinting.None,
            subpixelPositioning = true,
            autoHintingForced = false,
        ),
    ),
)

private fun words(
    size: Number,
    weight: Int,
    width: Int = 100,
    round: Int = 55,
    line: Double = 1.35,
    tracking: Double = 0.0,
) = TextStyle(
    fontSize = size.toFloat().sp,
    lineHeight = line.em,
    letterSpacing = tracking.spacing,
    fontFamily = GoogleSansFlex.family("wght" to weight, "wdth" to width, "ROND" to round),
    fontWeight = FontWeight(weight),
    lineHeightStyle = centered,
    platformStyle = plainEdges,
)

private fun figures(size: Int, weight: Int) = words(size, weight).copy(fontFeatureSettings = "lnum, tnum")

private val Double.spacing get() = if (this == 0.0) TextUnit.Unspecified else em

private val GoogleSansFlex = VariableFont("font/gflex_variable.ttf")

/**
 * Compose's own resource fonts cache by file and weight only and would mix up two styles that
 * differ in another axis, and they keep the whole file in memory once per style.
 */
private class VariableFont(private val resource: String) {
    private val base: SkiaTypeface by lazy(LazyThreadSafetyMode.NONE) {
        val bytes = checkNotNull(VariableFont::class.java.classLoader.getResourceAsStream(resource)) { resource }
            .use { it.readBytes() }
        checkNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(bytes))) { resource }
    }
    private val families = HashMap<String, FontFamily>()

    fun family(vararg axes: Pair<String, Int>): FontFamily {
        val name = axes.joinToString(prefix = resource, separator = "") { (axis, value) -> " $axis$value" }
        return families.getOrPut(name) {
            val variations = Array(axes.size) { FontVariation(axes[it].first, axes[it].second.toFloat()) }
            FontFamily(Typeface(base.makeClone(variations, 0), name))
        }
    }
}
