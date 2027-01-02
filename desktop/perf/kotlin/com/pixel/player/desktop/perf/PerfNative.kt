package com.pixel.player.desktop.perf

/** The functions of perf.mm. */
internal object PerfNative {
    @JvmStatic external fun trackMetal(prints: Boolean)
    @JvmStatic external fun metalResources(): String
    @JvmStatic external fun skiaCacheBytes(context: Long): Long
    @JvmStatic external fun view(width: Int, height: Int): Long
    @JvmStatic external fun snapshot(view: Long, path: String)
    @JvmStatic external fun runMainLoop()
    @JvmStatic external fun memory(): LongArray
    @JvmStatic external fun threads(): String
}
