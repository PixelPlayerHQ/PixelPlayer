package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MiniPlayerSwipeHandlersTest {

    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }

    private class SkipHarness(private val testScope: TestScope, haptics: HapticFeedback) {
        val offset = Animatable(0f)
        val alpha = Animatable(1f)
        var skips = 0
        private var time = 0L
        val handler = MiniPlayerSkipGestureHandler(
            scope = testScope.frameScope(),
            hapticFeedback = haptics,
            translationXAnimatable = offset,
            contentAlphaAnimatable = alpha,
            cardWidthPxProvider = { 1_000f },
            onSkipToNext = { skips++ },
            onSkipToPrevious = {}
        )

        fun swipeLeft() {
            handler.onDragStart()
            repeat(5) {
                time += FRAME_MS
                handler.onHorizontalDrag(time, -60f)
                testScope.advanceFrames(1)
            }
            handler.onDragEnd()
        }
    }

    @Test
    fun `every one of several quick swipes changes the song`() = runFrameTest {
        val harness = SkipHarness(this, haptics)

        repeat(3) {
            harness.swipeLeft()
            // The outgoing card is gone and the next one is still sliding in.
            advanceFrames(12)
        }
        advanceUntilIdle()

        assertThat(harness.skips).isEqualTo(3)
        assertThat(harness.offset.value).isEqualTo(0f)
        assertThat(harness.alpha.value).isEqualTo(1f)
    }

    @Test
    fun `an incoming card that is only touched ends up opaque and centred`() = runFrameTest {
        val harness = SkipHarness(this, haptics)
        harness.swipeLeft()
        advanceFrames(12)
        assertThat(harness.alpha.value).isLessThan(1f)

        harness.handler.onDragStart()
        harness.handler.onHorizontalDrag(10_000L, 3f)
        runCurrent()
        harness.handler.onDragEnd()
        advanceUntilIdle()

        assertThat(harness.skips).isEqualTo(1)
        assertThat(harness.offset.value).isEqualTo(0f)
        assertThat(harness.alpha.value).isEqualTo(1f)
    }

    @Test
    fun `touching a card that is swiped away does not stop the dismiss`() = runFrameTest {
        val offset = Animatable(0f)
        var dismissals = 0
        val handler = MiniPlayerDismissGestureHandler(
            scope = frameScope(),
            density = Density(1f),
            hapticFeedback = haptics,
            offsetAnimatable = offset,
            screenWidthPx = 1_000f,
            cardWidthPxProvider = { 900f },
            layoutDirection = LayoutDirection.Ltr,
            onDismissPlaylistAndShowUndo = { dismissals++ },
            onPrevious = {},
            onNext = {}
        )
        handler.onDragStart()
        repeat(10) {
            handler.onHorizontalDrag(50f)
            advanceFrames(1)
        }
        handler.onDragEnd(velocityX = 0f)
        advanceFrames(3)
        assertThat(dismissals).isEqualTo(0)

        handler.onDragStart()
        handler.onHorizontalDrag(-30f)
        handler.onDragEnd(velocityX = 0f)
        advanceUntilIdle()

        assertThat(dismissals).isEqualTo(1)
        assertThat(offset.value).isEqualTo(0f)
    }
}
