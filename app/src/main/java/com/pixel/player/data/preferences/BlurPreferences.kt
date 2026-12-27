package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey

/**
 * The blur effects the user allows. [blurEnabled] is the master switch: when off, every blur
 * in the app is skipped whatever its own toggle says, so the effect checks read the `*Active`
 * properties rather than the raw toggles.
 */
data class BlurPreferences(
    val blurEnabled: Boolean = true,
    val playerExpansionBlur: Boolean = true,
    val navigationBlur: Boolean = false,
    val playerCoverBackground: Boolean = false,
    val bottomSheetBlur: Boolean = false,
    val navBarBlur: Boolean = false,
) {
    /** Blur the app content progressively while the player sheet expands. */
    val playerExpansionBlurActive: Boolean get() = blurEnabled && playerExpansionBlur

    /** Blur the screen left behind during navigation transitions and back gestures. */
    val navigationBlurActive: Boolean get() = blurEnabled && navigationBlur

    /** Show the blurred cover behind the full player instead of a plain color. */
    val playerCoverBackgroundActive: Boolean get() = blurEnabled && playerCoverBackground

    /** Blur what is behind an open bottom sheet. */
    val bottomSheetBlurActive: Boolean get() = blurEnabled && bottomSheetBlur

    /** Blur what scrolls behind the navigation bar. */
    val navBarBlurActive: Boolean get() = blurEnabled && navBarBlur

    companion object {
        // Stored as "disable" so backups from builds that already shipped the key restore as-is.
        internal val DISABLE_BLUR_ALL_OVER = booleanPreferencesKey("disable_blur_all_over")
        internal val PLAYER_EXPANSION_BLUR = booleanPreferencesKey("player_expansion_blur")
        internal val NAVIGATION_BLUR_ENABLED = booleanPreferencesKey("navigation_blur_enabled")
        internal val PLAYER_COVER_BACKGROUND = booleanPreferencesKey("player_cover_background")
        internal val BOTTOM_SHEET_BLUR = booleanPreferencesKey("bottom_sheet_blur")
        internal val NAV_BAR_BLUR = booleanPreferencesKey("nav_bar_blur")

        fun from(preferences: Preferences): BlurPreferences = BlurPreferences(
            blurEnabled = preferences[DISABLE_BLUR_ALL_OVER] != true,
            playerExpansionBlur = preferences[PLAYER_EXPANSION_BLUR] ?: true,
            navigationBlur = preferences[NAVIGATION_BLUR_ENABLED] ?: false,
            playerCoverBackground = preferences[PLAYER_COVER_BACKGROUND] ?: false,
            bottomSheetBlur = preferences[BOTTOM_SHEET_BLUR] ?: false,
            navBarBlur = preferences[NAV_BAR_BLUR] ?: false,
        )
    }
}
