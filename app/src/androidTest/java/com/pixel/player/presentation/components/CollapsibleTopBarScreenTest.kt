package com.pixel.player.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollapsibleTopBarScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isShown by mutableStateOf(true)
    private val clickedRows = mutableListOf<Int>()
    private var backClicks = 0
    private val backDescription =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.auth_cd_back)
    private lateinit var listState: LazyListState
    private lateinit var topBar: CollapsibleTopBarState

    private fun showScreen() = composeRule.setContent {
        val holder = rememberSaveableStateHolder()
        if (isShown) {
            holder.SaveableStateProvider("screen") {
                listState = rememberLazyListState()
                CollapsibleTopBarScreen(
                    title = "Title",
                    onBackClick = { backClicks++ },
                    lazyListState = listState,
                    modifier = Modifier.testTag(SCREEN)
                ) { bar ->
                    topBar = bar
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = screenContentPadding(topBar = bar)
                    ) {
                        items(count = 100) { index ->
                            Text(
                                "Row $index",
                                Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .clickable { clickedRows += index }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun swipeUp() = composeRule.onNodeWithTag(SCREEN).performTouchInput {
        swipe(start = Offset(centerX, height * 0.9f), end = Offset(centerX, height * 0.2f))
    }

    @Test
    fun aTapOnTheCollapsedBarDoesNotReachTheRowBehindIt() {
        showScreen()
        swipeUp()
        composeRule.runOnIdle { assertThat(topBar.collapseFraction).isEqualTo(1f) }

        composeRule.onNodeWithTag(SCREEN).performTouchInput { click(Offset(centerX, topBar.heightPx - 4f)) }
        composeRule.runOnIdle { assertThat(clickedRows).isEmpty() }

        composeRule.onNodeWithTag(SCREEN).performTouchInput { click(Offset(centerX, topBar.heightPx + 4f)) }
        composeRule.runOnIdle { assertThat(clickedRows).hasSize(1) }
    }

    @Test
    fun aTapOnBackWorksWhileTheListIsStillMoving() {
        showScreen()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(SCREEN).performTouchInput {
            swipe(Offset(centerX, height * 0.9f), Offset(centerX, height * 0.2f), durationMillis = 80)
        }
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.runOnUiThread { assertThat(listState.isScrollInProgress).isTrue() }

        composeRule.onNodeWithContentDescription(backDescription).performTouchInput { click() }
        composeRule.mainClock.autoAdvance = true

        composeRule.runOnIdle { assertThat(backClicks).isEqualTo(1) }
    }

    @Test
    fun aDragThatStartsOnTheBarScrollsTheList() {
        showScreen()
        swipeUp()
        val before = composeRule.runOnIdle { listState.firstVisibleItemIndex }

        composeRule.onNodeWithTag(SCREEN).performTouchInput {
            swipe(start = Offset(centerX, topBar.heightPx / 2), end = Offset(centerX, height * 0.8f))
        }

        composeRule.runOnIdle { assertThat(listState.firstVisibleItemIndex).isLessThan(before) }
    }

    @Test
    fun comingBackShowsTheCollapsedBarFromTheFirstFrame() {
        showScreen()
        swipeUp()
        val index = composeRule.runOnIdle { listState.firstVisibleItemIndex }
        composeRule.runOnIdle { isShown = false }
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { isShown = true }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.runOnUiThread {
            assertThat(topBar.collapseFraction).isEqualTo(1f)
            assertThat(listState.firstVisibleItemIndex).isEqualTo(index)
        }
    }

    private companion object {
        const val SCREEN = "screen"
    }
}
