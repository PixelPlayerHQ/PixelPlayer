package com.pixel.player.utils

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.ui.theme.isAmoledThemePreset
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Hands the app's own theme choice to Android, which draws the splash screen before any app code
 * runs. Android stores it, so the next launch starts in the right color even when the phone itself
 * uses the other theme.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal suspend fun shareAppThemeWithSystem(context: Context, themePreferences: ThemePreferencesRepository) {
    val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
    combine(themePreferences.appThemeModeFlow, themePreferences.themePresetFlow, ::applicationNightMode)
        .distinctUntilChanged()
        .collect { nightMode -> uiModeManager.setApplicationNightMode(nightMode) }
}

/** The [UiModeManager] night mode that matches what `PixelPlayerTheme` draws for these settings. */
internal fun applicationNightMode(themeMode: String, themePreset: String): Int = when {
    // AMOLED is dark whatever the theme mode says.
    isAmoledThemePreset(themePreset) || themeMode == AppThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
    themeMode == AppThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
    // For an application this means following the phone.
    else -> UiModeManager.MODE_NIGHT_AUTO
}
