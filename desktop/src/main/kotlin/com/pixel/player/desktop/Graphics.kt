package com.pixel.player.desktop

import dev.nucleusframework.core.runtime.NativeLibraryLoader
import kotlin.concurrent.thread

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
        thread(name = "graphics", isDaemon = true) {
            prepare()
            // The pictures, texts and shaders of Skia are large, but the objects that own them are so
            // small that the collector sees no reason to run.
            while (true) {
                awaitGarbage()
                System.gc()
            }
        }
    }

    @JvmStatic private external fun prepare()
    @JvmStatic private external fun awaitGarbage()
}
