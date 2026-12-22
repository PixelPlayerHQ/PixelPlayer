package com.pixel.player.presentation.components.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.preferences.PlayerToolbarButton
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every player button must stay reachable, in the row or in the menu. */
@RunWith(AndroidJUnit4::class)
class PlayerControlsToolbarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val menuLabel = ApplicationProvider.getApplicationContext<android.content.Context>()
        .getString(R.string.presentation_batch_b_more_options)
    private val clicked = mutableListOf<PlayerToolbarButton>()
    private var active by mutableStateOf<PlayerToolbarButton?>(null)

    @Test
    fun hiddenButtonsWorkFromTheMenu() {
        showToolbar(PlayerToolbarButton.DEFAULT, width = 380.dp)

        PlayerToolbarButton.DEFAULT.forEach { composeRule.onNodeWithContentDescription(it.name).assertIsDisplayed() }
        composeRule.onNodeWithContentDescription("SLEEP_TIMER").assertDoesNotExist()

        composeRule.onNodeWithContentDescription(menuLabel).performClick()
        composeRule.onNodeWithText("SLEEP_TIMER").performClick()

        composeRule.runOnIdle { assertThat(clicked).containsExactly(PlayerToolbarButton.SLEEP_TIMER) }
        composeRule.onNodeWithText("EQUALIZER").assertDoesNotExist()
    }

    @Test
    fun theMenuLightsUpWhileSomethingInItIsOn() {
        showToolbar(PlayerToolbarButton.DEFAULT, width = 380.dp)
        composeRule.onNodeWithContentDescription(menuLabel).assertIsOff()

        composeRule.runOnIdle { active = PlayerToolbarButton.SLEEP_TIMER }

        composeRule.onNodeWithContentDescription(menuLabel).assertIsOn()
    }

    @Test
    fun buttonsThatDoNotFitMoveToTheMenu() {
        showToolbar(PlayerToolbarButton.entries, width = 260.dp)

        PlayerToolbarButton.entries.take(4).forEach {
            composeRule.onNodeWithContentDescription(it.name).assertIsDisplayed()
        }
        composeRule.onNodeWithContentDescription(menuLabel).performClick()
        PlayerToolbarButton.entries.drop(4).forEach { composeRule.onNodeWithText(it.name).assertIsDisplayed() }
    }

    @Test
    fun thereIsNoMenuWhenEveryButtonShows() {
        showToolbar(PlayerToolbarButton.entries, width = 380.dp)

        PlayerToolbarButton.entries.forEach { composeRule.onNodeWithContentDescription(it.name).assertIsDisplayed() }
        composeRule.onNodeWithContentDescription(menuLabel).assertDoesNotExist()
    }

    private fun showToolbar(shown: List<PlayerToolbarButton>, width: Dp) {
        composeRule.setContent {
            MaterialTheme {
                val actions = PlayerToolbarButton.entries.associateWith { button ->
                    PlayerToolbarAction(
                        icon = button.icon(),
                        label = button.name,
                        checked = button == active,
                        checkedContainerColor = Color.White,
                        checkedContentColor = Color.Black,
                        onClick = { clicked += button }
                    )
                }
                Box(Modifier.width(width)) {
                    PlayerControlsToolbar(
                        actions = shown.map(actions::getValue).toImmutableList(),
                        menuActions = (PlayerToolbarButton.entries - shown.toSet()).map(actions::getValue).toImmutableList(),
                        containerColor = Color.DarkGray,
                        contentColor = Color.White
                    )
                }
            }
        }
    }
}
