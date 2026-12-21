package com.lostf1sh.pixelplayeross.presentation.share

/** Text shaping for share cards: pure, so the layout decisions are testable. */
internal object ShareCardText {

    /** Longest lyric line a card prints; longer lines are cut at a word. */
    const val MAX_LINE_CHARS = 160

    private const val ELLIPSIS = "…"
    private val WHITESPACE = Regex("\\s+")

    fun normalize(text: String): String = text.replace(WHITESPACE, " ").trim()

    /**
     * Collapses whitespace, drops empty lines and caps both the line count and each line's length,
     * so a card never receives more text than it was laid out for.
     */
    fun cardLines(
        lines: List<String>,
        maxLines: Int = MAX_SHARE_LYRIC_LINES,
        maxChars: Int = MAX_LINE_CHARS,
    ): List<String> = lines.asSequence()
        .map(::normalize)
        .filter { it.isNotEmpty() }
        .take(maxLines)
        .map { truncateAtWord(it, maxChars) }
        .toList()

    /**
     * Shortens [text] to at most [maxChars] characters, ellipsis included. Cuts at the last word
     * boundary when that keeps at least half the room, otherwise mid-word.
     */
    fun truncateAtWord(text: String, maxChars: Int): String {
        require(maxChars >= 1) { "maxChars must be positive" }
        if (text.length <= maxChars) return text
        val room = maxChars - ELLIPSIS.length
        if (room <= 0) return ELLIPSIS
        val cut = safeTake(text, room)
        // The cut already ends a word when the next character is a space.
        val endsWord = text.getOrNull(cut.length) == ' '
        val lastSpace = cut.lastIndexOf(' ')
        val base = when {
            endsWord -> cut
            lastSpace >= room / 2 -> cut.substring(0, lastSpace)
            else -> cut
        }
        return base.trimEnd(' ', ',', ';', ':', '-', '–', '—') + ELLIPSIS
    }

    /** Hard cut to [maxChars] characters, ellipsis included. */
    fun truncateChars(text: String, maxChars: Int): String {
        require(maxChars >= 1) { "maxChars must be positive" }
        if (text.length <= maxChars) return text
        return safeTake(text, maxChars - ELLIPSIS.length).trimEnd() + ELLIPSIS
    }

    /**
     * A receipt row exactly [columns] characters wide: [left] on the left, [right] flush right,
     * dot leaders between. The left side is shortened first; the right side only when it alone
     * cannot fit.
     */
    fun receiptRow(left: String, right: String, columns: Int): String {
        require(columns >= 1) { "columns must be positive" }
        if (right.isEmpty()) return truncateChars(left, columns).padEnd(columns)
        if (right.length >= columns - 1) return truncateChars(right, columns).padStart(columns)
        val leftRoom = columns - right.length - 1
        val shownLeft = truncateChars(left, leftRoom)
        val gap = columns - shownLeft.length - right.length
        val filler = if (gap >= 3) " " + ".".repeat(gap - 2) + " " else " ".repeat(gap)
        return shownLeft + filler + right
    }

    /** [text] centered in [columns] characters, cut when longer. */
    fun receiptCentered(text: String, columns: Int): String {
        val shown = truncateChars(text, columns)
        val start = (columns - shown.length) / 2
        return (" ".repeat(start) + shown).padEnd(columns)
    }

    /** A deterministic barcode for [seed]: bar widths in modules, alternating bar and gap. */
    fun barcodeWidths(seed: String, bars: Int): List<Int> {
        var state = seed.fold(1125899906842597L) { hash, char -> 31 * hash + char.code }
        return List(bars) {
            state = state xor (state shl 13)
            state = state xor (state ushr 7)
            state = state xor (state shl 17)
            1 + (state ushr 33).toInt().mod(3)
        }
    }

    private fun safeTake(text: String, count: Int): String {
        val end = count.coerceIn(0, text.length)
        // Never leave half of a surrogate pair (emoji, rare CJK) at the cut.
        return if (end > 0 && Character.isHighSurrogate(text[end - 1])) text.substring(0, end - 1) else text.substring(0, end)
    }
}
