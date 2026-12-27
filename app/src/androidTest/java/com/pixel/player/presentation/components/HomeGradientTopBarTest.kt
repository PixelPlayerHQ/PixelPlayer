package com.pixel.player.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.R
import com.pixel.player.ui.theme.Typography
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeGradientTopBarTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Window(val widthDp: Int, val fontScale: Float)

    @Test
    fun theAppNameIsOnlyShownWhereItFitsBesideTheButtons() {
        var window by mutableStateOf(Window(411, 1f))
        composeRule.setContent {
            val density = Density(1f, window.fontScale)
            val info = object : WindowInfo {
                override val isWindowFocused = true
                override val containerSize = IntSize(window.widthDp, 800)
                override val containerDpSize = DpSize(window.widthDp.dp, 800.dp)
            }
            CompositionLocalProvider(LocalDensity provides density, LocalWindowInfo provides info) {
                MaterialTheme(typography = Typography) {
                    key(window) {
                        Box(Modifier.requiredWidth(window.widthDp.dp)) {
                            HomeGradientTopBar({}, {}, {}, {}, {})
                        }
                    }
                }
            }
        }
        val name = composeRule.activity.getString(R.string.app_name)
        val cloud = composeRule.activity.getString(R.string.presentation_batch_g_streaming_title)

        var shown = 0
        for (widthDp in listOf(300, 320, 340, 360, 380, 411, 480)) {
            for (fontScale in listOf(0.8f, 0.85f, 1f, 1.3f, 2f)) {
                window = Window(widthDp, fontScale)
                composeRule.waitForIdle()
                val isShown = composeRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
                if (!isShown) continue
                shown++
                val nameEnd = composeRule.onNodeWithText(name).getUnclippedBoundsInRoot().right
                val cloudStart = composeRule.onNodeWithContentDescription(cloud).getUnclippedBoundsInRoot().left
                assertWithMessage("$widthDp dp at font scale $fontScale").that(nameEnd.value).isAtMost(cloudStart.value)
            }
        }
        // At least on an ordinary phone and everything wider.
        assertWithMessage("windows with the name").that(shown).isAtLeast(6)
        window = Window(411, 1f)
        composeRule.onNodeWithText(name).assertExists()
    }
}
