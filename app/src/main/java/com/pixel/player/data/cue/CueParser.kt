package com.pixel.player.data.cue

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Parses CUE sheets (`FILE` / `TRACK` / `INDEX` / `TITLE` / `PERFORMER` / `REM`) without
 * depending on Android, so it can be unit tested on the JVM.
 *
 * The parser is lenient: unknown lines, empty lines and tracks without an `INDEX 01` are skipped
 * instead of failing the whole sheet, because a single odd line in a rip must not hide the album.
 * Track times are converted from `MM:SS:FF` (75 frames per second) to milliseconds.
 */
object CueParser {
    private val WINDOWS_1251: Charset = Charset.forName("windows-1251")
    private val UTF_8: Charset = Charsets.UTF_8
    private val UTF_16_LE: Charset = Charsets.UTF_16LE
    private val UTF_16_BE: Charset = Charsets.UTF_16BE
    private val FILE_TYPES = setOf("WAVE", "MP3", "BINARY", "AIFF", "MOTOROLA")

    /** Parses the raw bytes of a `.cue` file, detecting UTF-8, UTF-16 with BOM, or Windows-1251. */
    fun parse(bytes: ByteArray): CueSheet? {
        if (bytes.isEmpty()) return null
        return parse(decode(bytes))
    }

    /** Parses already decoded CUE text. Returns null when it contains no playable tracks. */
    fun parse(text: String): CueSheet? {
        var albumTitle: String? = null
        var albumPerformer: String? = null
        var year: Int? = null
        var genre: String? = null
        var discNumber: Int? = null

        val files = ArrayList<CueFileBuilder>()
        var currentFile: CueFileBuilder? = null
        var currentTrack: TrackBuilder? = null
        var inTrack = false

        fun finishTrack() {
            val track = currentTrack ?: return
            currentTrack = null
            val file = currentFile ?: return
            if (track.index01Ms != null) {
                file.tracks += track
            }
        }

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim().trim('\uFEFF')
            if (line.isEmpty()) continue
            val space = line.indexOf(' ')
            val command = (if (space < 0) line else line.substring(0, space)).uppercase(Locale.ROOT)
            val rest = if (space < 0) "" else line.substring(space + 1).trim()

            when (command) {
                "FILE" -> {
                    finishTrack()
                    inTrack = false
                    val name = parseFileName(rest)
                    if (name.isNotEmpty()) {
                        val builder = CueFileBuilder(name)
                        currentFile = builder
                        files += builder
                    } else {
                        currentFile = null
                    }
                }

                "TRACK" -> {
                    finishTrack()
                    inTrack = false
                    if (currentFile == null) continue
                    val parts = rest.split(WHITESPACE, limit = 2)
                    val number = parts.firstOrNull()?.toIntOrNull() ?: continue
                    val type = parts.getOrNull(1)?.trim()?.uppercase(Locale.ROOT).orEmpty()
                    // Only audio tracks are playable; data tracks of mixed-mode discs are skipped.
                    if (type.isNotEmpty() && type != "AUDIO") continue
                    currentTrack = TrackBuilder(number)
                    inTrack = true
                }

                "TITLE" -> {
                    val value = unquote(rest).takeIf { it.isNotEmpty() }
                    if (inTrack) currentTrack?.title = value else albumTitle = value
                }

                "PERFORMER" -> {
                    val value = unquote(rest).takeIf { it.isNotEmpty() }
                    if (inTrack) currentTrack?.performer = value else albumPerformer = value
                }

                "SONGWRITER" -> {
                    // Only the per-track value is meaningful, and it is not shown anywhere yet.
                }

                "INDEX" -> {
                    val track = currentTrack ?: continue
                    val parts = rest.split(WHITESPACE, limit = 2)
                    val indexNumber = parts.getOrNull(0)?.toIntOrNull() ?: continue
                    val timeMs = parseTimestamp(parts.getOrNull(1)) ?: continue
                    when (indexNumber) {
                        0 -> track.index00Ms = timeMs
                        1 -> track.index01Ms = timeMs
                    }
                }

                "REM" -> {
                    val remSpace = rest.indexOf(' ')
                    val key = (if (remSpace < 0) rest else rest.substring(0, remSpace)).uppercase(Locale.ROOT)
                    val value = if (remSpace < 0) "" else unquote(rest.substring(remSpace + 1).trim())
                    when (key) {
                        "DATE" -> year = YEAR_REGEX.find(value)?.value?.toIntOrNull() ?: year
                        "GENRE" -> if (value.isNotEmpty()) genre = value
                        "DISCNUMBER" -> value.trim().toIntOrNull()?.let { discNumber = it }
                    }
                }

                "PREGAP", "POSTGAP", "ISRC", "FLAGS", "CATALOG" -> Unit
            }
        }
        finishTrack()

