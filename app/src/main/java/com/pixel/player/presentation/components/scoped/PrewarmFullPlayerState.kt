package com.pixel.player.presentation.components.scoped

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext

/** One frame for the player itself and one for each of its four sections, which open in turn. */
private const val PREWARM_FRAMES = 5

/** True for a moment after a first song appears, while a hidden player warms up its classes and resources. */
@Composable
internal fun rememberPrewarmFullPlayer(hasCurrentSong: Boolean): Boolean {
    val context = LocalContext.current

    val isLowRamDevice = remember(context) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        activityManager.isLowRamDevice
    }

    var prewarmFullPlayer by remember { mutableStateOf(false) }

    if (isLowRamDevice) return false

    LaunchedEffect(hasCurrentSong) {
        if (hasCurrentSong) {
            prewarmFullPlayer = true
            repeat(PREWARM_FRAMES) { withFrameNanos { } }
        }
        prewarmFullPlayer = false
    }

    return prewarmFullPlayer
}
