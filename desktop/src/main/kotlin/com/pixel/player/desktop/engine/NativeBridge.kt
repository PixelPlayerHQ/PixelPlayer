package com.pixel.player.desktop.engine

import dev.nucleusframework.core.runtime.NativeLibraryLoader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The functions of libpixelplayer_engine (native/src/jni.cpp). Paths are UTF-8, results are read with [NativeReader]. */
internal object NativeBridge {
    init {
        loadNativeLibrary(NativeBridge::class.java)
    }

    @JvmStatic external fun probe(path: ByteArray): ByteArray?
    @JvmStatic external fun cover(path: ByteArray): ByteArray?

    @JvmStatic external fun open(isSilent: Boolean): Long
    @JvmStatic external fun openOffline(sampleRate: Int): Long
    @JvmStatic external fun close(handle: Long)
    @JvmStatic external fun free(handle: Long)
    @JvmStatic external fun play(
        handle: Long, token: Long, path: ByteArray, stream: Long, gainDb: Float, durationMs: Long, startMs: Long, isPaused: Boolean,
    )
    @JvmStatic external fun setNext(handle: Long, token: Long, path: ByteArray?, stream: Long, gainDb: Float, durationMs: Long)
    @JvmStatic external fun setPlaying(handle: Long, isPlaying: Boolean)
    @JvmStatic external fun stop(handle: Long)
    @JvmStatic external fun seek(handle: Long, ms: Long)
    @JvmStatic external fun update(
        handle: Long, volume: Float, crossfadeMs: Int, isEqualizerEnabled: Boolean, preampDb: Float, bandsDb: FloatArray,
    )
    @JvmStatic external fun selectOutput(handle: Long, deviceId: ByteArray)
    @JvmStatic external fun position(handle: Long): Long
    @JvmStatic external fun devices(handle: Long): ByteArray
    @JvmStatic external fun nextEvent(handle: Long, isWaiting: Boolean): ByteArray?
    @JvmStatic external fun render(handle: Long, output: FloatArray)
}

internal fun loadNativeLibrary(user: Class<*>) {
    check(NativeLibraryLoader.load("pixelplayer_engine", user)) { "libpixelplayer_engine.dylib is missing or does not load" }
}

/** Reads what Writer in jni_util.h wrote, in the same order. */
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
    fun bytes(): ByteArray = ByteArray(int()).also(buffer::get)
}