        val parsedFiles = files.mapNotNull { builder ->
            val tracks = builder.tracks
            if (tracks.isEmpty()) return@mapNotNull null
            val withEnds = tracks.mapIndexed { index, track ->
                val start = track.index01Ms ?: return@mapIndexed null
                val next = tracks.getOrNull(index + 1)
                val end = next?.let { nextBoundary(start, it) }
                CueTrack(
                    number = track.number,
                    title = track.title,
                    performer = track.performer,
                    startMs = start,
                    endMs = end,
                )
            }
            CueFile(builder.fileName, withEnds.filterNotNull())
        }
        if (parsedFiles.isEmpty()) return null
        return CueSheet(
            title = albumTitle,
            performer = albumPerformer,
            year = year,
            genre = genre,
            discNumber = discNumber,
            files = parsedFiles,
        )
    }

    /**
     * The end of a track followed by [next]: where the next track's pregap begins when it has one,
     * because the pregap is not part of the previous song's audio. Falls back to the next track's
     * start when the pregap is missing or not after this track's start.
     */
    private fun nextBoundary(startMs: Long, next: TrackBuilder): Long {
        val pregapStart = next.index00Ms
        val nextStart = next.index01Ms ?: return startMs
        return if (pregapStart != null && pregapStart > startMs && pregapStart <= nextStart) {
            pregapStart
        } else {
            nextStart
        }
    }

    /** Decodes CUE bytes: BOM-marked UTF-8/UTF-16, strict UTF-8, then Windows-1251 (common in RU rips). */
    internal fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, UTF_16_LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, UTF_16_BE)
        }
        val decoded = try {
            UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            null
        }
        return decoded ?: String(bytes, WINDOWS_1251)
    }

    /** Parses `MM:SS:FF` (75 frames per second) into milliseconds. Minutes may exceed 59. */
    internal fun parseTimestamp(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val parts = value.trim().split(':')
        if (parts.size != 3) return null
        val minutes = parts[0].toLongOrNull() ?: return null
        val seconds = parts[1].toLongOrNull() ?: return null
        val frames = parts[2].toLongOrNull() ?: return null
        if (minutes < 0 || seconds < 0 || frames < 0) return null
        return (minutes * 60_000L) + (seconds * 1_000L) + (frames * 1_000L / 75L)
    }

    private fun parseFileName(rest: String): String {
        val trimmed = rest.trim()
        if (trimmed.startsWith("\"")) {
            val close = trimmed.indexOf('"', startIndex = 1)
            if (close > 1) return trimmed.substring(1, close).trim()
        }
        // Unquoted names may end in the file type: FILE album.flac WAVE, or be a bare name.
        val lastSpace = trimmed.lastIndexOf(' ')
        if (lastSpace > 0) {
            val type = trimmed.substring(lastSpace + 1).trim().uppercase(Locale.ROOT)
            if (type in FILE_TYPES) return trimmed.substring(0, lastSpace).trim()
        }
        return trimmed
    }

    private fun unquote(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return trimmed.substring(1, trimmed.length - 1)
        }
        return trimmed
    }

    private val WHITESPACE = Regex("\\s+")
    private val YEAR_REGEX = Regex("\\b(\\d{4})\\b")

    private class TrackBuilder(val number: Int) {
        var title: String? = null
        var performer: String? = null
        var index00Ms: Long? = null
        var index01Ms: Long? = null
    }

    private class CueFileBuilder(val fileName: String) {
        val tracks = ArrayList<TrackBuilder>()
    }
}
