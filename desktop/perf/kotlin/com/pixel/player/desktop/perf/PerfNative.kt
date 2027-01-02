package com.pixel.player.desktop.perf

/** The functions of perf.mm. */
internal object PerfNative {
    @JvmStatic external fun trackMetal(prints: Boolean)
    @JvmStatic external fun metalResources(): String
    @JvmStatic external fun skiaCacheBytes(context: Long): Long
    @JvmStatic external fun view(width: Int, height: Int): Long
    @JvmStatic external fun resize(view: Long, width: Int, height: Int)
    @JvmStatic external fun snapshot(view: Long, path: String)
    @JvmStatic external fun startFilm(view: Long, x: Int, y: Int, width: Int, height: Int)
    @JvmStatic external fun shoot(): Int
    @JvmStatic external fun saveFilm(path: String)
    @JvmStatic external fun runMainLoop()
    @JvmStatic external fun memory(): LongArray
    @JvmStatic external fun threads(): String
}
