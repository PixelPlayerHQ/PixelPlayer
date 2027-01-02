package com.pixel.player.desktop.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.materialkolor.dynamiccolor.ColorSpec.SpecVersion
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeTonalSpot
import kotlin.math.roundToInt

private enum class Tones { Neutral, NeutralVariant, Primary, Secondary, Tertiary }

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
    Hero(Tones.Primary, 22, 87),
    /** Reading side of the full window player. */
    Stage(Tones.Secondary, 10, 97),
    StageText(Tones.Primary, 92, 16),
    StageSub(Tones.Secondary, 80, 38),
    StageButton(Tones.Secondary, 21, 90),
    /** Current lyric, cookie edge, album artist. */
    StageAlt(Tones.Primary, 80, 36),
    /** Saved heart on the record side. */
    StageAccent(Tones.Tertiary, 85, 40);

    internal fun argb(scheme: SchemeTonalSpot, isDark: Boolean): Int {
        val palette: TonalPalette = when (source) {
            Tones.Neutral -> scheme.neutralPalette
            Tones.NeutralVariant -> scheme.neutralVariantPalette
            Tones.Primary -> scheme.primaryPalette
            Tones.Secondary -> scheme.secondaryPalette
            Tones.Tertiary -> scheme.tertiaryPalette
        }
        return palette.tone(if (isDark) dark else light)
    }
}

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
        /** The colours of the design for a song without a cover and before the first one plays. */
        const val DEFAULT_SEED = 0xFFB5B0F2.toInt()

        private const val CACHED_SEEDS = 32
        private val cache = object : LinkedHashMap<Long, PlayerColors>(CACHED_SEEDS, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Long, PlayerColors>) = size > CACHED_SEEDS
        }

        /** Material's Tonal Spot for [seed] (ARGB). Recent seeds come from a cache. */
        fun of(seed: Int, isDark: Boolean): PlayerColors = synchronized(cache) {
            val key = seed.toLong() shl 1 or if (isDark) 1 else 0
            cache.getOrPut(key) {
                val scheme = SchemeTonalSpot(Hct.fromInt(seed), isDark, 0.0, SpecVersion.SPEC_2021)
                PlayerColors(IntArray(ColorRole.entries.size) { ColorRole.entries[it].argb(scheme, isDark) }, isDark)
            }
        }
    }
}

private fun mixArgb(from: Int, to: Int, fraction: Float): Int {
    fun channel(shift: Int): Int {
        val a = from ushr shift and 0xFF
        val b = to ushr shift and 0xFF
        return (a + (b - a) * fraction).roundToInt() shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

/** Fixed pairs for controls that lie on a photograph, the same in both themes. */
object PhotoColors {
    val Selected = Color(0xFFF4F1FF)
    val OnSelected = Color(0xFF231F43)
    val Quiet = Color(0xD91B1A2C)
    val OnQuiet = Color.White
}
