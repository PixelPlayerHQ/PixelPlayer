package com.pixel.player.desktop

import dev.nucleusframework.core.runtime.NativeLibraryLoader
import kotlin.concurrent.thread

/** What keeps the memory of the windows low. On macOS that is also how they use Metal: native/src/macos/graphics.mm. */
internal object Graphics {
    /**
     * For all windows that open afterwards. On macOS it takes 20 ms, and seconds can pass before the
     * first frame if the shaders of a new build are not compiled yet, so it does not hold up the start.
     */
    fun prepareInBackground() {
        // What Skia may keep for the next frame. Albums that fill a large screen need 50 MB. By default
        // it is 256 MB, which one look through them takes up.
        System.setProperty("skiko.gpu.resourceCacheLimit", "64m")
        check(NativeLibraryLoader.load("pixelplayer_engine", Graphics::class.java))
        thread(name = "graphics", isDaemon = true) { if (Host.isMac) collectAfterFrames() else collectByTheClock() }
    }

    // The pictures, texts and shaders of Skia are large, but the objects that own them are so small
    // that the collector sees no reason to run.

    private fun collectAfterFrames(): Nothing {
        prepare()
        while (true) {
            awaitGarbage()
            System.gc()
        }
    }

    private fun collectByTheClock(): Nothing {
        var bytes = heapBytes()
        while (true) {
            Thread.sleep(LOOK_MS)
            if (heapBytes() < bytes + GARBAGE_BYTES) continue
            System.gc()
            bytes = heapBytes()
        }
    }

    private const val LOOK_MS = 2_000L

    /** As in graphics.mm: so much more than after the last collection makes the next one worth it. */
    private const val GARBAGE_BYTES = 8L shl 20

    /** Only on macOS. */
    @JvmStatic private external fun prepare()
    @JvmStatic private external fun awaitGarbage()

    /** Not on macOS: what the C heap of the process holds. */
    @JvmStatic private external fun heapBytes(): Long
}
