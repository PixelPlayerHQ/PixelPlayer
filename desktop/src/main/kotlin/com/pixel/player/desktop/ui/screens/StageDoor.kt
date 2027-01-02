package com.pixel.player.desktop.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The way from the footer to the full window player and back. The record side grows out of the cover
 * in the footer, and the picture in it does the same, while the library goes dark below and what
 * belongs to the player comes up. Every part goes from 0 at the footer to 1, where it stays.
 */
@Stable
class StageDoor(isOpen: Boolean) {
    private val rest = if (isOpen) 1f else 0f

    /** The edges of the record side. */
    val room = AnimatedFloat(rest)

    /** The place of the picture in it. */
    val art = AnimatedFloat(rest)

    /** How much the library is gone. */
    val dark = AnimatedFloat(rest)

    /** The reading side without what is on it. */
    val pane = AnimatedFloat(rest)

    /** Title, buttons, lyrics or queue: their opacity, and how far they are up. */
    val words = AnimatedFloat(rest)
    val rise = AnimatedFloat(rest)
    val header = AnimatedFloat(rest)

    /** The blend below a square picture, and the cookie behind a round one. */
    val melt = AnimatedFloat(rest)
    val cookie = AnimatedFloat(rest)

    /** All of the player at once, where nothing may grow or there is no cover to grow from. It comes out of the dark. */
    val whole = AnimatedFloat(1f)
    private val parts = listOf(room, art, pane, words, rise, header, melt, cookie)
    private val isPlain get() = Motion.isReduced || from == null

    /** Both screens are there. */
    var isMoving: Boolean by mutableStateOf(false)
        private set

    /** Until it is at the end, a screen that goes stays there. */
    var hasLibrary: Boolean by mutableStateOf(!isOpen)
        private set
    var hasPlayer: Boolean by mutableStateOf(isOpen)
        private set

    /** For the frame in which a person wants the other one. */
    fun prepare(isOpening: Boolean) {
        if (!isOpening) {
            hasLibrary = true
        } else if (!hasPlayer) {
            if (isPlain) {
                parts.forEach { it.snapTo(1f) }
                whole.snapTo(0f)
            }
            hasPlayer = true
        }
    }

    /** The cover in the footer in the window, or null when there is none to start from. */
    var from: Rect? by mutableStateOf(null)
    private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }

    suspend fun move(isOpening: Boolean) {
        val goal = if (isOpening) 1f else 0f
        prepare(isOpening)
        isMoving = true
        try {
            if (isPlain) {
                val half = Motion.fade(if (Motion.isReduced) 42 else 70)
                if (isOpening) {
                    dark.animateTo(1f, half)
                    whole.animateTo(1f, half)
                } else {
                    whole.animateTo(0f, half)
                    dark.animateTo(0f, half)
                }
            } else coroutineScope {
                whole.snapTo(1f)
                if (isOpening) {
                    launch { room.animateTo(1f, Motion.move(290)) }
                    launch { art.animateTo(1f, Motion.move(265)) }
                    launch { dark.animateTo(1f, Motion.fade(100)) }
                    launch { pane.animateTo(1f, Motion.fade(175, after = 50)) }
                    launch { words.animateTo(1f, Motion.fade(155, after = 100)) }
                    launch { rise.animateTo(1f, Motion.enter(155, after = 100)) }
                    launch { header.animateTo(1f, Motion.fade(100, after = 95)) }
                    launch { melt.animateTo(1f, Motion.fade(155, after = 75)) }
                    launch { cookie.animateTo(1f, Motion.fade(130, after = 105)) }
                } else {
                    launch { room.animateTo(0f, Motion.move(235)) }
                    launch { art.animateTo(0f, Motion.move(235)) }
                    launch { dark.animateTo(0f, Motion.fade(145, after = 60)) }
                    for (part in listOf(pane, rise, melt, cookie)) launch { part.animateTo(0f, Motion.fade(120)) }
                    // Before the library comes up below them.
                    for (part in listOf(words, header)) launch { part.animateTo(0f, Motion.fade(60)) }
                }
            }
            parts.forEach { it.snapTo(goal) }
            dark.snapTo(goal)
            hasLibrary = !isOpening
            hasPlayer = isOpening
        } finally {
            isMoving = false
        }
    }

    /** Where the record side is now, in pixels of an element of [size] with its left [corner] there in the window. */
    fun clip(size: Size, corner: Offset, radius: Float): Path {
        val end = Rect(Offset.Zero, size)
        val edges = lerp(from?.translate(-corner) ?: end, end, room.value)
        path.rewind()
        path.addRoundRect(RoundRect(edges, CornerRadius(lerp(radius, 0f, room.value))))
        return path
    }
}
