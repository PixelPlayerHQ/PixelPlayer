package com.pixel.player.desktop.library

import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.engine.ProbeResult
import com.pixel.player.desktop.model.AudioFormat
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

/** "Songs" that are text files with one `tag=value` per line. Without a duration they are broken. */
internal class FakeProbe : MediaProbe {
    val probed: MutableList<String> = Collections.synchronizedList(ArrayList())
    val coversRead: MutableList<String> = Collections.synchronizedList(ArrayList())
    val covers = HashMap<String, ByteArray>()

    override fun probe(path: String): ProbeResult? {
        probed += Path.of(path).fileName.toString()
        val tags = tagsOf(path)
        val duration = tags["duration"]?.toLong() ?: return null
        val format = AudioFormat("flac", 44_100, 16, 900, 2)
        return ProbeResult(duration, format, hasCover = "cover" in tags, tags - "duration" - "cover")
    }

    override fun cover(path: String): ByteArray? {
        coversRead += path
        return covers[tagsOf(path)["cover"]]
    }

    private fun tagsOf(path: String) = Files.readAllLines(Path.of(path))
        .associate { it.substringBefore('=') to it.substringAfter('=') }
}

internal fun Path.song(name: String, vararg tags: Pair<String, String>, duration: Int = 1000): Path =
    resolve(name).createParentDirectories().apply {
        writeText((tags.toList() + ("duration" to "$duration")).joinToString("\n") { (key, value) -> "$key=$value" })
    }
