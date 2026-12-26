package com.pixel.player.pista

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The decoded picture is shared: every screen shows the same one. */
private object BackdropCache {
    @Volatile
    var version = 0L

    @Volatile
    var image: ImageBitmap? = null
}

/** Draws the person's background picture under a screen and lets the screen's page show it. */
@Composable
internal fun PistaBackdrop(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { PistaSettings.get(context) }
    val look by settings.look.collectAsStateWithLifecycle()
    val version = look.backgroundVersion
    if (version == 0L) {
        content()
        return
    }
    val image by produceState(BackdropCache.image.takeIf { BackdropCache.version == version }, version) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(settings.backgroundFile.path)?.asImageBitmap()
            }?.also {
                BackdropCache.image = it
                BackdropCache.version = version
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        image?.let {
            Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(scheme.background.copy(alpha = look.backgroundDim)))
        }
        val clear = image != null
        val shownScheme = remember(scheme, clear) {
            if (clear) scheme.copy(background = Color.Transparent, surface = scheme.surface.copy(alpha = 0.2f)) else scheme
        }
        MaterialTheme(
            colorScheme = shownScheme,
            motionScheme = MaterialTheme.motionScheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
            content = content,
        )
    }
}
