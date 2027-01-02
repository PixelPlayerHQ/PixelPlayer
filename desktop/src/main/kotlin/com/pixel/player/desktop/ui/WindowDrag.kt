package com.pixel.player.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * What makes an area move the window. The native window provides it; without one, as in tests, it
 * does nothing. Controls inside such an area take the press first.
 */
val LocalWindowDrag = staticCompositionLocalOf<Modifier> { Modifier }
