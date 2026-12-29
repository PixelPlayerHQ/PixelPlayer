package com.pixel.player.presentation.components.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.preferences.dataStore
import com.pixel.player.presentation.components.LINE_FOCUS_MS
import com.pixel.player.presentation.components.LineFocusEasing
import com.pixel.player.presentation.components.LyricLineRow
import com.pixel.player.presentation.components.LyricsDisplayPrefs
import com.pixel.player.presentation.components.MIN_PAUSE_MS
import com.pixel.player.presentation.components.SyncedLineInset
import com.pixel.player.presentation.components.UnreadLyricsDisplayPrefs
import com.pixel.player.presentation.components.WAITING_LYRIC_ALPHA
import com.pixel.player.presentation.components.defaultLyricsAlignment
import com.pixel.player.presentation.components.hasMultipleVoices
import com.pixel.player.presentation.components.isInstrumentalBreak
import com.pixel.player.presentation.components.lastWordEndMs
import com.pixel.player.presentation.components.lyricsBoxAlignment
import com.pixel.player.presentation.components.lyricsTextAlign
import com.pixel.player.presentation.components.rememberLyricsPosition
import com.pixel.player.presentation.components.resolveLineAlignment
import com.pixel.player.presentation.components.resolveLineEndTimesMs
import com.pixel.player.presentation.components.resolveLitLines
import com.pixel.player.presentation.components.resolvePauseGaps
import com.pixel.player.presentation.components.sanitizeLyricLineText
import com.pixel.player.presentation.components.syncedLineVerticalInset
import com.pixel.player.presentation.components.toLyricsDisplayPrefs
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.BubblesLine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Room left below two rows of lyrics. */
private val PlayerLyricsSpacing = 16.dp

/** Word-synced lines are a little wider than plain text. */
private const val ROW_FILL = 0.95f

/** How long the last line stays after its last word. */
private const val LAST_LINE_TAIL_MS = 3_000L

/** How long the last line stays without word timings. */
private const val UNTIMED_LAST_LINE_MS = 10_000L

private const val BUBBLES_SCALE = 0.9f

/** The empty space [BubblesLine] has on both sides. */
private val BubblesInset = 12.dp

/** Keeps the notes off the line below. */
private val BubblesLift = 5.dp

private val TouchAreaTop = 8.dp

/** The space above and below a line. */
private val LineSpacing = 2.dp

/**
 * Shows the current lyrics line instead of [songInfo], and the next one below it if it fits.
 * [songInfo] is back before the first line, after the last one and without synced lyrics.
 */
