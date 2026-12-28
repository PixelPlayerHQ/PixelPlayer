package com.pixel.player.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Window
import android.view.WindowInsetsController
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.data.preferences.TitleFont
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import androidx.core.graphics.ColorUtils

val LocalPixelPlayerDarkTheme = staticCompositionLocalOf { false }
val LocalPixelPlayerAmoledTheme = staticCompositionLocalOf { false }
val LocalShowScrollbar = staticCompositionLocalOf { true }
internal val LocalUseSystemFont = staticCompositionLocalOf { false }

/**
 * Lets something that covers every screen, such as the player with a cover under the status bar,
 * ask for light icons there. What the screens below chose applies again once it is gone.
 */
@Stable
internal class StatusBarOverlay {
    var needsLightIcons by mutableStateOf(false)
}

internal val LocalStatusBarOverlay = staticCompositionLocalOf { StatusBarOverlay() }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * On Android 12 and 12L the system splash sets the bar icons through the platform controller, and
 * the window ignores the older flags that [WindowCompat] sets there from then on. Call this after
 * every change of the activity window's bar icons; it passes the latest choice on. Dialogs have
 * windows of their own and do not need it.
 */
internal fun Window.applySystemBarIcons() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2) return
    val chosen = WindowCompat.getInsetsController(this, decorView)
    val statusBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
    val navigationBars = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    insetsController?.setSystemBarsAppearance(
        (if (chosen.isAppearanceLightStatusBars) statusBars else 0) or
            (if (chosen.isAppearanceLightNavigationBars) navigationBars else 0),
        statusBars or navigationBars
    )
}

@Suppress("DEPRECATION")
@Composable
fun PixelPlayerStatusBarStyle(
    color: Color,
    useDarkIcons: Boolean = ColorUtils.calculateLuminance(color.toArgb()) > 0.55,
    navigationColor: Color? = null,
    useDarkNavigationIcons: Boolean = navigationColor
        ?.let { ColorUtils.calculateLuminance(it.toArgb()) > 0.55 }
        ?: useDarkIcons
) {
    val view = LocalView.current
    if (view.isInEditMode) return

    val updateNavigationBar = navigationColor != null
    val showDarkIcons = useDarkIcons && !LocalStatusBarOverlay.current.needsLightIcons
    // enableEdgeToEdge re-applies its system-theme bar style on every configuration change the
    // activity handles itself (rotation, fold), which leaves dark icons on a dark app theme.
    // Keying on the configuration re-asserts this style after it.
    key(LocalConfiguration.current) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
            }

            WindowCompat.getInsetsController(window, view).run {
                isAppearanceLightStatusBars = showDarkIcons

                if (updateNavigationBar) {
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = false
                    }
                    isAppearanceLightNavigationBars = useDarkNavigationIcons
                }
            }
            window.applySystemBarIcons()
        }
    }
}

/** For a [color] that changes while scrolling: recomposes only when the icons have to change. */
@Composable
fun PixelPlayerStatusBarStyle(color: () -> Color) {
    val currentColor by rememberUpdatedState(color)
    val isLight by remember {
        derivedStateOf { ColorUtils.calculateLuminance(currentColor().toArgb()) > 0.55 }
    }
    PixelPlayerStatusBarStyle(color = if (isLight) Color.White else Color.Black)
}

fun isAmoledThemePreset(preset: String): Boolean = preset == ThemePreset.AMOLED

/** Keep the source palette's accents and content colors, replacing only its surface hierarchy. */
fun ColorScheme.withAmoledSurfaces(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF242424),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF080808),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF242424),
    surfaceVariant = Color(0xFF242424),
)

/** Background of a group of song rows. The usual faint one could not be seen on AMOLED black. */
val ColorScheme.songGroupContainer: Color
    @Composable get() = if (LocalPixelPlayerAmoledTheme.current) {
        surfaceContainer
    } else {
        surfaceContainerLow.copy(alpha = 0.5f)
    }

/** The scheme of a screen that brings its own colors, on the black surfaces the AMOLED theme asks for. */
@Composable
fun ColorScheme.withPresetSurfaces(): ColorScheme {
    val isAmoled = LocalPixelPlayerAmoledTheme.current
    return remember(this, isAmoled) { if (isAmoled) withAmoledSurfaces() else this }
}

/**
 * AMOLED always uses a dark palette, even when the app is set to light mode. The accents come
 * from [colorSchemePairOverride] (the app-wide now-playing palette) when the user enabled it,
 * otherwise from the wallpaper/dynamic dark scheme.
 */
internal fun resolveAmoledColorScheme(
    colorSchemePairOverride: ColorSchemePair?,
    wallpaperDarkScheme: () -> ColorScheme,
): ColorScheme = (colorSchemePairOverride?.dark ?: wallpaperDarkScheme()).withAmoledSurfaces()

fun getAmoledColorScheme(
    context: Context,
    colorSchemePairOverride: ColorSchemePair? = null,
): ColorScheme = resolveAmoledColorScheme(colorSchemePairOverride) {
    getDefaultColorScheme(context, darkTheme = true)
}

/** The wallpaper's colors, or the app's own where Android has none. */
internal fun getDefaultColorScheme(context: Context, darkTheme: Boolean): ColorScheme {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
            return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } catch (e: Exception) {
            // Some devices lack the system palette.
        }
    }
    return if (darkTheme) DarkColorScheme else LightColorScheme
}

@Composable
fun PixelPlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    colorSchemePairOverride: ColorSchemePair? = null,
    themePreset: String = ThemePreset.DEFAULT,
    useSystemFont: Boolean = false,
    titleFont: TitleFont = TitleFont.DEFAULT,
    variedAlbumTitles: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isAmoled = isAmoledThemePreset(themePreset)
    // The colors of the playing song win over those of the preset.
    val schemePair = colorSchemePairOverride ?: remember(themePreset) { themePresetSchemePair(themePreset) }
    val finalColorScheme = when {
        isAmoled -> remember(context, colorSchemePairOverride) {
            getAmoledColorScheme(context, colorSchemePairOverride)
        }
        schemePair != null -> if (darkTheme) schemePair.dark else schemePair.light
        else -> getDefaultColorScheme(context, darkTheme)
    }

    PixelPlayerStatusBarStyle(
        color = finalColorScheme.background,
        navigationColor = finalColorScheme.background
    )

    CompositionLocalProvider(
        LocalUseSystemFont provides useSystemFont,
        LocalTitleFont provides titleFont,
        LocalVariedAlbumTitles provides variedAlbumTitles,
        LocalPixelPlayerDarkTheme provides (darkTheme || isAmoled),
        LocalPixelPlayerAmoledTheme provides isAmoled
    ) {
        MaterialTheme(
            colorScheme = finalColorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = if (useSystemFont) SystemTypography else Typography,
            shapes = Shapes,
            content = content
        )
    }
}
