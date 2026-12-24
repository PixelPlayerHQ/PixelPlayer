package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SeekbarInputTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var progress by mutableFloatStateOf(0.5f)
    private val commits = mutableListOf<Float>()
    private var cancels = 0
    private lateinit var inputModeManager: InputModeManager

    @Test
    fun liftingTheFingerSeeksThere() {
        setBar()

        composeRule.onNodeWithContentDescription(LABEL).performTouchInput {
            down(center)
            moveTo(centerRight)
            up()
        }

        composeRule.runOnIdle {
            assertThat(commits.single()).isWithin(0.02f).of(1f)
            assertThat(cancels).isEqualTo(0)
        }
    }

    /** A back gesture from the screen's edge takes the touch over like this. */
    @Test
    fun aTouchTheSystemTakesOverDoesNotSeek() {
        setBar()

        composeRule.onNodeWithContentDescription(LABEL).performTouchInput {
            down(centerLeft)
            cancel()
        }

        composeRule.runOnIdle {
            assertThat(commits).isEmpty()
            assertThat(cancels).isEqualTo(1)
        }
    }

    @Test
    fun aHeldArrowKeySeeksOnceWhenItIsLetGo() {
        setBar()
        composeRule.runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }
        val bar = composeRule.onNodeWithContentDescription(LABEL)
        bar.requestFocus()

        bar.performKeyInput {
            keyDown(Key.DirectionRight)
            advanceEventTime(800L)
        }
        composeRule.runOnIdle {
            assertThat(progress).isGreaterThan(0.53f)
            assertThat(commits).isEmpty()
        }

        bar.performKeyInput { keyUp(Key.DirectionRight) }
        composeRule.runOnIdle { assertThat(commits).containsExactly(progress) }
    }

    private fun setBar() {
        composeRule.setContent {
            inputModeManager = LocalInputModeManager.current
            Box(
                Modifier
                    .size(width = 200.dp, height = 24.dp)
                    .seekbarInput(
                        value = { progress },
                        enabled = true,
                        edgePaddingPx = 0f,
                        semanticsLabel = LABEL,
                        focusColor = Color.Black,
                        onValueChange = { progress = it },
                        onValueCommit = { commits += it },
                        onValueCancel = { cancels++ },
                        onInteractionChange = {}
                    )
            )
        }
    }

    private companion object {
        const val LABEL = "Playback position"
    }
}