@Composable
internal fun PlayerLyricsLine(
    lyricsProvider: () -> Lyrics?,
    playbackPositionFlow: StateFlow<Long>,
    songPlaybackSpeedFlow: StateFlow<Float?>,
    lyricsSyncOffset: Int,
    isPlayingProvider: () -> Boolean,
    textColor: Color,
    onLineShownChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    songInfo: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lyricsPrefs by remember(context) {
        context.dataStore.data
            .map { it.toLyricsDisplayPrefs() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = UnreadLyricsDisplayPrefs)

    val lines = lyricsProvider()?.synced.orEmpty()
    if (!lyricsPrefs.showLyricsOnPlayer || lines.isEmpty()) {
        Box(modifier) { songInfo() }
        return
    }

    val songPlaybackSpeed by songPlaybackSpeedFlow.collectAsStateWithLifecycle()
    val position = rememberLyricsPosition(
        sampledPosition = playbackPositionFlow.collectAsStateWithLifecycle(),
        lines = lines,
        syncOffsetMs = lyricsSyncOffset,
        isPlaying = isPlayingProvider(),
        playbackSpeed = songPlaybackSpeed ?: lyricsPrefs.playbackSpeed,
        positionOverrideMs = null,
        everyFrame = remember(lines) { lines.any { !it.words.isNullOrEmpty() } }
    )
    val currentSyncOffset by rememberUpdatedState(lyricsSyncOffset)
    val positionProvider: () -> Long = remember(position) {
        { (position.value + currentSyncOffset).coerceAtLeast(0L) }
    }
    val showBackgroundVocals = lyricsPrefs.showLyricsBackgroundVocals
    val lineEndTimesMs = remember(lines, showBackgroundVocals) {
        resolveLineEndTimesMs(lines, includeBackground = showBackgroundVocals)
    }
    val pauseGaps = remember(lines, showBackgroundVocals) { resolvePauseGaps(lines, showBackgroundVocals) }
    var songInfoHeight by remember { mutableIntStateOf(0) }
    val shownLine by remember(lines, lineEndTimesMs, pauseGaps, positionProvider) {
        derivedStateOf {
            resolvePlayerLyricsLine(lines, lineEndTimesMs, pauseGaps, showBackgroundVocals, positionProvider())
        }
    }

    val isLineShown = shownLine != null
    val currentOnLineShownChange by rememberUpdatedState(onLineShownChange)
    DisposableEffect(isLineShown) {
        currentOnLineShownChange(isLineShown)
        onDispose { currentOnLineShownChange(false) }
    }
    val lyricsAlignment = lyricsPrefs.lyricsAlignment ?: defaultLyricsAlignment()
    val useDuetLayout = lyricsPrefs.lyricsDuetLayoutEnabled && remember(lines) { hasMultipleVoices(lines) }

    val lineStyle = MaterialTheme.typography.titleLarge.asPlayerLyrics()
    val textMeasurer = rememberTextMeasurer()
    // Large font sizes don't scale everything equally, so this has to be measured.
    val rowHeight = with(LocalDensity.current) { textMeasurer.measure("", lineStyle).size.height.toDp() }
    val pauseRowHeight = rowHeight + LineSpacing * 2
    var width by remember { mutableIntStateOf(0) }
    fun rowsOf(line: SyncedLine): Int {
        if (width == 0) return 1
        val rowWidth = Constraints(maxWidth = (width * ROW_FILL).toInt())
        return textMeasurer.measure(sanitizeLyricLineText(line.line), lineStyle, constraints = rowWidth).lineCount
    }

    Box(modifier) {
        AnimatedContent(
            targetState = shownLine,
            transitionSpec = {
                val from = initialState
                val to = targetState
                val direction = if (from == null || to == null || to.index >= from.index) 1 else -1
                (slideInVertically(tween(LINE_FOCUS_MS, easing = LineFocusEasing)) { direction * it / 3 } +
                    fadeIn(tween(LINE_FOCUS_MS)))
                    .togetherWith(
                        slideOutVertically(tween(LINE_FOCUS_MS, easing = LineFocusEasing)) { -direction * it / 3 } +
                            fadeOut(tween(LINE_FOCUS_MS / 3))
                    )
                    .using(SizeTransform(clip = false))
            },
            contentAlignment = Alignment.TopStart,
            label = "playerLyricsLine",
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { width = it.width }
                .height(with(LocalDensity.current) { maxOf(rowHeight * 2 + PlayerLyricsSpacing, songInfoHeight.toDp()) })
        ) { shown ->
            Box(Modifier.fillMaxHeight()) {
                if (shown == null) {
                    Box(
                        Modifier
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .onSizeChanged { songInfoHeight = it.height }
                    ) {
                        songInfo()
                    }
                } else {
                    CompositionLocalProvider(LocalContentColor provides textColor) {
                        ShownLine(
                            lines = lines,
                            shown = shown,
                            pauseRowHeight = pauseRowHeight,
                            rows = lines.getOrNull(shown.index)?.let(::rowsOf) ?: 1,
                            positionProvider = positionProvider,
                            isPlaying = isPlayingProvider(),
                            lyricsAlignment = lyricsAlignment,
                            useDuetLayout = useDuetLayout,
                            lyricsPrefs = lyricsPrefs,
                            onClick = onClick
                        )
                    }
                }
            }
        }
        // Makes both rows one button. TalkBack already gets the click from the line.
        if (isLineShown) {
            Box(
                Modifier
                    .matchParentSize()
                    .extendedTouchArea()
                    .clip(RoundedCornerShape(12.dp))
                    .clearAndSetSemantics {}
                    .clickable(onClick = onClick)
            )
        }
    }
}

@Composable
private fun ShownLine(
    lines: List<SyncedLine>,
    shown: PlayerLyricsLineState,
    pauseRowHeight: Dp,
    rows: Int,
    positionProvider: () -> Long,
    isPlaying: Boolean,
    lyricsAlignment: String,
    useDuetLayout: Boolean,
    lyricsPrefs: LyricsDisplayPrefs,
    onClick: () -> Unit
) {
    // The lyrics may already be those of the next song while the last line fades out.
    val line = lines.getOrNull(shown.index) ?: return
    val nextLine = lines.getOrNull(lines.nextTextIndex(shown.index))
    val nextLineAlignment = resolveLineAlignment(nextLine?.voice, lyricsAlignment, useDuetLayout)
    val showBackgroundVocals = lyricsPrefs.showLyricsBackgroundVocals && rows == 1
    Column(Modifier.fillMaxWidth()) {
        if (shown.isPause) {
            val bubblesOffset = when (nextLineAlignment) {
                "center" -> 0.dp
                "right" -> BubblesInset
                else -> -BubblesInset
            }
            Box(
                contentAlignment = lyricsBoxAlignment(nextLineAlignment),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pauseRowHeight)
            ) {
                BubblesLine(
                    isCurrent = true,
                    isPlaying = isPlaying,
                    color = LocalContentColor.current,
                    modifier = Modifier
                        .absoluteOffset(x = bubblesOffset, y = -BubblesLift)
                        .wrapContentHeight(unbounded = true)
                        .scale(BUBBLES_SCALE)
                )
            }
        } else {
            val typography = MaterialTheme.typography
            LyricLineRow(
                line = line,
                // Stays lit while it fades out.
                lineEndTimeMs = Int.MAX_VALUE.toLong(),
                positionProvider = positionProvider,
                distanceFromCurrent = 0,
                useAnimatedLyrics = lyricsPrefs.useAnimatedLyrics,
                animatedLyricsBlurEnabled = false,
                lyricsAlignment = resolveLineAlignment(line.voice, lyricsAlignment, useDuetLayout),
                showTranslation = false,
                showRomanization = false,
                showBackgroundVocals = showBackgroundVocals,
                wordHighlightStyle = lyricsPrefs.lyricsWordHighlightStyle,
                accentColor = LocalContentColor.current,
                style = (if (rows <= 2) typography.titleLarge else typography.titleMedium).asPlayerLyrics(),
                modifier = Modifier.withoutLineRowInsets(lyricsPrefs.useAnimatedLyrics),
                onClick = onClick
            )
        }
        val hasBackgroundVocals = !shown.isPause && showBackgroundVocals && line.background != null
        val needsSmallerText = !shown.isPause && rows > 2
        if (nextLine != null && !hasBackgroundVocals && !needsSmallerText) {
            Text(
                text = remember(nextLine) { sanitizeLyricLineText(nextLine.line) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = LocalContentColor.current.copy(alpha = WAITING_LYRIC_ALPHA),
                textAlign = lyricsTextAlign(nextLineAlignment),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().hiddenWithoutRoom()
            )
        }
    }
}

@Composable
private fun TextStyle.asPlayerLyrics(): TextStyle = copy(fontFamily = RoundedSans, fontWeight = FontWeight.Bold)

private fun List<SyncedLine>.nextTextIndex(index: Int): Int =
    (index + 1..lastIndex).firstOrNull { this[it].line.isNotBlank() } ?: -1

/** Hides the next line when it doesn't fit. */
private fun Modifier.hiddenWithoutRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    if (placeable.height > constraints.maxHeight) {
        layout(0, 0) {}
    } else {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

private fun Modifier.extendedTouchArea(): Modifier = layout { measurable, constraints ->
    val horizontal = SyncedLineInset.roundToPx()
    val top = TouchAreaTop.roundToPx()
    val placeable = measurable.measure(
        Constraints.fixed(constraints.maxWidth + 2 * horizontal, constraints.maxHeight + top)
    )
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-horizontal, -top) }
}

