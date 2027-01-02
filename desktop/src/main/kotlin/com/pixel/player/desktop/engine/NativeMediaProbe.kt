package com.pixel.player.desktop.engine

import com.pixel.player.desktop.model.AudioFormat

object NativeMediaProbe : MediaProbe {

    override fun probe(path: String): ProbeResult? {
        val reader = NativeReader(NativeBridge.probe(path.encodeToByteArray()) ?: return null)
        val durationMs = reader.long()
        val sampleRate = reader.int()
        val bitDepth = reader.int()
        val bitrateKbps = reader.int()
        val channels = reader.int()
        val hasCover = reader.int() != 0
        val codec = reader.text()
        val tagCount = reader.int()
        val tags = LinkedHashMap<String, String>(tagCount * 2)
        // Tags of the file come before those of its audio stream, which only fill the gaps.
        repeat(tagCount) { tags.putIfAbsent(reader.text(), reader.text()) }
        return ProbeResult(durationMs, AudioFormat(codec, sampleRate, bitDepth, bitrateKbps, channels), hasCover, tags)
    }

    override fun cover(path: String): ByteArray? = NativeBridge.cover(path.encodeToByteArray())
}
