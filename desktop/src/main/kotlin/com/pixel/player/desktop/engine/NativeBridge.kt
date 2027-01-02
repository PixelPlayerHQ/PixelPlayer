package com.pixel.player.desktop.engine

import dev.nucleusframework.core.runtime.NativeLibraryLoader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The functions of libpixelplayer_engine (native/src/jni.cpp). Paths are UTF-8, results are read with [NativeReader]. */
internal object NativeBridge {
    init {
        check(NativeLibraryLoader.load("pixelplayer_engine", NativeBridge::class.java)) {
            "libpixelplayer_engine.dylib is missing or does not load"
        }
    }

    @JvmStatic external fun probe(path: ByteArray): ByteArray?
    @JvmStatic external fun cover(path: ByteArray): ByteArray?
}

/** Reads what Writer in jni.cpp wrote, in the same order. */
internal class NativeReader(bytes: ByteArray) {
    private val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    fun int(): Int = buffer.getInt()
    fun long(): Long = buffer.getLong()
    fun text(): String {
        val length = int()
        val text = String(buffer.array(), buffer.position(), length, Charsets.UTF_8)
        buffer.position(buffer.position() + length)
        return text
    }
}
