package com.pixel.player.utils

import android.content.Context
import android.content.res.Configuration
import com.pixel.player.data.preferences.FAST_FLAGS_PREFS_NAME
import com.pixel.player.data.preferences.InterfaceAppearance
import kotlin.math.roundToInt

/**
 * The "Interface size" setting, applied as the density of an activity's context. Every dialog,
 * sheet and menu opens its own window and takes its density from there, so a scaled
 * `LocalDensity` would only reach the screens below them.
 *
 * The window size in the configuration stays as Android reports it, because an overridden value
 * would not follow a rotation or fold. Layouts read `LocalWindowInfo.containerDpSize` instead.
 */
object InterfaceScale {
    /** A copy of the DataStore preference that can be read before an activity has a context. */
    private const val KEY_SCALE_PERCENT = "interface_scale_percent"

    /** The base context of an activity: in the app's language and interface size. */
    fun wrapActivityContext(base: Context): Context {
        val language = AppLocaleManager.languageOverride(base)
        val scalePercent = scalePercent(base)
        if (language == null && scalePercent == InterfaceAppearance.DEFAULT_SCALE) return base
        // One override for both: a wrapped context forgets the override of the one it wraps.
        val override = language ?: Configuration()
        if (scalePercent != InterfaceAppearance.DEFAULT_SCALE) {
            override.densityDpi =
                (base.resources.configuration.densityDpi * scalePercent / 100f).roundToInt()
        }
        return base.createConfigurationContext(override)
    }

    /** Stores the size for the next activity. Returns whether the running one has another size. */
    fun store(context: Context, scalePercent: Int): Boolean {
        if (scalePercent(context) == scalePercent) return false
        flags(context).edit().putInt(KEY_SCALE_PERCENT, scalePercent).apply()
        return true
    }

    private fun scalePercent(context: Context): Int =
        flags(context).getInt(KEY_SCALE_PERCENT, InterfaceAppearance.DEFAULT_SCALE)

    private fun flags(context: Context) =
        context.getSharedPreferences(FAST_FLAGS_PREFS_NAME, Context.MODE_PRIVATE)
}
