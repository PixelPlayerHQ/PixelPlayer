package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemePreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val PLAYER_THEME_PREFERENCE = stringPreferencesKey("player_theme_preference_v2")
        val ALBUM_ART_PALETTE_STYLE = stringPreferencesKey("album_art_palette_style_v1")
        val ALBUM_ART_COLOR_ACCURACY = intPreferencesKey("album_art_color_accuracy_v1")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val GLOBAL_NOW_PLAYING_THEME_ENABLED = booleanPreferencesKey("global_now_playing_theme_enabled_v1")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val THEME_CUSTOM_COLOR = intPreferencesKey("theme_preset_custom_color")
        val USE_SYSTEM_FONT = booleanPreferencesKey("use_system_font")
        val INTERFACE_SCALE = intPreferencesKey("interface_scale_percent")
    }

    val appThemeModeFlow: Flow<String> = dataStore.data.map { preferences ->
        preferences[Keys.APP_THEME_MODE] ?: AppThemeMode.FOLLOW_SYSTEM
    }

    val playerThemePreferenceFlow: Flow<String> = dataStore.data.map { preferences ->
        preferences[Keys.PLAYER_THEME_PREFERENCE] ?: ThemePreference.ALBUM_ART
    }

    val globalNowPlayingThemeEnabledFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.GLOBAL_NOW_PLAYING_THEME_ENABLED] ?: false
    }

    val themePresetFlow: Flow<String> = dataStore.data.map { preferences ->
        ThemePreset.sanitize(preferences[Keys.THEME_PRESET])
    }.distinctUntilChanged()

    /** The color picked last for [ThemePreset.custom], also while another preset is in use. */
    val customThemeColorFlow: Flow<Int?> = dataStore.data
        .map { preferences -> preferences[Keys.THEME_CUSTOM_COLOR] }
        .distinctUntilChanged()

    val interfaceAppearanceFlow: Flow<InterfaceAppearance> = dataStore.data.map { preferences ->
        InterfaceAppearance(
            useSystemFont = preferences[Keys.USE_SYSTEM_FONT] ?: false,
            scalePercent = InterfaceAppearance.sanitizeScale(preferences[Keys.INTERFACE_SCALE])
        )
    }

    val albumArtPaletteStyleFlow: Flow<AlbumArtPaletteStyle> = dataStore.data.map { preferences ->
        AlbumArtPaletteStyle.fromStorageKey(preferences[Keys.ALBUM_ART_PALETTE_STYLE])
    }

    val albumArtColorAccuracyFlow: Flow<Int> = dataStore.data.map { preferences ->
        AlbumArtColorAccuracy.clamp(preferences[Keys.ALBUM_ART_COLOR_ACCURACY] ?: AlbumArtColorAccuracy.DEFAULT)
    }

    val blurPreferencesFlow: Flow<BlurPreferences> = dataStore.data.map(BlurPreferences::from)

    suspend fun setBlurEnabled(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.DISABLE_BLUR_ALL_OVER] = !enabled
    }

    suspend fun setPlayerExpansionBlur(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.PLAYER_EXPANSION_BLUR] = enabled
    }

    suspend fun setNavigationBlur(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.NAVIGATION_BLUR_ENABLED] = enabled
    }

    suspend fun setPlayerCoverBackground(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.PLAYER_COVER_BACKGROUND] = enabled
    }

    suspend fun setBottomSheetBlur(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.BOTTOM_SHEET_BLUR] = enabled
    }

    suspend fun setNavBarBlur(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[BlurPreferences.NAV_BAR_BLUR] = enabled
    }

    suspend fun setPlayerThemePreference(themeMode: String) =
        dataStore.edit { preferences ->
            preferences[Keys.PLAYER_THEME_PREFERENCE] = themeMode
        }

    suspend fun setAppThemeMode(themeMode: String) =
        dataStore.edit { preferences ->
            preferences[Keys.APP_THEME_MODE] = themeMode
        }

    suspend fun setGlobalNowPlayingThemeEnabled(enabled: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.GLOBAL_NOW_PLAYING_THEME_ENABLED] = enabled
        }

    suspend fun setThemePreset(preset: String) =
        dataStore.edit { preferences ->
            preferences[Keys.THEME_PRESET] = ThemePreset.sanitize(preset)
            ThemePreset.customColor(preset)?.let { preferences[Keys.THEME_CUSTOM_COLOR] = it }
        }

    suspend fun setUseSystemFont(enabled: Boolean) = dataStore.edit { preferences ->
        preferences[Keys.USE_SYSTEM_FONT] = enabled
    }

    suspend fun setInterfaceScale(scalePercent: Int) = dataStore.edit { preferences ->
        preferences[Keys.INTERFACE_SCALE] = InterfaceAppearance.sanitizeScale(scalePercent)
    }

    suspend fun initializeAppThemeMode(themeMode: String) =
        dataStore.edit { preferences ->
            if (preferences[Keys.APP_THEME_MODE] == null) {
                preferences[Keys.APP_THEME_MODE] = themeMode
            }
        }

    suspend fun setAlbumArtPaletteStyle(style: AlbumArtPaletteStyle) =
        dataStore.edit { preferences ->
            preferences[Keys.ALBUM_ART_PALETTE_STYLE] = style.storageKey
        }

    suspend fun setAlbumArtColorAccuracy(level: Int) =
        dataStore.edit { preferences ->
            preferences[Keys.ALBUM_ART_COLOR_ACCURACY] = AlbumArtColorAccuracy.clamp(level)
        }

    suspend fun setAlbumArtPaletteSettings(
        style: AlbumArtPaletteStyle,
        accuracyLevel: Int
    ) = dataStore.edit { preferences ->
        preferences[Keys.ALBUM_ART_PALETTE_STYLE] = style.storageKey
        preferences[Keys.ALBUM_ART_COLOR_ACCURACY] = AlbumArtColorAccuracy.clamp(accuracyLevel)
    }
}

