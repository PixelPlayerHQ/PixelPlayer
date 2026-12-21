package com.lostf1sh.pixelplayeross.data.preferences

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
) {
    /** Blur the app content progressively while the player sheet expands. */
    val playerExpansionBlurActive: Boolean get() = blurEnabled && playerExpansionBlur

    /** Blur the screen left behind during navigation transitions and back gestures. */
    val navigationBlurActive: Boolean get() = blurEnabled && navigationBlur

    companion object {
        // Stored as "disable" so backups from builds that already shipped the key restore as-is.
        internal val DISABLE_BLUR_ALL_OVER = booleanPreferencesKey("disable_blur_all_over")
        internal val PLAYER_EXPANSION_BLUR = booleanPreferencesKey("player_expansion_blur")
        internal val NAVIGATION_BLUR_ENABLED = booleanPreferencesKey("navigation_blur_enabled")

        fun from(preferences: Preferences): BlurPreferences = BlurPreferences(
            blurEnabled = preferences[DISABLE_BLUR_ALL_OVER] != true,
            playerExpansionBlur = preferences[PLAYER_EXPANSION_BLUR] ?: true,
            navigationBlur = preferences[NAVIGATION_BLUR_ENABLED] ?: false,
        )
    }
}
