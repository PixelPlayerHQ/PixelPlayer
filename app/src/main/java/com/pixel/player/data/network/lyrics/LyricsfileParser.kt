package com.pixel.player.data.network.lyrics

import java.util.Locale

/**
 * Converts LRCLIB's open Lyricsfile YAML payload into the enhanced-LRC format we persist.
 *
 * Uses a self-contained, fuzz-hardened YAML subset parser tailored to the Lyricsfile v1.0 schema
 * (`version`, `lines`, `text`, `start_ms`, `words`) to avoid bundling SnakeYAML's full reflective
 * engine.
 */
internal object LyricsfileParser {
    private const val MAX_LYRICSFILE_CODE_POINTS = 1_000_000
    private const val MAX_LINES = 10_000
    private const val MAX_WORDS_PER_LINE = 2_000
    private const val MAX_NESTING_DEPTH = 20
    private val BLOCK_SCALAR_INDICATORS = Regex("[|>](?:[+-]?[1-9]?|[1-9][+-])")

    /** The timed lines of [rawLyricsfile], or null when it has none with text. */
    fun toEnhancedLrc(rawLyricsfile: String?): String? {
        val source = rawLyricsfile?.takeIf { it.isNotBlank() } ?: return null
        if (source.length > MAX_LYRICSFILE_CODE_POINTS) return null

        val root = runCatching { MiniYamlParser(source).parseRootMap() }.getOrNull()
            ?: return null
        // Lyricsfile is still a draft. Refuse unknown versions instead of silently
        // interpreting a future, potentially incompatible schema as version 1.0.
        if (root["version"]?.toString() != "1.0") return null
        val lines = (root["lines"] as? List<*>)
            ?.take(MAX_LINES)
            .orEmpty()

        return lines.mapNotNull(::parseLine)
            .takeIf { parsed -> parsed.any { it.content.isNotEmpty() } }
            ?.joinToString("\n") { "[${formatTimestamp(it.startMs)}]${it.content}" }
    }

    /** A line without text marks an instrumental break, like a bare `[mm:ss.xx]` in LRC. */
    private fun parseLine(rawLine: Any?): TimedLine? {
        val line = rawLine as? Map<*, *> ?: return null
        val text = line["text"]?.toString()?.sanitizeLineText().orEmpty()
        val rawWords = (line["words"] as? List<*>)
            ?.take(MAX_WORDS_PER_LINE)
            .orEmpty()
        val words = rawWords.mapNotNull(::parseWord)
        val startMs = line["start_ms"].asMilliseconds()
            ?: words.firstOrNull()?.startMs
            ?: return null

        val content = if (words.isNotEmpty()) {
            buildWordSyncedContent(text, words)
        } else {
            text
        }
        return TimedLine(startMs = startMs, content = content.ifBlank { "" })
    }

    /**
     * Lyricsfile's line text is canonical; word entries from some providers omit punctuation or
     * surrounding spaces. Place timing tags at the matching word positions in that canonical text
     * so enhanced-LRC playback keeps both timing and the exact visible lyric.
     */
    private fun buildWordSyncedContent(text: String, words: List<TimedWord>): String {
        if (text.isNotBlank()) {
            val aligned = StringBuilder()
            var cursor = 0
            var allWordsAligned = true
            for (word in words) {
                val token = word.text.sanitizeLineText().trim()
                if (token.isEmpty()) continue
                val position = text.indexOf(token, startIndex = cursor)
                if (position < cursor) {
                    allWordsAligned = false
                    break
                }
                aligned.append(text, cursor, position)
                aligned.append('<').append(formatTimestamp(word.startMs)).append('>')
                aligned.append(token)
                cursor = position + token.length
            }
            if (allWordsAligned && aligned.isNotEmpty()) {
                aligned.append(text, cursor, text.length)
                return aligned.toString()
            }
        }

        return words.joinToString(separator = "") { word ->
            "<${formatTimestamp(word.startMs)}>${word.text.sanitizeLineText()}"
        }
    }

