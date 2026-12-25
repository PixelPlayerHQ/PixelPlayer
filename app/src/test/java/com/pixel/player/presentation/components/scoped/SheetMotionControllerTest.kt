package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SheetMotionControllerTest {

    private class Harness(initialFraction: Float = 0f) {
        val fraction = Animatable(initialFraction)
        var collapsedY = 1_000f
        val motion = SheetMotionController(
            expansionFraction = fraction,
            collapsedYProvider = { collapsedY },
            defaultAnimationSpec = tween(durationMillis = 255, easing = FastOutSlowInEasing)
        )
    }

    @Test
    fun `opening ends fully open when the collapsed stop moves on every frame`() = runFrameTest {
        val harness = Harness()
        val opening = launch { harness.motion.animateTo(expanded = true) }

        repeat(10) {
            advanceFrames(1)
            harness.collapsedY -= 12f
        }
        advanceUntilIdle()

        assertThat(opening.isCompleted).isTrue()
        assertThat(harness.fraction.value).isEqualTo(1f)
        assertThat(harness.motion.translationY).isEqualTo(0f)
    }

    private class BackGesture(testScope: TestScope, harness: Harness) {
        var isExpanded = true
        private val progress = Channel<Float>(Channel.UNLIMITED)
        private val job = testScope.launch {
            followBackGesture(
                progress = progress.consumeAsFlow(),
                sheetMotionController = harness.motion,
                settleScope = testScope.frameScope(),
                isExpanded = { isExpanded },
                onCommit = { isExpanded = false }
            )
        }

        fun moveTo(value: Float) {
            progress.trySend(value)
        }

        fun finish() {
            progress.close()
        }

        fun cancel() = job.cancel()
    }

    @Test
    fun `a new back gesture picks up the card where a cancelled one left it`() = runFrameTest {
        val harness = Harness(initialFraction = 1f)
        val first = BackGesture(this, harness)
        first.moveTo(0.4f)
        runCurrent()
        assertThat(harness.fraction.value).isWithin(0.001f).of(0.6f)
        first.cancel()
        advanceFrames(6)
        val onTheWayBack = harness.fraction.value
        assertThat(onTheWayBack).isGreaterThan(0.6f)
        assertThat(onTheWayBack).isLessThan(1f)

        val second = BackGesture(this, harness)
        second.moveTo(0f)
        runCurrent()
        assertThat(harness.fraction.value).isWithin(0.001f).of(onTheWayBack)
        // The first gesture's way back no longer moves the card.
        advanceFrames(20)
        assertThat(harness.fraction.value).isWithin(0.001f).of(onTheWayBack)

        second.moveTo(0.5f)
        second.finish()
        advanceUntilIdle()
        assertThat(second.isExpanded).isFalse()
        assertThat(harness.fraction.value).isEqualTo(0f)
    }

    @Test
    fun `back while the player opens closes it from where it is`() = runFrameTest {
        val harness = Harness()
        launch { harness.motion.animateTo(expanded = true) }
        advanceFrames(7)
        val whileOpening = harness.fraction.value

        val gesture = BackGesture(this, harness)
        gesture.finish()
        var highest = 0f
        repeat(40) {
            advanceFrames(1)
            highest = maxOf(highest, harness.fraction.value)
        }

        assertThat(highest).isLessThan(whileOpening + 0.15f)
        assertThat(harness.fraction.value).isEqualTo(0f)
    }
}
