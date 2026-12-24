package com.pixel.player.data.playlist

import com.pixel.player.utils.decodeTextFile
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.Charset

private val M3U_EXTENSION = Regex("\\.m3u8?$", RegexOption.IGNORE_CASE)

/** Follows the playlist name in the file a replaced version waits in until the new one is complete. */
internal const val M3U_BACKUP_MARK = ".pixelplayer-backup-"

internal fun isM3uFileName(name: String): Boolean = M3U_EXTENSION.containsMatchIn(name)

/** The playlist name an M3U file called [fileName] stands for, or null when it has none. */
internal fun playlistNameFromFile(fileName: String): String? = fileName
    .replace(M3U_EXTENSION, "")
    .substringBefore(M3U_BACKUP_MARK)
    .trim()
    .ifEmpty { null }

/**
 * The text of a playlist file, or null when it is larger than [maxBytes]. An encoding nothing
 * recognizes is read as windows-1252: names in plain ASCII, often most of them, stay right.
 */
internal fun InputStream.readPlaylistText(maxBytes: Int): String? {
    val content = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (count > maxBytes - content.size()) return null
        content.write(buffer, 0, count)
    }
    val bytes = content.toByteArray()
    return bytes.decodeTextFile() ?: String(bytes, Charset.forName("windows-1252"))
}

/**
 * The plain path of a playlist entry that may be a `file://` address or percent-encoded. "+" stands
 * for itself in both.
 */
internal fun decodeFilePath(entry: String): String {
    val path = if (entry.startsWith("file:", ignoreCase = true)) {
        val address = entry.substring("file:".length)
        // Between the two slashes and the path there can be a host, such as "localhost".
        if (address.startsWith("//")) address.substring(address.indexOf('/', startIndex = 2).coerceAtLeast(2)) else address
    } else {
        entry
    }
    if ('%' !in path) return path
    return try {
        URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        path
    }
}
