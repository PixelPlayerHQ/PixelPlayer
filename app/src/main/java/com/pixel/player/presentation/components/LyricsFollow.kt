package com.pixel.player.presentation.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/** How long lyrics stay where the user scrolled them before they go back to the sung line. */
internal const val USER_SCROLL_HOLD_MS = 4_000L

/** A fling begins a moment after its drag has ended, so a scroll is only over once none followed. */
internal const val SCROLL_SETTLE_MS = 100L

/** A seek smaller than this is not told apart from playback. */
internal const val MIN_NOTICED_SEEK_MS = 250L

/** The longest time between two reports of the playback position. */
private const val POSITION_REPORT_INTERVAL_MS = 1_000L

private const val IN_PLACE_TOLERANCE_PX = 2

/**
 * Whether the synced lyrics follow the sung line or stay where the user scrolled them, and which
 * line the list has brought to its place.
 */
@Stable
internal class LyricsFollow {
    /** The user scrolled away, so the list must not move by itself. */
    var isHeld by mutableStateOf(false)
        private set

    /** The list is scrolling by itself, not under the user's finger. */
    var isBringingLineIn by mutableStateOf(false)
        private set

    /** The line that is in its place, and has to stay there when lines change size; or [NO_LINE]. */
    var restingLine by mutableIntStateOf(NO_LINE)
        private set

    private var latestScroll = 0

    fun resume() {
        isHeld = false
    }

    /** Runs [scroll], which has to end with [line] in its place. */
    suspend fun bringIn(line: Int, scroll: suspend () -> Unit) {
        val thisScroll = ++latestScroll
        restingLine = NO_LINE
        isBringingLineIn = true
        try {
            scroll()
            if (thisScroll == latestScroll) restingLine = line
        } finally {
            // A replaced scroll can end after its successor has begun.
            if (thisScroll == latestScroll) isBringingLineIn = false
        }
    }

    /**
     * Holds the list from the moment the user scrolls it until the sung line is in its place
     * again, or until [USER_SCROLL_HOLD_MS] have passed. While paused there is nothing to catch up
     * with, so the time only counts during playback.
     */
    suspend fun holdOnUserScroll(
        userScrolling: Flow<Boolean>,
        sungLineInPlace: Flow<Boolean>,
        playing: Flow<Boolean>
    ) {
        combine(userScrolling, sungLineInPlace, playing, ::Triple)
            .collectLatest { (isScrolling, isInPlace, isPlaying) ->
                when {
                    isScrolling -> {
                        isHeld = true
                        restingLine = NO_LINE
                    }

                    !isHeld -> Unit

                    isInPlace -> {
                        delay(SCROLL_SETTLE_MS)
                        resume()
                    }

                    isPlaying -> {
                        delay(USER_SCROLL_HOLD_MS)
                        resume()
                    }
                }
            }
    }

    /**
     * Ends the hold when [positionsMs] jump: the user went to another part of the song, by tapping
     * a line or from outside the lyrics. [speed] is how fast the position moves, 0 while paused.
     */
    suspend fun resumeOnSeek(positionsMs: Flow<Long>, speed: Float, nowMs: () -> Long) {
        var previousMs: Long? = null
        // The first position can be as old as the last report.
        var previousAtMs = nowMs() - POSITION_REPORT_INTERVAL_MS
        positionsMs.collect { positionMs ->
            previousMs?.let { fromMs ->
                val atMs = nowMs()
                val stepMs = positionMs - fromMs
                val playedMs = ((atMs - previousAtMs) * speed).toLong()
                previousAtMs = atMs
                // Playback that stalls falls behind the clock, which is no seek.
                if (stepMs <= -MIN_NOTICED_SEEK_MS || stepMs >= playedMs + MIN_NOTICED_SEEK_MS) resume()
            }
            previousMs = positionMs
        }
    }

    companion object {
        const val NO_LINE = -1
    }
}

/**
 * Whether a line [distancePx] from its place counts as being there: it is close enough, or the
 * list cannot scroll any further towards it. Null stands for a line that is not on screen.
 */
internal fun isLineInPlace(distancePx: Int?, canScrollBackward: Boolean, canScrollForward: Boolean): Boolean =
    when {
        distancePx == null -> false
        abs(distancePx) <= IN_PLACE_TOLERANCE_PX -> true
        distancePx > 0 -> !canScrollForward
        else -> !canScrollBackward
    }
