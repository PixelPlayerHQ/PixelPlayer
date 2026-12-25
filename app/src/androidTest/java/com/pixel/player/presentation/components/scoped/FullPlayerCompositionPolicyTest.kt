package com.pixel.player.presentation.components.scoped

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullPlayerCompositionPolicyTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aSongChangeKeepsTheCollapsedPlayerComposed() {
        var songId by mutableStateOf<String?>("first")
        val rendered = mutableListOf<Boolean>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            rendered += rememberFullPlayerCompositionPolicy(
                hasCurrentSong = songId != null,
                currentSheetState = PlayerSheetState.COLLAPSED,
                expansionFraction = remember { Animatable(0f) }
            ).shouldRenderFullPlayer
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnUiThread {
            assertThat(rendered.last()).isTrue()
            rendered.clear()
            songId = "second"
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnUiThread {
            assertThat(rendered).doesNotContain(false)
            songId = null
        }

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnUiThread { assertThat(rendered.last()).isFalse() }
    }
}
