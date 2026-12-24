package com.pixel.player.presentation.share

/** Widths, in pixels, of the parts of a receipt row; see [ShareCardText.receiptRowWidths]. */
internal data class ReceiptRowWidths(val label: Int, val leader: Int, val value: Int)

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

    /**
     * Splits a receipt row [width] pixels wide between a label and a value of the given natural
     * widths. The value stays whole unless it is wider than the row, and the label gives way to
     * it. What is left between them, less a [gap] on each side, is for dot leaders; it is 0 when
     * it is narrower than [minLeader].
     */
    fun receiptRowWidths(width: Int, label: Int, value: Int, gap: Int, minLeader: Int): ReceiptRowWidths {
        val shownValue = value.coerceAtMost(width)
        val labelRoom = if (shownValue == 0) width else (width - shownValue - gap).coerceAtLeast(0)
        val shownLabel = label.coerceAtMost(labelRoom)
        val leader = width - shownLabel - shownValue - 2 * gap
        return ReceiptRowWidths(
            label = shownLabel,
            leader = if (shownValue > 0 && leader >= minLeader) leader else 0,
            value = shownValue,
        )
    }

    /**
     * How many of the stacked rows of the given [heights], counted from the top, fit whole within
     * [maxHeight]. A row marked in [leadsNext] (a heading, the space above one) does not count
     * when the row below it does not fit.
     */
    fun wholeRowCount(heights: List<Int>, leadsNext: List<Boolean>, maxHeight: Int): Int {
        var bottom = 0
        var count = 0
        for (height in heights) {
            bottom += height
            if (bottom > maxHeight) break
            count++
        }
        while (count > 0 && leadsNext[count - 1]) count--
        return count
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
