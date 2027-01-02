package com.pixel.player.desktop.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.materialkolor.dynamiccolor.ColorSpec.SpecVersion
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeTonalSpot
import kotlin.math.roundToInt

/** [Ground] is the primary palette of the cover. Unlike [Primary] it stays grey with a grey cover. */
internal enum class Tones { Neutral, NeutralVariant, Primary, Secondary, Tertiary, Ground }

/** The colour tokens of the design, each a tone of one of the five palettes of a cover. */
enum class ColorRole(private val source: Tones, private val dark: Int, private val light: Int) {
    /** Window, sidebar, toolbar, footer and first run. */
    Shell(Tones.NeutralVariant, 10, 94),
    /** Library, grid, mixer, dialog field. */
    Surface(Tones.Neutral, 5, 99),
    /** Search, quiet actions, quality chip, missing art, inactive rails. */
    Raised(Tones.NeutralVariant, 17, 90),
    /** Menus and dialogs. */
    Popup(Tones.NeutralVariant, 20, 98),
    Ink(Tones.Neutral, 94, 10),
    Text(Tones.NeutralVariant, 80, 32),
    Muted(Tones.NeutralVariant, 68, 41),
    Line(Tones.NeutralVariant, 24, 87),
    Primary(Tones.Primary, 80, 40),
    OnPrimary(Tones.Primary, 20, 100),
    Accent(Tones.Tertiary, 85, 40),
    OnAccent(Tones.Tertiary, 20, 100),
    /** Active navigation and enabled toggles. */
    Tonal(Tones.Primary, 30, 90),
    OnTonal(Tones.Primary, 90, 20),
    /** Selected rows. */
    Select(Tones.Secondary, 24, 92),
    /** Queue and lyrics background, end of the album wash. */
    Dock(Tones.Secondary, 14, 96),
    /** Record side, mini window, start of the album wash. */
    Hero(Tones.Ground, 22, 87),
    /** Reading side of the full window player. */
    Stage(Tones.Secondary, 10, 97),
    StageText(Tones.Ground, 92, 16),
    StageSub(Tones.Secondary, 80, 38),
    StageButton(Tones.Secondary, 21, 90),
    /** Current lyric, cookie edge, album artist. */
    StageAlt(Tones.Primary, 80, 36),
    /** Saved heart on the record side. */
    StageAccent(Tones.Tertiary, 85, 40);

    internal fun argb(palettes: Palettes, isDark: Boolean): Int = palettes[source].tone(if (isDark) dark else light)
}

/** What the colours of the app are made from: the main colour of a cover (ARGB). */
@Immutable
data class ColorSeed(val argb: Int) {
    companion object {
        /** The colours of the design for a song without a cover and before the first one plays. */
        val Default = ColorSeed(0xFFB5B0F2.toInt())
    }
}

internal class Palettes(private val all: List<TonalPalette>) {
    operator fun get(source: Tones): TonalPalette = all[source.ordinal]
}

/**
 * Material's Tonal Spot. It gives every seed the same chroma, so a grey one gets neutral surfaces of
 * its own and the default colours for what can be clicked and what plays.
 */
private fun ColorSeed.palettes(): Palettes {
    val color = Hct.fromInt(argb)
    if (color.chroma < MIN_CHROMA) {
        fun tinted(most: Double) = TonalPalette.fromHueAndChroma(color.hue, color.chroma.coerceAtMost(most))
        val default = ColorSeed.Default.palettes()
        return Palettes(
            listOf(tinted(1.5), tinted(2.5), default[Tones.Primary], tinted(4.0), default[Tones.Tertiary], tinted(6.0)),
        )
    }
    // The palettes are the same for both themes, only the tones differ.
    val scheme = SchemeTonalSpot(color, isDark = true, 0.0, SpecVersion.SPEC_2021)
    return Palettes(
        listOf(
            scheme.neutralPalette,
            scheme.neutralVariantPalette,
            scheme.primaryPalette,
            scheme.secondaryPalette,
            scheme.tertiaryPalette,
            scheme.primaryPalette,
        ),
    )
}

/** Below this a seed is grey. */
private const val MIN_CHROMA = 8.0

/** One colour per [ColorRole]. */
@Immutable
class PlayerColors private constructor(private val argb: IntArray, val isDark: Boolean) {

    operator fun get(role: ColorRole): Color = Color(argb[role.ordinal])

    /** The mix at [fraction] of the way to [other], channel by channel. */
    fun mix(other: PlayerColors, fraction: Float): PlayerColors {
        if (fraction <= 0f) return this
        if (fraction >= 1f) return other
        return PlayerColors(IntArray(argb.size) { mixArgb(argb[it], other.argb[it], fraction) }, other.isDark)
    }

    override fun equals(other: Any?) = other is PlayerColors && isDark == other.isDark && argb.contentEquals(other.argb)
    override fun hashCode() = argb.contentHashCode() * 31 + isDark.hashCode()

    companion object {
        private const val CACHED_SEEDS = 32
        private val cache = object : LinkedHashMap<Pair<ColorSeed, Boolean>, PlayerColors>(CACHED_SEEDS, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Pair<ColorSeed, Boolean>, PlayerColors>) = size > CACHED_SEEDS
        }

        /** The roles for [seed]. Recent seeds come from a cache. */
        fun of(seed: ColorSeed, isDark: Boolean): PlayerColors = synchronized(cache) {
            cache.getOrPut(seed to isDark) {
                val palettes = seed.palettes()
                PlayerColors(IntArray(ColorRole.entries.size) { ColorRole.entries[it].argb(palettes, isDark) }, isDark)
            }
        }
    }
}

/** The surface that lies between [ColorRole.Surface] and [ColorRole.Raised], for groups of settings and light fields. */
val PlayerColors.well: Color
    get() = this[ColorRole.Raised].copy(alpha = if (isDark) 0.44f else 0.53f).compositeOver(this[ColorRole.Surface])

private fun mixArgb(from: Int, to: Int, fraction: Float): Int {
    fun channel(shift: Int): Int {
        val a = from ushr shift and 0xFF
        val b = to ushr shift and 0xFF
        return (a + (b - a) * fraction).roundToInt() shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

/** Whether something worked. The same for every cover. */
class StatusColors private constructor(val success: Color, val error: Color) {
    companion object {
        private val Dark = StatusColors(success = Color(0xFF9CDBB8), error = Color(0xFFFFB4AB))
        private val Light = StatusColors(success = Color(0xFF216C46), error = Color(0xFFA52529))

        fun of(colors: PlayerColors) = if (colors.isDark) Dark else Light
    }
}

/** Fixed pairs for controls that lie on a photograph, the same in both themes. */
object PhotoColors {
    val Selected = Color(0xFFF4F1FF)
    val OnSelected = Color(0xFF231F43)
    val Quiet = Color(0xD91B1A2C)
    val OnQuiet = Color.White
}
