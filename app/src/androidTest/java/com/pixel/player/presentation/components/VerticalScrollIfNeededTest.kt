package com.pixel.player.presentation.components

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VerticalScrollIfNeededTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val scroll = ScrollState(0)
    private var parentDrag = 0f

    @Test
    fun contentThatFitsLeavesTheDragToItsParent() {
        swipeUpOverContent(height = 100.dp)

        assertThat(parentDrag).isLessThan(0f)
        assertThat(scroll.isOverflowing).isFalse()
    }

    @Test
    fun contentThatDoesNotFitScrolls() {
        swipeUpOverContent(height = 600.dp)

        assertThat(scroll.value).isGreaterThan(0)
        assertThat(parentDrag).isEqualTo(0f)
    }

    private fun swipeUpOverContent(height: Dp) {
        composeRule.setContent {
            Box(
                Modifier
                    .size(200.dp)
                    .pointerInput(Unit) { detectVerticalDragGestures { _, amount -> parentDrag += amount } }
            ) {
                Column(Modifier.testTag("content").fillMaxSize().verticalScrollIfNeeded(scroll)) {
                    Box(Modifier.fillMaxWidth().height(height))
                }
            }
        }
        composeRule.onNodeWithTag("content").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
    }
}
