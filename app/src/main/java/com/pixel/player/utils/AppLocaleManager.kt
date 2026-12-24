package com.pixel.player.utils

import android.app.LocaleManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.text.TextUtils
import android.view.View
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.pixel.player.data.preferences.AppLanguage
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The language chosen for the app. Android 13 and later keep it themselves, next to the app's page
 * in the system settings, and apply it to every activity, service and receiver. On older versions
 * the choice is a preference that each context has to be wrapped with.
 */
object AppLocaleManager {
    private const val PREFERENCES_NAME = "app_locale_preferences"
    private const val KEY_LANGUAGE_TAG = "app_language_tag"

    /** The application context whose resources [keepApplicationLocale] already watches. */
    private var keptApplicationContext = WeakReference<Context>(null)

    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    internal val isKeptBySystem: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun currentLanguageTag(context: Context): String = AppLanguage.normalize(
        if (isKeptBySystem) {
            localeManager(context).applicationLocales[0]?.toLanguageTag()
        } else {
            preferences(context).getString(KEY_LANGUAGE_TAG, null)
        }
    )

    /**
     * Switches the app to [languageTag]. Android 13 and later restart the running activities for
     * it; on older versions the caller recreates its own, see [isKeptBySystem].
     */
    fun applyLanguage(context: Context, languageTag: String) {
        val normalized = AppLanguage.normalize(languageTag)
        if (isKeptBySystem) {
            localeManager(context).applicationLocales = LocaleList.forLanguageTags(normalized)
            return
        }
        preferences(context).edit().putString(KEY_LANGUAGE_TAG, normalized).apply()

        // Recreated activities pick the language up in wrapContext, but the application context
        // was wrapped once at process start. Strings built from it (ViewModel progress text,
        // toasts, notifications) would otherwise stay in the old language until a restart.
        val applicationContext = context.applicationContext
        applyToApplicationResources(applicationContext, normalized)
        keepApplicationLocale(applicationContext)
    }

    /**
     * Hands a language stored by an older Android version to the system: the phone was upgraded to
     * Android 13, or the preference came with a backup of an older phone. A language already
     * chosen in the system settings wins.
     */
    fun moveStoredLanguageToSystem(context: Context) {
        if (!isKeptBySystem) return
        val preferences = preferences(context)
        val stored = preferences.getString(KEY_LANGUAGE_TAG, null) ?: return
        val localeManager = localeManager(context)
        val languageTag = AppLanguage.normalize(stored)
        if (languageTag.isNotEmpty() && localeManager.applicationLocales.isEmpty) {
            localeManager.applicationLocales = LocaleList.forLanguageTags(languageTag)
        }
        preferences.edit().remove(KEY_LANGUAGE_TAG).apply()
    }

    /** The base context of the application or a service. Activities use [InterfaceScale]. */
    fun wrapContext(base: Context): Context =
        languageOverride(base)?.let(base::createConfigurationContext) ?: base

    /**
     * What a context must override to be in the app's language, or null if it already is.
     *
     * Only the language: a copy of the whole configuration would pin the rest of it too, and an
     * activity that handles its own configuration changes would not see a new window size or
     * dark mode.
     */
    internal fun languageOverride(base: Context): Configuration? {
        if (isKeptBySystem) return null
        val languageTag = currentLanguageTag(base)
        if (languageTag.isBlank()) return null

        val locale = Locale.forLanguageTag(languageTag)
        Locale.setDefault(locale)
        return Configuration().apply {
            setLayoutDirection(locale)
            setLocales(LocaleList(locale))
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun localeManager(context: Context): LocaleManager =
        context.getSystemService(LocaleManager::class.java)

    private fun applyToApplicationResources(applicationContext: Context, languageTag: String) {
        val primaryLocale: Locale
        val locales: LocaleList
        if (languageTag.isBlank()) {
            locales = systemLocales(applicationContext)
            primaryLocale = locales[0] ?: return
        } else {
            primaryLocale = Locale.forLanguageTag(languageTag)
            locales = LocaleList(primaryLocale)
        }
        Locale.setDefault(primaryLocale)

        val resources = applicationContext.resources
        val configuration = Configuration(resources.configuration).apply {
            setLocales(locales)
            setLayoutDirection(primaryLocale)
        }
        // The application context cannot be re-wrapped, so its resources are updated in place.
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }

    /**
     * ISO 3166-1 code of the first device language that has a region. The default locale cannot
     * tell: once a language is picked in the app, it is that language, mostly without a region.
     */
    fun deviceRegion(context: Context): String? {
        val locales = systemLocales(context)
        return (0 until locales.size()).firstNotNullOfOrNull { index ->
            locales[index].country.takeIf { it.length == 2 }
        }
    }

    /** Whether the launcher and the system UI run from right to left, whatever the app does. */
    fun isDeviceRightToLeft(context: Context): Boolean =
        TextUtils.getLayoutDirectionFromLocale(systemLocales(context)[0]) == View.LAYOUT_DIRECTION_RTL

    /** The device languages, whatever the app's own is. */
    private fun systemLocales(context: Context): LocaleList =
        if (isKeptBySystem) {
            localeManager(context).systemLocales
        } else {
            Resources.getSystem().configuration.locales
        }

    /**
     * Any later configuration change (rotation, dark theme, font size) re-applies the process
     * configuration to the application resources, which brings the start-up locale back, so the
     * chosen one is applied again afterwards. Registers once per application context.
     */
    @Synchronized
    private fun keepApplicationLocale(applicationContext: Context) {
        if (keptApplicationContext.get() === applicationContext) return
        keptApplicationContext = WeakReference(applicationContext)
        applicationContext.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                applyToApplicationResources(applicationContext, currentLanguageTag(applicationContext))
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }
}
