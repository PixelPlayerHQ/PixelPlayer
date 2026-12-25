package com.pixel.player.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * Gives a full-screen Dialog status and navigation bar icons that stand out on its [background].
 * Call it inside the Dialog: a dialog has a window of its own, which starts with white icons
 * whatever the activity's window uses.
 */
@Composable
internal fun DialogSystemBarsStyle(background: Color) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val useDarkIcons = background.luminance() > 0.5f
    SideEffect {
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = useDarkIcons
            isAppearanceLightNavigationBars = useDarkIcons
        }
    }
}