data class InterfaceAppearance(
    val useSystemFont: Boolean = false,
    val scalePercent: Int = DEFAULT_SCALE
) {
    companion object {
        const val DEFAULT_SCALE = 100
        val scaleOptions = listOf(90, DEFAULT_SCALE, 110, 120)

        fun sanitizeScale(value: Int?): Int = scaleOptions.firstOrNull { it == value } ?: DEFAULT_SCALE
    }
}

/**
 * The app's color presets. All but [DEFAULT] and [AMOLED] are generated from one color: the one in
 * [named], or for [custom] the one that is part of the value ("custom:RRGGBB"). Unknown stored
 * values fall back to [DEFAULT].
 */
object ThemePreset {
    const val DEFAULT = "default"
    const val AMOLED = "amoled"
    const val OCEAN = "ocean"
    const val FOREST = "forest"
    const val SUNSET = "sunset"
    const val LAVENDER = "lavender"
    const val ROSE = "rose"
    const val MINT = "mint"
    const val AMBER = "amber"
    const val GRAPHITE = "graphite"
    private const val CUSTOM_PREFIX = "custom:"

    /** Presets with a color of their own (ARGB), in the order they are shown. */
    val named: Map<String, Int> = linkedMapOf(
        OCEAN to 0xFF1565C0.toInt(),
        MINT to 0xFF00A88A.toInt(),
        FOREST to 0xFF2E7D32.toInt(),
        AMBER to 0xFFF2A900.toInt(),
        SUNSET to 0xFFE8590C.toInt(),
        ROSE to 0xFFD81B60.toInt(),
        LAVENDER to 0xFF7E57C2.toInt(),
        // Close enough to gray for a scheme without any hue.
        GRAPHITE to 0xFF6B6E73.toInt()
    )

    fun custom(argb: Int): String =
        CUSTOM_PREFIX + String.format(Locale.ROOT, "%06X", argb and 0xFFFFFF)

    /** The color of a [custom] preset, or null for any other value. */
    fun customColor(preset: String?): Int? {
        if (preset == null || !preset.startsWith(CUSTOM_PREFIX)) return null
        val hex = preset.substring(CUSTOM_PREFIX.length)
        val isHex = hex.length == 6 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        return if (isHex) 0xFF000000.toInt() or hex.toInt(16) else null
    }

    /** The color a preset is generated from. Null for [DEFAULT] and [AMOLED]. */
    fun seedColor(preset: String?): Int? = named[preset] ?: customColor(preset)

    fun sanitize(value: String?): String =
        if (value != null && (value == AMOLED || seedColor(value) != null)) value else DEFAULT
}
