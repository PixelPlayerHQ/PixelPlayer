package com.pixel.player.presentation.components

import com.pixel.player.data.model.SyncedLine

/** The shortest silence that separates two paragraphs. */
internal const val MIN_PAUSE_MS = 3_000L

/** With fewer lines than this to compare, nothing can be called usual for the song. */
private const val MIN_COMPARED_LINES = 3

/** Whether this line only marks that nobody sings. The bubbles shown for it take room of their own. */
internal fun SyncedLine.isInstrumentalBreak(showBackgroundVocals: Boolean): Boolean =
    line.isBlank() && !(showBackgroundVocals && background?.text?.isNotBlank() == true)

/**
 * The lines with extra space below them, because the singing pauses before the next one. It only
 * depends on the lyrics, so the space is there before playback gets to it.
 *
 * Word timings tell when a line ends. Without them only an unusual distance to the next line does.
 * Either way a pause has to stand out from the rest of the song: a slow one would get space
 * everywhere. Lines next to an instrumental break get none, its bubbles already separate them.
 */
internal fun resolvePauseGaps(lines: List<SyncedLine>, showBackgroundVocals: Boolean): BooleanArray {
    val hasGap = BooleanArray(lines.size)
    val silencesMs = LongArray(lines.size)
    val endIsKnown = BooleanArray(lines.size)
    val comparable = ArrayList<Int>(lines.size)

    var sungUntilMs = Long.MIN_VALUE
    var allEndsKnown = true
    for (index in 0 until lines.lastIndex) {
        val line = lines[index]
        val next = lines[index + 1]
        // Singers who start together only pause once all of them are done.
        if (index == 0 || lines[index - 1].time != line.time) allEndsKnown = true
        if (line.isInstrumentalBreak(showBackgroundVocals)) continue

        val lastStartMs = line.lastWordStartMs(showBackgroundVocals)
        val lastEndMs = line.lastWordEndMs(showBackgroundVocals)
        val mainLineIsTimed = line.line.isBlank() || !line.words.isNullOrEmpty()
        allEndsKnown = allEndsKnown && mainLineIsTimed && lastEndMs > lastStartMs
        sungUntilMs = maxOf(sungUntilMs, lastStartMs, lastEndMs)

        if (next.time <= line.time || next.isInstrumentalBreak(showBackgroundVocals)) continue
        silencesMs[index] = (next.time - sungUntilMs).coerceAtLeast(0L)
        endIsKnown[index] = allEndsKnown
        comparable += index
    }

    fun distanceMs(index: Int): Long = (lines[index + 1].time - lines[index].time).toLong()
    val usualDistanceMs = usual(comparable.map(::distanceMs))
    val usualSilenceMs = usual(comparable.filter { endIsKnown[it] }.map { silencesMs[it] }) ?: 0L

    for (index in comparable) {
        if (silencesMs[index] < MIN_PAUSE_MS) continue
        hasGap[index] = if (endIsKnown[index]) {
            silencesMs[index] >= 2 * usualSilenceMs
        } else {
            usualDistanceMs != null &&
                distanceMs(index) - usualDistanceMs >= maxOf(MIN_PAUSE_MS, usualDistanceMs)
        }
    }
    return hasGap
}

/** The median, or null when there is too little to compare. */
private fun usual(valuesMs: List<Long>): Long? =
    if (valuesMs.size < MIN_COMPARED_LINES) null else valuesMs.sorted()[(valuesMs.size - 1) / 2]

private fun SyncedLine.lastWordStartMs(showBackgroundVocals: Boolean): Long {
    var lastMs = time
    words?.forEach { lastMs = maxOf(lastMs, it.time) }
    if (showBackgroundVocals) background?.words?.forEach { lastMs = maxOf(lastMs, it.time) }
    return lastMs.toLong()
}

internal fun SyncedLine.lastWordEndMs(showBackgroundVocals: Boolean): Long {
    var lastMs = time
    words?.forEach { lastMs = maxOf(lastMs, it.endTime ?: it.time) }
    if (showBackgroundVocals) background?.words?.forEach { lastMs = maxOf(lastMs, it.endTime ?: it.time) }
    return lastMs.toLong()
}
