package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.tween
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import kotlin.math.abs
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The enhanced lyrics view must stay on the sung line and never shift lines around it. */
@RunWith(AndroidJUnit4::class)
class SyncedLyricsListTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val position = MutableStateFlow(0L)
    private val listState = LazyListState()
    private var playbackMs = 0L

    @Test
    fun staysOnTheSungLineWhileLinesFollowQuickly() {
        // Shorter than the scroll takes to settle, so every line replaces a scroll still running.
        val lineGapMs = 500
        val lines = List(16) { index -> timedLine(startMs = index * lineGapMs, gapMs = lineGapMs) }
        setLyrics(lines.toImmutableList())
        play(untilMs = lineGapMs * 3L)

        for (index in 3..11) {
            // Just before the next line starts, this one must have all but arrived.
            play(untilMs = (index + 1L) * lineGapMs - 20L)
            assertWithMessage("distance of line $index from its resting place")
                .that(abs(distanceFromAnchor(index)))
                .isAtMost(ARRIVAL_TOLERANCE_PX)
            play(untilMs = (index + 1L) * lineGapMs)
        }
    }

    @Test
    fun aLineArrivesPromptlyEvenWhenTheNextOneIsFarAway() {
        val lines = List(8) { index -> timedLine(startMs = index * 2_000, gapMs = 2_000) }
        setLyrics(lines.toImmutableList())
        play(untilMs = 8_000L)

        play(untilMs = 8_600L)
        assertWithMessage("distance of the sung line from its resting place")
            .that(abs(distanceFromAnchor(4)))
            .isAtMost(ARRIVAL_TOLERANCE_PX)
    }

    @Test
    fun anInstrumentalBreakDoesNotMoveTheLinesAroundIt() {
        val lines = listOf(
            timedLine(0, 1_000),
            timedLine(1_000, 1_000),
            SyncedLine(time = 2_000, line = ""),
            timedLine(4_000, 1_000),
            timedLine(5_000, 1_000),
            timedLine(6_000, 1_000)
        )
        setLyrics(lines.toImmutableList())
        play(untilMs = 1_500)
        val before = gapBetween(1, 3)

        play(untilMs = 3_000)
        assertWithMessage("gap during the break").that(gapBetween(1, 3)).isEqualTo(before)
        play(untilMs = 5_000)
        assertWithMessage("gap after the break").that(gapBetween(1, 3)).isEqualTo(before)
    }

    @Test
    fun theListStaysWhereTheUserScrolledItUntilTheHoldEnds() {
        val lines = List(60) { index -> timedLine(startMs = index * 1_000, gapMs = 1_000) }
        setLyrics(lines.toImmutableList())
        play(untilMs = 5_500)

        composeRule.onNodeWithTag(LIST_TAG).performTouchInput { swipeUp(durationMillis = 200) }
        // The hold counts from the end of the fling.
        play(untilMs = 7_500)
        val scrolledTo = listState.firstVisibleItemIndex
        assertWithMessage("first line after the swipe").that(scrolledTo).isGreaterThan(7)

        play(untilMs = 7_500 + USER_SCROLL_HOLD_MS / 2)
        assertWithMessage("first line during the hold").that(listState.firstVisibleItemIndex).isEqualTo(scrolledTo)

        play(untilMs = 7_500 + USER_SCROLL_HOLD_MS + 900)
        val sungLine = (playbackMs / 1_000).toInt()
        assertWithMessage("distance of the sung line from its resting place")
            .that(abs(distanceFromAnchor(sungLine)))
            .isAtMost(ARRIVAL_TOLERANCE_PX)
    }

    @Test
    fun arabicWordsRunFromRightToLeftInALeftToRightInterface() {
        val words = listOf("مرحبا", "يا", "صديقي").mapIndexed { index, word ->
            SyncedWord(time = index * 500, word = word)
        }
        setLyrics(listOf(SyncedLine(time = 0, line = words.joinToString(" ") { it.word }, words = words)).toImmutableList())

        val lefts = words.map { word ->
            composeRule.onNodeWithText(word.word, useUnmergedTree = true).getBoundsInRoot().left.value
        }

        assertWithMessage("left edges of the words in reading order").that(lefts).isInStrictOrder(Comparator.reverseOrder<Float>())
    }

    @Test
    fun aLineWithoutWordTimingsStartsOnTimeBetweenReports() {
        val reported = mutableLongStateOf(900L)
        lateinit var shown: State<Long>
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            shown = rememberLyricsPosition(
                sampledPosition = reported,
                lines = listOf(SyncedLine(0, "a"), SyncedLine(1_000, "b"), SyncedLine(5_000, "c")),
                syncOffsetMs = 0,
                isPlaying = true,
                playbackSpeed = 1f,
                positionOverrideMs = null,
                everyFrame = false
            )
        }

        composeRule.mainClock.advanceTimeBy(80)
        assertWithMessage("before the line starts").that(shown.value).isLessThan(1_000L)
        composeRule.mainClock.advanceTimeBy(60)
        assertWithMessage("once the line has started").that(shown.value).isEqualTo(1_000L)

        // Reports jitter: one from just before the start must not switch the line back off.
        composeRule.runOnUiThread { reported.longValue = 980L }
        composeRule.mainClock.advanceTimeBy(32)
        assertWithMessage("after a late report").that(shown.value).isEqualTo(1_000L)

        composeRule.runOnUiThread { reported.longValue = 200L }
        composeRule.mainClock.advanceTimeBy(32)
        assertWithMessage("after seeking back").that(shown.value).isEqualTo(200L)
    }

    private fun timedLine(startMs: Int, gapMs: Int): SyncedLine {
        val words = List(4) { index ->
            SyncedWord(time = startMs + index * gapMs / 4, word = "word$index")
        }
        return SyncedLine(time = startMs, line = words.joinToString(" ") { it.word }, words = words)
    }

    private fun setLyrics(lines: ImmutableList<SyncedLine>) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(Modifier.size(width = 340.dp, height = 560.dp)) {
                SyncedLyricsList(
                    lines = lines,
                    listState = listState,
                    playbackPositionFlow = position,
                    isPlaying = true,
                    playbackSpeed = 1f,
                    lyricsSyncOffset = 0,
                    accentColor = Color.White,
                    textStyle = TextStyle(fontSize = 24.sp, lineHeight = 30.sp),
                    onLineClick = {},
                    highlightOffsetDp = HIGHLIGHT_OFFSET,
                    autoscrollAnimationSpec = tween(350),
                    useAnimatedLyrics = true,
                    modifier = Modifier.fillMaxSize().testTag(LIST_TAG),
                    contentPadding = PaddingValues(top = 130.dp, bottom = 100.dp)
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    /** Plays in frames, reporting the position as seldom as the player does. */
    private fun play(untilMs: Long) {
        while (playbackMs < untilMs) {
            playbackMs += FRAME_MS
            if (playbackMs / REPORT_MS != (playbackMs - FRAME_MS) / REPORT_MS) {
                position.value = playbackMs
            }
            composeRule.mainClock.advanceTimeBy(FRAME_MS)
            composeRule.waitForIdle()
        }
    }

    private fun distanceFromAnchor(index: Int): Float {
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.first { it.index == index }
        // Lines rest inside the content padding, where item offsets start at 0.
        val restingHeight = info.viewportEndOffset - info.afterContentPadding
        val offsetPx = HIGHLIGHT_OFFSET.value * composeRule.density.density
        return (item.offset - highlightSnapOffsetPx(restingHeight, item.size, offsetPx)).toFloat()
    }

    private fun gapBetween(first: Int, second: Int): Int {
        val items = listState.layoutInfo.visibleItemsInfo
        return items.first { it.index == second }.offset - items.first { it.index == first }.offset
    }

    private companion object {
        val HIGHLIGHT_OFFSET = 32.dp
        const val FRAME_MS = 16L
        const val REPORT_MS = 250L
        const val ARRIVAL_TOLERANCE_PX = 12f
        const val LIST_TAG = "lyrics"
    }
}
