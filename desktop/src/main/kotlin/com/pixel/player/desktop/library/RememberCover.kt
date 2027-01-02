package com.pixel.player.desktop.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap

/**
 * The cover of a track for as long as it is in the composition: at once if it is in memory, else as
 * soon as it is loaded. Null until then and when there is none. Don't keep the bitmap elsewhere.
 */
@Composable
fun rememberCover(covers: Covers, trackId: Long, sizePx: Int): ImageBitmap? {
    val cover = remember(covers, trackId, sizePx) { RememberedCover(covers, covers.cached(trackId, sizePx)) }
    if (cover.image == null) {
        LaunchedEffect(cover) { cover.image = covers.load(trackId, sizePx) }
    }
    return cover.image
}

private class RememberedCover(private val covers: Covers, image: ImageBitmap?) : RememberObserver {
    var image by mutableStateOf(image)

    override fun onRemembered() = Unit
    override fun onForgotten() = giveBack()
    override fun onAbandoned() = giveBack()

    private fun giveBack() {
        image?.let(covers::release)
    }
}
