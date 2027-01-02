package com.pixel.player.desktop

import dev.nucleusframework.core.runtime.NativeLibraryLoader

/** How the windows use Metal: native/src/graphics.mm. */
internal object Graphics {
    /**
     * Sets up what keeps the memory of the graphics driver low, for all windows that open afterwards.
     * It takes 20 ms, and seconds can pass before the first frame if the shaders of a new build are not
     * compiled yet, so it does not hold up the start.
     */
    fun prepareInBackground() {
        // What Skia may keep for the next frame. Albums that fill a large screen need 50 MB. By default
        // it is 256 MB, which one look through them takes up.
        System.setProperty("skiko.gpu.resourceCacheLimit", "64m")
        check(NativeLibraryLoader.load("pixelplayer_engine", Graphics::class.java))
        Thread.ofPlatform().name("graphics").start(::prepare)
    }

    @JvmStatic private external fun prepare()
}