/** Removes the padding of [LyricLineRow], so the text lines up with the song title. */
private fun Modifier.withoutLineRowInsets(useAnimatedLyrics: Boolean): Modifier = layout { measurable, constraints ->
    val horizontal = SyncedLineInset.roundToPx()
    val vertical = (syncedLineVerticalInset(useAnimatedLyrics) - LineSpacing).roundToPx()
    val width = constraints.maxWidth + 2 * horizontal
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
    )
    layout(constraints.maxWidth, (placeable.height - 2 * vertical).coerceAtLeast(0)) {
        placeable.place(-horizontal, -vertical)
    }
}

internal data class PlayerLyricsLineState(val index: Int, val isPause: Boolean)

/** The line to show at [position], or null for the song info. Short silences keep the last line. */
internal fun resolvePlayerLyricsLine(
    lines: List<SyncedLine>,
    lineEndTimesMs: LongArray,
    pauseGaps: BooleanArray,
    showBackgroundVocals: Boolean,
    position: Long
): PlayerLyricsLineState? {
    fun isSung(index: Int) = !lines[index].isInstrumentalBreak(showBackgroundVocals)

    val lit = resolveLitLines(lines, lineEndTimesMs, position)
    var index = lit.last
    // Of lines that start together the first one is shown, with the next one below it.
    while (index > lit.first && lines[index - 1].time == lines[index].time && isSung(index - 1)) index--
    val line = lines.getOrNull(index) ?: return null
    val lastSung = lines.indices.lastOrNull(::isSung) ?: return null
    if (!isSung(index)) {
        val previous = (index downTo 0).firstOrNull(::isSung)
        if (previous == null || index > lastSung) return null
        val isPause = lineEndTimesMs[index] - line.time >= MIN_PAUSE_MS
        return if (isPause) PlayerLyricsLineState(index, isPause = true) else PlayerLyricsLineState(previous, false)
    }
    // Without word timings nothing tells when a line ends.
    if (line.words.isNullOrEmpty()) {
        val isOver = lit.last == lastSung && position - line.time >= UNTIMED_LAST_LINE_MS
        return if (isOver) null else PlayerLyricsLineState(index, isPause = false)
    }
    val silenceMs = position - (index..lit.last).maxOf { lines[it].lastWordEndMs(showBackgroundVocals) }
    if (lit.last == lastSung && silenceMs >= LAST_LINE_TAIL_MS) return null
    val isPause = pauseGaps[lit.last] && silenceMs >= 0
    return PlayerLyricsLineState(if (isPause) lit.last else index, isPause)
}
