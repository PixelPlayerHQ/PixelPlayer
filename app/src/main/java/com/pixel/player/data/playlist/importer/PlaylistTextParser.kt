package com.pixel.player.data.playlist.importer

import com.pixel.player.data.playlist.decodeFilePath

/** One song of an imported list, as the file describes it. */
data class ImportEntry(
    /** The line or row as shown in the review screen. */
    val source: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    /** "A - B" text where A could be the title rather than the artist. */
    val ambiguousOrder: Boolean = false,
)

enum class ImportFormat { CSV, M3U, TEXT }

data class ParsedImport(
    val format: ImportFormat,
    val entries: List<ImportEntry>,
    /** A playlist name from the file (#PLAYLIST) or its file name. */
    val suggestedName: String?,
    /** The list goes on after [entries], which stop at [PlaylistTextParser.MAX_ENTRIES]. */
    val isTruncated: Boolean,
)

/**
 * Reads playlists exported by other apps: CSV (Exportify and similar, with title/artist
 * columns), M3U/M3U8 whose paths do not exist here (titles from #EXTINF or file names), and
 * plain "Artist - Title" lists, one song per line.
 */
object PlaylistTextParser {
    const val MAX_ENTRIES = 5_000
    private const val MAX_FIELD_LENGTH = 500

    private val TITLE_COLUMNS = listOf("track name", "title", "song", "song name", "track", "name")
    private val ARTIST_COLUMNS = listOf("artist name(s)", "artist name", "artist names", "artists", "artist")
    private val ALBUM_COLUMNS = listOf("album name", "album", "album title")
    private val DURATION_MS_COLUMNS = listOf("duration (ms)", "duration_ms", "duration ms")

    private val DASH_SEPARATOR = Regex("\\s+[-–—]\\s+")
    private val LEADING_NUMBER = Regex("^\\s*\\d{1,4}\\s*[.):\\]]\\s*")
    private val FILE_TRACK_NUMBER = Regex("^\\s*\\d{1,3}(?:\\s*[-.]\\s*|\\s+)")
    private val AUDIO_EXTENSION = Regex("\\.[A-Za-z0-9]{2,5}$")

    fun parse(text: String, fileName: String? = null): ParsedImport {
        val content = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val lines = content.lines()
        val firstLine = lines.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val extension = fileName?.substringAfterLast('.', "")?.lowercase()
        val nameFromFile = fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }

        val isM3u = extension == "m3u" || extension == "m3u8" ||
            firstLine.startsWith("#EXTM3U", ignoreCase = true) ||
            lines.any { it.startsWith("#EXTINF", ignoreCase = true) }
        if (isM3u) return parseM3u(lines, nameFromFile)

