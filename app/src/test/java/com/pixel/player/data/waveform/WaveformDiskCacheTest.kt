package com.pixel.player.data.waveform

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.AudioWindow
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class WaveformDiskCacheTest {

    @TempDir
    lateinit var directory: File

    private val waveform = Waveform(
        peaks = floatArrayOf(0f, 0.25f, 0.5f, 1f),
        rms = floatArrayOf(0.1f, 0.2f, 0.3f, 0.9f)
    )

    @Test
    fun `file format round-trips within one quantization step`() {
        val decoded = WaveformFileFormat.decode(WaveformFileFormat.encode(waveform))!!

        assertThat(decoded.bucketCount).isEqualTo(4)
        waveform.peaks.forEachIndexed { i, v -> assertThat(decoded.peaks[i]).isWithin(1f / 255f).of(v) }
        waveform.rms.forEachIndexed { i, v -> assertThat(decoded.rms[i]).isWithin(1f / 255f).of(v) }
        assertThat(WaveformFileFormat.encode(decoded)).isEqualTo(WaveformFileFormat.encode(waveform))
    }

    @Test
    fun `decode rejects foreign, truncated and padded data`() {
        val bytes = WaveformFileFormat.encode(waveform)

        assertThat(WaveformFileFormat.decode(bytes.copyOf(bytes.size - 1))).isNull()
        assertThat(WaveformFileFormat.decode(bytes + 0)).isNull()
        assertThat(WaveformFileFormat.decode(bytes.copyOf().also { it[0] = 'X'.code.toByte() })).isNull()
        assertThat(WaveformFileFormat.decode(bytes.copyOf().also { it[4] = 99 })).isNull()
        assertThat(WaveformFileFormat.decode(ByteArray(0))).isNull()
    }

    @Test
    fun `cache key changes with the file's size or modification time`() {
        val key = WaveformCacheKey("42", fileSize = 1_000, lastModified = 5)

        assertThat(key.fileName).isEqualTo(WaveformCacheKey("42", 1_000, 5).fileName)
        assertThat(key.fileName).endsWith(WaveformCacheKey.FILE_SUFFIX)
        assertThat(key.fileName).isNotEqualTo(WaveformCacheKey("42", 1_001, 5).fileName)
        assertThat(key.fileName).isNotEqualTo(WaveformCacheKey("42", 1_000, 6).fileName)
        assertThat(key.fileName).isNotEqualTo(WaveformCacheKey("43", 1_000, 5).fileName)
        val track = key.copy(window = AudioWindow(0, 1_000))
        assertThat(track.fileName).isNotEqualTo(key.fileName)
        assertThat(track.fileName).isNotEqualTo(key.copy(window = AudioWindow(0, 2_000)).fileName)
    }

    @Test
    fun `written waveform reads back and a rewritten file misses`() {
        val cache = WaveformDiskCache(directory)
        val key = WaveformCacheKey("1", 100, 200)

        cache.write(key, waveform)

        assertThat(cache.read(key)).isEqualTo(WaveformFileFormat.decode(WaveformFileFormat.encode(waveform)))
        assertThat(cache.read(key.copy(lastModified = 201))).isNull()
    }

    @Test
    fun `eviction drops the least recently read entry`() {
        var now = 1_700_000_000_000L
        val cache = WaveformDiskCache(directory, maxEntries = 2, clock = { now })
        val first = WaveformCacheKey("first", 1, 1)
        val second = WaveformCacheKey("second", 1, 1)
        val third = WaveformCacheKey("third", 1, 1)

        cache.write(first, waveform)
        now += 10_000
        cache.write(second, waveform)
        now += 10_000
        assertThat(cache.read(first)).isNotNull()
        now += 10_000
        cache.write(third, waveform)

        assertThat(cache.read(second)).isNull()
        assertThat(cache.read(first)).isNotNull()
        assertThat(cache.read(third)).isNotNull()
        assertThat(directory.list()!!.toList()).hasSize(2)
    }

    @Test
    fun `a corrupt entry misses and is deleted`() {
        val cache = WaveformDiskCache(directory)
        val key = WaveformCacheKey("1", 1, 1)
        val file = File(directory, key.fileName).apply { writeBytes(byteArrayOf(1, 2, 3)) }

        assertThat(cache.read(key)).isNull()
        assertThat(file.exists()).isFalse()
    }
}
