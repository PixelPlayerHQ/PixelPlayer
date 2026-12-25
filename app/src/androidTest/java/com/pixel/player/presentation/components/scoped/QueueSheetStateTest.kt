package com.pixel.player.presentation.components.scoped

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueSheetStateTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var sheet: QueueSheetState
    private var containerHeightPx by mutableFloatStateOf(2_000f)
    private var isTwoPane by mutableStateOf(false)

    private fun showClosedQueue() {
        composeRule.setContent {
            val state = rememberQueueSheetState(
                scope = rememberCoroutineScope(),
                containerHeightPx = containerHeightPx,
                density = LocalDensity.current,
                showPlayerContentArea = true,
                currentSheetContentState = PlayerSheetState.EXPANDED,
                isTwoPane = isTwoPane
            )
            sheet = state
            QueueSheetRuntimeEffects(
                queueSheetController = state.queueSheetController,
                queueSheetOffset = state.queueSheetOffset,
                queueHiddenOffsetPx = state.queueHiddenOffsetPx,
                showQueueSheet = state.showQueueSheet,
                allowQueueSheetInteraction = state.allowQueueSheetInteraction,
                onTopEdgeReached = {}
            )
        }
    }

    private fun showOpenQueue() {
        showClosedQueue()
        composeRule.runOnIdle { sheet.queueSheetController.animate(true) }
        composeRule.runOnIdle { assertThat(sheet.queueSheetOffset.value).isEqualTo(0f) }
    }

    @Test
    fun anOpenQueueStaysOpenWhenTheWindowIsResized() {
        showOpenQueue()

        composeRule.runOnIdle { containerHeightPx = 900f }

        composeRule.runOnIdle {
            assertThat(sheet.showQueueSheet).isTrue()
            assertThat(sheet.queueSheetOffset.value).isEqualTo(0f)
        }
    }

    @Test
    fun aSecondPaneHidesTheOpenQueueSheet() {
        showOpenQueue()

        composeRule.runOnIdle { isTwoPane = true }

        composeRule.runOnIdle {
            assertThat(sheet.showQueueSheet).isFalse()
            assertThat(sheet.queueSheetOffset.value).isEqualTo(containerHeightPx)
            sheet.queueSheetController.animate(true)
        }
        composeRule.runOnIdle { assertThat(sheet.showQueueSheet).isFalse() }
    }

    @Test
    fun aQueueThatWasOpeningWhenTheWindowGotTwoPanesStaysClosed() {
        showClosedQueue()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { sheet.queueSheetController.animate(true) }
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.runOnUiThread {
            assertThat(sheet.showQueueSheet).isTrue()
            containerHeightPx = 900f
            isTwoPane = true
        }
        composeRule.mainClock.autoAdvance = true

        composeRule.runOnIdle { isTwoPane = false }

        composeRule.runOnIdle {
            assertThat(sheet.showQueueSheet).isFalse()
            assertThat(sheet.queueSheetOffset.value).isEqualTo(900f)
        }
    }

    @Test
    fun theHiddenQueueWaitsForThePlayerToRestAndStaysUntilItIsClosed() {
        val expansion = Animatable(0f)
        var canOpenQueue by mutableStateOf(false)
        var keepsQueue = false
        lateinit var scope: CoroutineScope
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            scope = rememberCoroutineScope()
            keepsQueue = rememberKeepQueueSheetWarm(canOpenQueue, isDragging = false, expansion)
        }
        fun animatePlayerTo(target: Float) {
            composeRule.runOnUiThread {
                canOpenQueue = target == 1f
                scope.launch { expansion.animateTo(target, tween(durationMillis = 300)) }
            }
            composeRule.mainClock.advanceTimeBy(150)
        }

        animatePlayerTo(1f)
        composeRule.runOnUiThread { assertThat(keepsQueue).isFalse() }
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.runOnUiThread { assertThat(keepsQueue).isTrue() }

        animatePlayerTo(0f)
        composeRule.runOnUiThread { assertThat(keepsQueue).isTrue() }
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.runOnUiThread { assertThat(keepsQueue).isFalse() }
    }

    @Test
    fun anOpenQueueGetsBackBeforeAScreenComposedAfterThePlayer() {
        val events = mutableListOf<String>()
        var isQueueOpen by mutableStateOf(false)
        composeRule.setContent {
            QueuePredictiveBackHandler(
                enabled = isQueueOpen,
                progress = remember { Animatable(0f) },
                animationDurationMs = 100,
                scope = rememberCoroutineScope()
            ) {
                events += "close queue"
                isQueueOpen = false
            }
            BackHandler { events += "leave screen" }
        }
        val dispatcher = composeRule.activity.onBackPressedDispatcher

        composeRule.runOnIdle { isQueueOpen = true }
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.runOnIdle { dispatcher.onBackPressed() }

        composeRule.runOnIdle {
            assertThat(events).containsExactly("close queue", "leave screen").inOrder()
        }
    }
}
