package com.pixel.player.data.waveform

import com.pixel.player.data.media.AudioWindow
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.roundToInt
import timber.log.Timber

/**
 * Identifies one version of a song's audio. A changed file (size or modification time) gets a new
 * key, so stale waveforms are never shown; the old entry ages out of the LRU. So does a song that
 * plays another [window] of its file, after its CUE sheet was edited.
 */
data class WaveformCacheKey(
    val songId: String,
    val fileSize: Long,
    val lastModified: Long,
    val window: AudioWindow? = null
) {
    val fileName: String
        get() {
            val part = window?.let { "|${it.startMs}-${it.endMs}" }.orEmpty()
            val digest = MessageDigest.getInstance("SHA-1")
                .digest("$songId|$fileSize|$lastModified$part".toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "", postfix = FILE_SUFFIX) { "%02x".format(it) }
        }

    companion object {
        const val FILE_SUFFIX = ".pwf"
    }
}

/**
 * Binary waveform file: magic "PPWF", one version byte, an unsigned 16-bit bucket count, then one
 * byte per bucket for the peaks followed by one byte per bucket for the RMS (both 0..255).
 */
object WaveformFileFormat {
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'P'.code.toByte(), 'W'.code.toByte(), 'F'.code.toByte())
    private const val VERSION: Byte = 1
    private const val HEADER_SIZE = 4 + 1 + 2
    private const val MAX_BUCKETS = 0xFFFF

    fun encode(waveform: Waveform): ByteArray {
        val count = waveform.bucketCount
        require(count in 1..MAX_BUCKETS) { "bucket count out of range: $count" }
        val buffer = ByteBuffer.allocate(HEADER_SIZE + count * 2)
        buffer.put(MAGIC)
        buffer.put(VERSION)
        buffer.putShort(count.toShort())
        waveform.peaks.forEach { buffer.put(quantize(it)) }
        waveform.rms.forEach { buffer.put(quantize(it)) }
        return buffer.array()
    }

    /** Returns null for anything that isn't a complete file of this version. */
    fun decode(bytes: ByteArray): Waveform? {
        if (bytes.size < HEADER_SIZE) return null
        val buffer = ByteBuffer.wrap(bytes)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        if (!magic.contentEquals(MAGIC) || buffer.get() != VERSION) return null
        val count = buffer.short.toInt() and 0xFFFF
        if (count == 0 || bytes.size != HEADER_SIZE + count * 2) return null
        val peaks = FloatArray(count) { dequantize(buffer.get()) }
        val rms = FloatArray(count) { dequantize(buffer.get()) }
        return Waveform(peaks, rms)
    }

    private fun quantize(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f).roundToInt().toByte()

    private fun dequantize(value: Byte): Float = (value.toInt() and 0xFF) / 255f
}

/**
 * Waveform files in [directory], kept to [maxEntries] by evicting the least recently used. A read
 * refreshes the entry's modification time, which is what the eviction order follows.
 */
class WaveformDiskCache(
    private val directory: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun read(key: WaveformCacheKey): Waveform? {
        val file = File(directory, key.fileName)
        if (!file.isFile) return null
        val waveform = try {
            WaveformFileFormat.decode(file.readBytes())
        } catch (e: IOException) {
            Timber.w(e, "Unreadable waveform cache entry")
            null
        }
        if (waveform == null) {
            file.delete()
        } else {
            file.setLastModified(clock())
        }
        return waveform
    }

    fun write(key: WaveformCacheKey, waveform: Waveform) {
        try {
            directory.mkdirs()
            val target = File(directory, key.fileName)
            // Write then rename so a crash never leaves a half-written entry under the real name.
            val temp = File(directory, "${key.fileName}.tmp")
            temp.writeBytes(WaveformFileFormat.encode(waveform))
            if (!temp.renameTo(target)) {
                temp.delete()
                return
            }
            target.setLastModified(clock())
        } catch (e: IOException) {
            Timber.w(e, "Couldn't write waveform cache entry")
            return
        }
        trim()
    }

    /** Deletes the least recently used entries beyond [maxEntries] and any leftover temp files. */
    fun trim() {
        val files = directory.listFiles() ?: return
        files.filter { it.name.endsWith(".tmp") }.forEach(File::delete)
        val entries = files.filter { it.name.endsWith(WaveformCacheKey.FILE_SUFFIX) }
        if (entries.size <= maxEntries) return
        entries
            .map { it to it.lastModified() }
            .sortedBy { it.second }
            .take(entries.size - maxEntries)
            .forEach { it.first.delete() }
    }

    companion object {
        /** About 400 bytes each, but one filesystem block on disk: roughly 4 MB at the limit. */
        const val DEFAULT_MAX_ENTRIES = 1000
    }
}
