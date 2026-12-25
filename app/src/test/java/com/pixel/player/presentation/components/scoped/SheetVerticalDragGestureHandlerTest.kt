package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Density
import com.google.common.truth.Truth.assertThat
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SheetVerticalDragGestureHandlerTest {

    private class Harness(private val testScope: TestScope, var state: PlayerSheetState) {
        val fraction = Animatable(if (state == PlayerSheetState.EXPANDED) 1f else 0f)
        val dismissOffset = Animatable(0f)
        var swipeToSkip = false
        var dismissals = 0
        val motion = SheetMotionController(
            expansionFraction = fraction,
            collapsedYProvider = { COLLAPSED_Y },
            defaultAnimationSpec = tween(durationMillis = 255)
        )
        val handler = SheetVerticalDragGestureHandler(
            scope = testScope.frameScope(),
            densityProvider = { Density(1f) },
            sheetMotionController = motion,
            miniHeightPxProvider = { 64f },
            currentSheetStateProvider = { state },
            onDraggingChange = {},
            onDraggingPlayerAreaChange = {},
            onExpandSheetState = { state = PlayerSheetState.EXPANDED },
            onCollapseSheetState = { state = PlayerSheetState.COLLAPSED },
            dismissOffsetY = dismissOffset,
            collapsedDismissEnabledProvider = { swipeToSkip },
            collapsedDismissTravelPxProvider = { 200f },
            onCollapsedDismissStarted = {},
            onCollapsedDismissCommitted = { dismissals++ }
        )
        private var time = 0L

        /** Moves the finger by [step] px in each of [frames] frames. */
        fun drag(frames: Int, step: Float) = repeat(frames) {
            time += FRAME_MS
            handler.onVerticalDrag(time, step)
            testScope.runCurrent()
        }

        /** The finger lies still long enough for its speed to be forgotten. */
        fun rest() = drag(frames = 10, step = 0f)
    }

    @Test
    fun `pulling the player down and pushing it back leaves it open`() = runFrameTest {
        val harness = Harness(this, PlayerSheetState.EXPANDED)
        harness.handler.onDragStart()
        harness.drag(frames = 10, step = 40f)
        harness.drag(frames = 9, step = -40f)
        harness.handler.onDragEnd()
        advanceUntilIdle()

        assertThat(harness.state).isEqualTo(PlayerSheetState.EXPANDED)
        assertThat(harness.fraction.value).isEqualTo(1f)
    }

    @Test
    fun `a slow drag that goes far enough closes the player`() = runFrameTest {
        val harness = Harness(this, PlayerSheetState.EXPANDED)
        harness.handler.onDragStart()
        harness.drag(frames = 10, step = 30f)
        harness.rest()
        harness.handler.onDragEnd()
        advanceUntilIdle()

        assertThat(harness.state).isEqualTo(PlayerSheetState.COLLAPSED)
        assertThat(harness.fraction.value).isEqualTo(0f)
    }

    @Test
    fun `a drag the system takes away does not close the player`() = runFrameTest {
        val harness = Harness(this, PlayerSheetState.EXPANDED)
        harness.handler.onDragStart()
        harness.drag(frames = 10, step = 40f)
        harness.handler.onDragCancel()
        advanceUntilIdle()

        assertThat(harness.state).isEqualTo(PlayerSheetState.EXPANDED)
        assertThat(harness.fraction.value).isEqualTo(1f)
    }

    @Test
    fun `touching a card that is on its way out does not stop the dismiss`() = runFrameTest {
        val harness = Harness(this, PlayerSheetState.COLLAPSED)
        harness.swipeToSkip = true
        harness.handler.onDragStart()
        harness.drag(frames = 6, step = 20f)
        harness.handler.onDragEnd()
        advanceFrames(3)
        assertThat(harness.dismissals).isEqualTo(0)

        harness.handler.onDragStart()
        harness.drag(frames = 3, step = -20f)
        harness.handler.onDragEnd()
        advanceUntilIdle()

        assertThat(harness.dismissals).isEqualTo(1)
        assertThat(harness.state).isEqualTo(PlayerSheetState.COLLAPSED)
        assertThat(harness.dismissOffset.value).isEqualTo(0f)
    }

    private companion object {
        const val COLLAPSED_Y = 1_000f
    }
}
