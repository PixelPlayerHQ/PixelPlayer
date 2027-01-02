package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.data.preferences.HomeSections
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeRowsTest {
    @get:Rule val compose = createComposeRule()

    private var history by mutableStateOf(false)
    private var jumpBackIn by mutableStateOf(false)
    private var pins by mutableStateOf(false)
    private lateinit var listState: LazyListState

    private fun showHome(yourMix: Boolean = true, restoredOffset: Int = 0) {
        val arrangement = HomeSections.decode(
            "pinned,jump_back_in,recently_played,your_mix,daily_mix,smart_mix,recap," +
                "continue_listening,recently_added,listening_stats"
        ).withVisibility(HomeSection.YOUR_MIX, yourMix).arranged(wide = false)
        compose.setContent {
            listState = rememberLazyListState(initialFirstVisibleItemScrollOffset = restoredOffset)
            val rows = rememberHomeRows(
                listState, arrangement, hasStations = false, hasRecap = false, hasContinueListening = false, hasPins = pins,
                hasDailyMix = true, hasJumpBackIn = jumpBackIn, hasRecentlyPlayed = history, hasRecentlyAdded = true
            )
            LazyColumn(state = listState, modifier = Modifier.height(100.dp)) {
                items(rows, key = { it.storageKey }, contentType = { it }) { row ->
                    BasicText(row.storageKey, Modifier.height(80.dp))
                }
            }
        }
    }

    private fun assertFirst(section: HomeSection, offset: Int = 0) {
        compose.runOnIdle {
            assertThat(listState.layoutInfo.visibleItemsInfo.first().key).isEqualTo(section.storageKey)
            assertThat(listState.firstVisibleItemScrollOffset).isEqualTo(offset)
        }
        compose.onNodeWithText(section.storageKey).assertIsDisplayed()
    }

    @Test
    fun earlierSectionsAppearAtTheTopAsTheyLoadAboveYourMix() {
        showHome()
        assertFirst(HomeSection.YOUR_MIX)
        compose.runOnIdle { history = true }
        assertFirst(HomeSection.RECENTLY_PLAYED)
        compose.runOnIdle { jumpBackIn = true }
        assertFirst(HomeSection.JUMP_BACK_IN)
        compose.runOnIdle { pins = true }
        assertFirst(HomeSection.PINNED)
    }

    @Test
    fun hidingYourMixDoesNotAnchorDailyMixAboveHistory() {
        showHome(yourMix = false)
        assertFirst(HomeSection.DAILY_MIX)
        compose.runOnIdle { history = true }
        assertFirst(HomeSection.RECENTLY_PLAYED)
    }

    @Test
    fun newRowsDoNotResetAScrolledList() {
        showHome()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.runOnIdle { jumpBackIn = true }
        assertFirst(HomeSection.DAILY_MIX)
    }

    @Test
    fun aRestoredOffsetInTheFirstRowIsKeptWhenPinsLoad() {
        showHome(restoredOffset = 32)
        compose.runOnIdle { pins = true }
        assertFirst(HomeSection.YOUR_MIX, offset = 32)
    }
}