    private fun parseWord(rawWord: Any?): TimedWord? {
        val word = rawWord as? Map<*, *> ?: return null
        val text = word["text"]?.toString()?.takeIf { it.isNotEmpty() } ?: return null
        val startMs = word["start_ms"].asMilliseconds() ?: return null
        return TimedWord(startMs = startMs, text = text)
    }

    private fun Any?.asMilliseconds(): Int? {
        val value = when (this) {
            is Number -> toLong()
            is String -> toLongOrNull()
            else -> null
        } ?: return null
        return value.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
    }

    private fun String.sanitizeLineText(): String =
        replace('\r', ' ').replace('\n', ' ')

    private fun formatTimestamp(timeMs: Int): String {
        val totalSeconds = timeMs / 1_000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val hundredths = (timeMs % 1_000) / 10
        return String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, hundredths)
    }

    private data class TimedLine(
        val startMs: Int,
        val content: String,
    )

    private data class TimedWord(
        val startMs: Int,
        val text: String,
    )

    private data class RawLine(val indent: Int, val content: String)

    /**
     * Minimal, strict YAML block/flow parser supporting mappings, sequences, quoted scalars,
     * block scalars (`|`, `>`), empty flow collections (`[]`, `{}`), and comments while rejecting
     * aliases, duplicate keys, unclosed quotes/brackets, and excessive nesting.
     */
    private class MiniYamlParser(source: String) {
        private val lines: List<RawLine>
        private var index = 0

        init {
            val cleaned = ArrayList<RawLine>()
            val rawLines = source.split('\n').map { it.removeSuffix("\r") }
            var next = 0
            while (next < rawLines.size) {
                val withoutCr = rawLines[next++]
                var indent = 0
                while (indent < withoutCr.length && withoutCr[indent] == ' ') {
                    indent++
                }
                if (indent < withoutCr.length && withoutCr[indent] == '\t') {
                    throw IllegalArgumentException("Tabs are not allowed in YAML indentation")
                }
                val trimmed = withoutCr.substring(indent)
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed == "---" || trimmed == "...") {
                    continue
                }
                val header = blockScalarHeader(trimmed)
                if (header == null) {
                    cleaned.add(RawLine(indent, trimmed))
                    continue
                }
                // The block runs until the first non-blank line that is not indented past its
                // parent. Its text is taken as is: `#`, `---` and `key: value` mean nothing there.
                val parentIndent = indent + header.parentOffset
                val block = ArrayList<String>()
                while (next < rawLines.size &&
                    (rawLines[next].isBlank() || indentOf(rawLines[next]) > parentIndent)
                ) {
                    block.add(rawLines[next++])
                }
                val text = decodeBlockScalar(header.indicators, block, parentIndent)
                cleaned.add(RawLine(indent, trimmed.substring(0, header.start) + quote(text)))
            }
            lines = cleaned
        }

        /** A `|` or `>` value: where it starts in the line and how far in its parent node sits. */
        private class BlockScalarHeader(val start: Int, val parentOffset: Int, val indicators: String)

        private fun blockScalarHeader(content: String): BlockScalarHeader? {
            var parentOffset = 0
            var nodeStart = 0
            while (content.startsWith("- ", nodeStart)) {
                parentOffset = nodeStart
                nodeStart++
                while (nodeStart < content.length && content[nodeStart] == ' ') nodeStart++
            }
            val separator = findKeyValueSeparator(content.substring(nodeStart))
            var start = nodeStart
            if (separator >= 0) {
                parentOffset = nodeStart
                start = nodeStart + separator + 1
                while (start < content.length && content[start] == ' ') start++
            } else if (nodeStart == 0) {
                return null
            }
            val indicators = stripInlineComment(content.substring(start))
            return if (BLOCK_SCALAR_INDICATORS.matches(indicators)) {
                BlockScalarHeader(start, parentOffset, indicators)
            } else {
                null
            }
        }

        private fun decodeBlockScalar(indicators: String, block: List<String>, parentIndent: Int): String {
            val textIndent = indicators.firstOrNull(Char::isDigit)?.let { parentIndent + it.digitToInt() }
                ?: block.firstOrNull { it.isNotBlank() }?.let(::indentOf)
                ?: 0
            val textLines = block.map { it.drop(minOf(textIndent, indentOf(it))) }
            val text = if (indicators[0] == '|') {
                textLines.joinToString("\n")
            } else {
                // Folded: a line break is a space, and each blank line is a line break.
                textLines.dropLastWhile(String::isBlank)
                    .joinToString(" ") { it.ifBlank { "\n" } }
                    .replace(" \n ", "\n")
                    .replace("\n ", "\n")
            }
            return when {
                '+' in indicators -> text
                '-' in indicators -> text.trimEnd('\n')
                else -> text.trimEnd('\n').let { if (it.isEmpty()) it else it + "\n" }
            }
        }

        private fun indentOf(line: String): Int = line.indexOfFirst { it != ' ' }.let { if (it < 0) line.length else it }

        private fun quote(text: String): String =
            "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

        fun parseRootMap(): Map<String, Any?> {
            if (lines.isEmpty()) throw IllegalArgumentException("Empty YAML")
            val result = parseMapping(lines[0].indent, depth = 0)
            if (index != lines.size) throw IllegalArgumentException("Unexpected trailing YAML content")
            return result
        }

        private fun parseNode(minIndent: Int, depth: Int): Any? {
            if (depth > MAX_NESTING_DEPTH) throw IllegalArgumentException("YAML nesting depth exceeded")
            if (index >= lines.size || lines[index].indent < minIndent) return null
            val line = lines[index]
            return if (isSequenceItem(line.content)) {
                parseSequence(line.indent, depth + 1)
            } else {
                parseMapping(line.indent, depth + 1)
            }
        }

        private fun parseMapping(expectedIndent: Int, depth: Int): Map<String, Any?> {
            if (depth > MAX_NESTING_DEPTH) throw IllegalArgumentException("YAML nesting depth exceeded")
            val map = LinkedHashMap<String, Any?>()
            while (index < lines.size) {
                val line = lines[index]
                if (line.indent < expectedIndent) break
                if (line.indent > expectedIndent) throw IllegalArgumentException("Unexpected indentation")
                if (isSequenceItem(line.content)) break

                val (key, rawValue) = splitKeyValue(line.content)
                if (map.containsKey(key)) {
                    throw IllegalArgumentException("Duplicate YAML key: $key")
                }
                index++

                val value = if (rawValue.isEmpty()) {
                    if (index < lines.size && lines[index].indent > expectedIndent) {
                        parseNode(expectedIndent + 1, depth + 1)
                    } else if (index < lines.size && lines[index].indent == expectedIndent && isSequenceItem(lines[index].content)) {
                        // YAML allows block sequence items at the same indent as the parent mapping key.
                        parseSequence(expectedIndent, depth + 1)
                    } else {
                        null
                    }
                } else {
                    parseScalarOrFlow(rawValue)
                }
                map[key] = value
            }
            return map
        }

        private fun parseSequence(expectedIndent: Int, depth: Int): List<Any?> {
            if (depth > MAX_NESTING_DEPTH) throw IllegalArgumentException("YAML nesting depth exceeded")
            val list = ArrayList<Any?>()
            while (index < lines.size) {
                val line = lines[index]
                if (line.indent < expectedIndent) break
                if (line.indent > expectedIndent || !isSequenceItem(line.content)) break

                val afterDash = if (line.content.length == 1) "" else line.content.substring(1)
                val extraSpaces = afterDash.indexOfFirst { it != ' ' }.let { if (it < 0) 0 else it }
                val itemContent = afterDash.substring(extraSpaces)
                val itemIndent = expectedIndent + 1 + extraSpaces
                index++

                if (itemContent.isEmpty()) {
                    list.add(
                        if (index < lines.size && lines[index].indent > expectedIndent) {
                            parseNode(expectedIndent + 1, depth + 1)
                        } else {
                            null
                        }
                    )
                } else if (looksLikeKeyValue(itemContent)) {
                    val map = LinkedHashMap<String, Any?>()
                    val (firstKey, firstVal) = splitKeyValue(itemContent)
                    val parsedFirst = if (firstVal.isEmpty()) {
                        if (index < lines.size && lines[index].indent > itemIndent) {
                            parseNode(itemIndent + 1, depth + 1)
                        } else if (index < lines.size && lines[index].indent == itemIndent && isSequenceItem(lines[index].content)) {
                            parseSequence(itemIndent, depth + 1)
                        } else {
                            null
                        }
                    } else {
                        parseScalarOrFlow(firstVal)
                    }
                    map[firstKey] = parsedFirst

                    if (index < lines.size && lines[index].indent == itemIndent && !isSequenceItem(lines[index].content)) {
                        val rest = parseMapping(itemIndent, depth + 1)
                        for ((k, v) in rest) {
                            if (map.containsKey(k)) throw IllegalArgumentException("Duplicate YAML key: $k")
                            map[k] = v
                        }
                    }
                    list.add(map)
                } else {
                    list.add(parseScalarOrFlow(itemContent))
                }
            }
            return list
        }

        private fun isSequenceItem(content: String): Boolean =
            content == "-" || content.startsWith("- ")

        private fun looksLikeKeyValue(content: String): Boolean =
            findKeyValueSeparator(content) >= 0

        private fun splitKeyValue(content: String): Pair<String, String> {
            val sep = findKeyValueSeparator(content)
            if (sep <= 0) throw IllegalArgumentException("Expected key: value in '$content'")
            val rawKey = content.substring(0, sep).trim()
            val key = parseScalar(rawKey)?.toString()
                ?: throw IllegalArgumentException("Null key not allowed")
            val rest = content.substring(sep + 1).trimStart(' ')
            return key to stripInlineComment(rest)
        }

        private fun findKeyValueSeparator(content: String): Int {
            var inSingle = false
            var inDouble = false
            var i = 0
            while (i < content.length) {
                val c = content[i]
                when {
                    inSingle -> {
                        if (c == '\'') {
                            if (i + 1 < content.length && content[i + 1] == '\'') i++
                            else inSingle = false
                        }
                    }
                    inDouble -> {
                        if (c == '\\') i++
                        else if (c == '"') inDouble = false
                    }
                    c == '\'' -> inSingle = true
                    c == '"' -> inDouble = true
                    c == ':' && (i + 1 == content.length || content[i + 1] == ' ') -> return i
                }
                i++
            }
            return -1
        }

        private fun stripInlineComment(value: String): String {
            if (value.isEmpty()) return value
            var inSingle = false
            var inDouble = false
            var i = 0
            while (i < value.length) {
                val c = value[i]
                when {
                    inSingle -> {
                        if (c == '\'') {
                            if (i + 1 < value.length && value[i + 1] == '\'') i++
                            else inSingle = false
                        }
                    }
                    inDouble -> {
                        if (c == '\\') i++
                        else if (c == '"') inDouble = false
                    }
                    c == '\'' -> inSingle = true
                    c == '"' -> inDouble = true
                    c == '#' && (i == 0 || value[i - 1] == ' ') -> {
                        return value.substring(0, i).trimEnd(' ')
                    }
                }
                i++
            }
            return value.trimEnd(' ')
        }

        private fun parseScalarOrFlow(raw: String): Any? {
            if (raw.isEmpty()) return null
            val first = raw[0]
            if (first == '&' || first == '*') {
                throw IllegalArgumentException("YAML anchors/aliases are disabled")
            }
            if (first == '[') {
                if (!raw.endsWith(']')) throw IllegalArgumentException("Unclosed flow sequence")
                val inner = raw.substring(1, raw.length - 1).trim()
                if (inner.isEmpty()) return emptyList<Any?>()
                return splitFlowElements(inner).map { parseScalarOrFlow(it) }
            }
            if (first == '{') {
                if (!raw.endsWith('}')) throw IllegalArgumentException("Unclosed flow mapping")
                val inner = raw.substring(1, raw.length - 1).trim()
                if (inner.isEmpty()) return emptyMap<String, Any?>()
                val map = LinkedHashMap<String, Any?>()
                for (entry in splitFlowElements(inner)) {
                    val (k, v) = splitKeyValue(entry)
                    if (map.containsKey(k)) throw IllegalArgumentException("Duplicate YAML key: $k")
                    map[k] = parseScalarOrFlow(v)
                }
                return map
            }
            return parseScalar(raw)
        }

        private fun splitFlowElements(inner: String): List<String> {
            val parts = ArrayList<String>()
            var inSingle = false
            var inDouble = false
            var depth = 0
            var start = 0
            var i = 0
            while (i < inner.length) {
                val c = inner[i]
                when {
                    inSingle -> {
                        if (c == '\'') {
                            if (i + 1 < inner.length && inner[i + 1] == '\'') i++
                            else inSingle = false
                        }
                    }
                    inDouble -> {
                        if (c == '\\') i++
                        else if (c == '"') inDouble = false
                    }
                    c == '\'' -> inSingle = true
                    c == '"' -> inDouble = true
                    c == '[' || c == '{' -> depth++
                    c == ']' || c == '}' -> {
                        depth--
                        if (depth < 0) throw IllegalArgumentException("Unmatched closing bracket")
                    }
                    c == ',' && depth == 0 -> {
                        parts.add(inner.substring(start, i).trim())
                        start = i + 1
                    }
                }
                i++
            }
            if (inSingle || inDouble || depth != 0) {
                throw IllegalArgumentException("Unclosed quote or bracket in flow collection")
            }
            parts.add(inner.substring(start).trim())
            return parts
        }

        private fun parseScalar(raw: String): Any? {
            if (raw.isEmpty()) return null
            if (raw.startsWith('\'')) {
                if (raw.length < 2 || !raw.endsWith('\'')) {
                    throw IllegalArgumentException("Unclosed single-quoted scalar")
                }
                val sb = StringBuilder(raw.length - 2)
                var i = 1
                val end = raw.length - 1
                while (i < end) {
                    val c = raw[i]
                    if (c == '\'') {
                        if (i + 1 < end && raw[i + 1] == '\'') {
                            sb.append('\'')
                            i += 2
                        } else {
                            throw IllegalArgumentException("Unescaped single quote inside single-quoted scalar")
                        }
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                return sb.toString()
            }
            if (raw.startsWith('"')) {
                if (raw.length < 2 || !raw.endsWith('"')) {
                    throw IllegalArgumentException("Unclosed double-quoted scalar")
                }
                val sb = StringBuilder(raw.length - 2)
                var i = 1
                val end = raw.length - 1
                while (i < end) {
                    val c = raw[i]
                    if (c == '\\') {
                        if (i + 1 >= end) throw IllegalArgumentException("Trailing backslash")
                        when (val esc = raw[i + 1]) {
                            '"' -> { sb.append('"'); i += 2 }
                            '\\' -> { sb.append('\\'); i += 2 }
                            'n' -> { sb.append('\n'); i += 2 }
                            'r' -> { sb.append('\r'); i += 2 }
                            't' -> { sb.append('\t'); i += 2 }
                            '/' -> { sb.append('/'); i += 2 }
                            'u' -> {
                                if (i + 6 > end) throw IllegalArgumentException("Incomplete unicode escape")
                                val code = raw.substring(i + 2, i + 6).toInt(16)
                                sb.append(code.toChar())
                                i += 6
                            }
                            else -> { sb.append(esc); i += 2 }
                        }
                    } else if (c == '"') {
                        throw IllegalArgumentException("Unescaped double quote")
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                return sb.toString()
            }
            if (raw == "null" || raw == "~") return null
            if (raw == "true") return true
            if (raw == "false") return false
            raw.toLongOrNull()?.let { return it }
            return raw
        }
    }
}
