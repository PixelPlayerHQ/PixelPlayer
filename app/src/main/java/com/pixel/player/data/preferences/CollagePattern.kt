package com.pixel.player.data.preferences

import androidx.annotation.StringRes
import com.pixel.player.R

/**
 * Arrangements of the Home "Your Mix" collage.
 *
 * [CLASSIC] is the original layout and keeps its original storage key, so existing installs
 * stay on it. Every other entry is a shape pattern: Material 3 Expressive shapes that never touch
 * (see `CollageLayouts`).
 */
enum class CollagePattern(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    CLASSIC("cosmic_swirl", R.string.collage_style_classic),
    COOKIE_GARDEN("cookie_garden", R.string.collage_style_cookie_garden),
    ORBIT("orbit", R.string.collage_style_orbit),
    PYRAMID("pyramid", R.string.collage_style_pyramid),
    PLAYGROUND("playground", R.string.collage_style_playground),
    CASCADE("cascade", R.string.collage_style_cascade),
    GALLERY("gallery", R.string.collage_style_gallery),
    CONFETTI("confetti", R.string.collage_style_confetti),
    SHAPESHIFT("shapeshift", R.string.collage_style_shapeshift),
    FLUX("flux", R.string.collage_style_flux),
    SEESAW("seesaw", R.string.collage_style_seesaw);

    /** The shape patterns honour the spacing option; the classic layout is fixed. */
    val isShapePattern: Boolean get() = this != CLASSIC

    /** The pattern auto-rotate shows after this one. */
    fun next(): CollagePattern = entries[(ordinal + 1) % entries.size]

    companion object {
        val default: CollagePattern = CLASSIC

        /**
         * Keys of the patterns the shape patterns replaced, each moved to the pattern closest in
         * look: the hexagon tiling to the sliding columns, the record stack to the tumbling
         * cascade, the rounded-tile mosaic to the bento grid, scattered stars to confetti, the
         * soft orbit to the orbit, the mixed geometric sweep to the playground, the sunny bloom
         * to the pyramid of flowers and suns, the cookies to the cookie garden and the hearts to
         * the soft-edged gallery.
         */
        private val legacyKeys: Map<String, CollagePattern> = mapOf(
            "honeycomb_groove" to SEESAW,
            "vinyl_stack" to CASCADE,
            "pixel_mosaic" to FLUX,
            "stardust_scatter" to CONFETTI,
            "soft_orbit" to ORBIT,
            "arrow_fanfare" to PLAYGROUND,
            "sunny_bloom" to PYRAMID,
            "pixel_cookie" to COOKIE_GARDEN,
            "heart_garden" to GALLERY,
        )

        fun fromStorageKey(value: String?): CollagePattern =
            entries.firstOrNull { it.storageKey == value } ?: legacyKeys[value] ?: default
    }
}

/** How much the collage moves. */
enum class CollageMotion(
    val storageKey: String,
    @StringRes val labelRes: Int,
) {
    STILL("still", R.string.collage_motion_still),
    GENTLE("gentle", R.string.collage_motion_gentle),
    LIVELY("lively", R.string.collage_motion_lively);

    companion object {
        val default: CollageMotion = GENTLE

        fun fromStorageKey(value: String?): CollageMotion =
            entries.firstOrNull { it.storageKey == value } ?: default
    }
}

/**
 * Room between the shapes. Every pattern is authored with the tightest gap that still keeps
 * shapes apart; the other levels only shrink shapes about their own centres, so they can widen
 * the gaps but never close them.
 */
enum class CollageSpacing(
    val storageKey: String,
    @StringRes val labelRes: Int,
    val shapeScale: Float,
) {
    SNUG("snug", R.string.collage_spacing_snug, 1f),
    BALANCED("balanced", R.string.collage_spacing_balanced, 0.93f),
    AIRY("airy", R.string.collage_spacing_airy, 0.85f);

    companion object {
        val default: CollageSpacing = BALANCED

        fun fromStorageKey(value: String?): CollageSpacing =
            entries.firstOrNull { it.storageKey == value } ?: default
    }
}
