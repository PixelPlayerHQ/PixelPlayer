package com.pixel.player.pista

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.ui.theme.Typography

/** The always dark theme of the screens that lie over a picture: the video player and the lock screen. */
@Composable
internal fun PistaTheme(settings: PistaSettings, content: @Composable () -> Unit) {
    val look by settings.look.collectAsStateWithLifecycle()
    val scheme = remember(look.accent, look.base) { pistaColorScheme(look, dark = true) }
    MaterialTheme(colorScheme = scheme, typography = Typography, content = content)
}
