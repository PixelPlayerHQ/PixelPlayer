package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScreenSideMarginsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val listState = LazyListState()

    private fun showList(windowSize: DpSize) {
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(windowSize)) {
                ProvideScreenSideMargins(maxContentWidth = 840.dp) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().testTag(LIST),
                        contentPadding = screenContentPadding(start = 16.dp, end = 16.dp)
                    ) {
                        items(count = 50) { index ->
                            Text("Row $index", Modifier.fillMaxWidth().height(80.dp))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun wideWindowCentersTheRowsAndScrollsFromItsEmptySide() {
        showList(DpSize(1200.dp, 600.dp))

        val row = composeRule.onNodeWithText("Row 0").getBoundsInRoot()
        assertThat(row.left.value).isWithin(1f).of(196f)
        assertThat(row.right.value).isWithin(1f).of(1004f)

        composeRule.onNodeWithTag(LIST).performTouchInput {
            swipe(start = Offset(width * 0.03f, height * 0.9f), end = Offset(width * 0.03f, height * 0.1f))
        }
        composeRule.runOnIdle { assertThat(listState.firstVisibleItemIndex).isGreaterThan(0) }
    }

    @Test
    fun narrowWindowKeepsOnlyTheListsOwnPadding() {
        showList(DpSize(400.dp, 600.dp))

        val row = composeRule.onNodeWithText("Row 0").getBoundsInRoot()
        assertThat(row.left.value).isWithin(1f).of(16f)
        assertThat(row.right.value).isWithin(1f).of(384f)
    }

    private companion object {
        const val LIST = "list"
    }
}