        val delimiter = csvDelimiter(firstLine)
        if (delimiter != null) {
            val header = splitCsvRecord(firstLine, delimiter).map { it.trim().lowercase() }
            val titleColumn = columnOf(header, TITLE_COLUMNS)
            if (titleColumn != null) return parseCsv(content, delimiter, header, titleColumn, nameFromFile)
        }
        return parsedImport(ImportFormat.TEXT, lines.asSequence().mapNotNull(::parseTextLine), nameFromFile)
    }

    private fun parsedImport(format: ImportFormat, entries: Sequence<ImportEntry>, name: String?): ParsedImport {
        val read = entries.take(MAX_ENTRIES + 1).toList()
        return ParsedImport(format, read.take(MAX_ENTRIES), name, isTruncated = read.size > MAX_ENTRIES)
    }

    private fun parseTextLine(line: String): ImportEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) return null
        val clean = trimmed.replace(LEADING_NUMBER, "").take(MAX_FIELD_LENGTH)
        return entryFromName(clean, source = trimmed)
    }

    /** "Artist - Title", or just a title. */
    private fun entryFromName(name: String, source: String, durationMs: Long? = null): ImportEntry? {
        val parts = name.split(DASH_SEPARATOR, limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            ImportEntry(source, title = parts[1].trim(), artist = parts[0].trim(), durationMs = durationMs, ambiguousOrder = true)
        } else {
            name.trim().takeIf { it.isNotEmpty() }?.let { ImportEntry(source, title = it, durationMs = durationMs) }
        }
    }

    private fun parseM3u(lines: List<String>, nameFromFile: String?): ParsedImport {
        val entries = ArrayList<ImportEntry>()
        var name = nameFromFile
        var pendingInfo: Pair<String, Long?>? = null
        for (raw in lines) {
            if (entries.size > MAX_ENTRIES) break
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#PLAYLIST:", ignoreCase = true) ->
                    name = line.substringAfter(':').trim().takeIf { it.isNotEmpty() } ?: name
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val info = line.substringAfter(':', "")
                    val seconds = info.substringBefore(',').trim().split(' ').firstOrNull()?.toLongOrNull()
                    val display = info.substringAfter(',', "").trim().take(MAX_FIELD_LENGTH)
                    pendingInfo = display to seconds?.takeIf { it > 0 }?.times(1000)
                }
                line.startsWith("#") -> Unit
                else -> {
                    val info = pendingInfo
                    pendingInfo = null
                    val entry = if (info != null && info.first.isNotEmpty()) {
                        entryFromName(info.first, source = info.first, durationMs = info.second)
                    } else {
                        val fileName = decodeFilePath(line).substringAfterLast('/').substringAfterLast('\\')
                            .replace(AUDIO_EXTENSION, "")
                            .replace(FILE_TRACK_NUMBER, "")
                            .take(MAX_FIELD_LENGTH)
                        entryFromName(fileName, source = line.take(MAX_FIELD_LENGTH))
                    }
                    entry?.let(entries::add)
                }
            }
        }
        // A trailing #EXTINF with no path still names a song.
        pendingInfo?.takeIf { it.first.isNotEmpty() }?.let { (display, duration) ->
            entryFromName(display, display, duration)?.let(entries::add)
        }
        return parsedImport(ImportFormat.M3U, entries.asSequence(), name)
    }

    private fun parseCsv(
        content: String,
        delimiter: Char,
        header: List<String>,
        titleColumn: Int,
        nameFromFile: String?,
    ): ParsedImport {
        val artistColumn = columnOf(header, ARTIST_COLUMNS)
        val albumColumn = columnOf(header, ALBUM_COLUMNS)
        val durationColumn = columnOf(header, DURATION_MS_COLUMNS)
        val entries = csvRecords(content, delimiter).drop(1).mapNotNull { fields ->
            val title = fields.getOrNull(titleColumn)?.trim()?.take(MAX_FIELD_LENGTH)
            if (title.isNullOrEmpty()) return@mapNotNull null
            val artist = artistColumn?.let { fields.getOrNull(it) }?.trim()?.take(MAX_FIELD_LENGTH)?.takeIf { it.isNotEmpty() }
            ImportEntry(
                source = if (artist != null) "$artist - $title" else title,
                title = title,
                artist = artist,
                album = albumColumn?.let { fields.getOrNull(it) }?.trim()?.take(MAX_FIELD_LENGTH)?.takeIf { it.isNotEmpty() },
                durationMs = durationColumn?.let { fields.getOrNull(it) }?.trim()?.toLongOrNull()?.takeIf { it > 0 },
            )
        }
        return parsedImport(ImportFormat.CSV, entries, nameFromFile)
    }

    private fun columnOf(header: List<String>, names: List<String>): Int? =
        names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } }

    /** The delimiter of a CSV header line, or null when the line does not look like one. */
    private fun csvDelimiter(header: String): Char? = listOf(',', ';', '\t')
        .map { delimiter -> delimiter to splitCsvRecord(header, delimiter).size }
        .filter { it.second > 1 }
        .maxByOrNull { it.second }
        ?.first

    private fun splitCsvRecord(line: String, delimiter: Char): List<String> =
        csvRecords(line, delimiter).firstOrNull().orEmpty()

    /** RFC 4180 records: quoted fields may hold delimiters, doubled quotes and line breaks. */
    internal fun csvRecords(content: String, delimiter: Char): Sequence<List<String>> = sequence {
        val fields = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        var recordHasContent = false
        while (index < content.length) {
            val char = content[index]
            if (inQuotes) {
                if (char == '"') {
                    if (index + 1 < content.length && content[index + 1] == '"') {
                        field.append('"')
                        index++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(char)
                }
            } else {
                when (char) {
                    '"' -> { inQuotes = true; recordHasContent = true }
                    delimiter -> { fields += field.toString(); field.clear(); recordHasContent = true }
                    '\n' -> {
                        if (recordHasContent || field.isNotEmpty()) {
                            fields += field.toString()
                            yield(fields.toList())
                        }
                        fields.clear()
                        field.clear()
                        recordHasContent = false
                    }
                    else -> { field.append(char); recordHasContent = true }
                }
            }
            index++
        }
        if (recordHasContent || field.isNotEmpty()) {
            fields += field.toString()
            yield(fields.toList())
        }
    }
}
