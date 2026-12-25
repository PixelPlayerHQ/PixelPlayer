package com.pixel.player.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SwipeToQueueBoxTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun restingTheGestureKeepsTheRowAndIgnoresSwipes() {
        var enabled by mutableStateOf(true)
        var rowsCreated = 0
        var swipes = 0
        composeRule.setContent {
            SwipeToQueueBox(onSwipe = { swipes++ }, enabled = enabled) { modifier ->
                remember { rowsCreated++ }
                Box(modifier.size(300.dp, 60.dp).testTag("row"))
            }
        }

        composeRule.onNodeWithTag("row").performTouchInput { swipeRight() }
        composeRule.runOnIdle {
            assertThat(swipes).isEqualTo(1)
            enabled = false
        }
        composeRule.onNodeWithTag("row").performTouchInput { swipeRight() }

        composeRule.runOnIdle {
            assertThat(swipes).isEqualTo(1)
            assertThat(rowsCreated).isEqualTo(1)
        }
    }
}
