package com.pixel.player.presentation.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.preferences.SidebarShortcutKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSidebarDrawerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun listeningStatsEntryIsShownAndOpensStats() {
        val selected = mutableListOf<DrawerDestination>()
        setDrawer(
            enabledShortcuts = SidebarShortcutKeys.DEFAULT,
            onDestinationSelected = { selected += it }
        )

        composeRule.onNodeWithText(statsLabel())
            .assertIsDisplayed()
            .performClick()

        composeRule.runOnIdle {
            assertThat(selected).containsExactly(DrawerDestination.Stats)
        }
    }

    @Test
    fun listeningStatsEntryIsHiddenWhenTheShortcutIsDisabled() {
        setDrawer(enabledShortcuts = SidebarShortcutKeys.DEFAULT - SidebarShortcutKeys.STATS)

        composeRule.onNodeWithText(statsLabel()).assertDoesNotExist()
    }

    @Test
    fun backClosesTheDrawerWithoutFinishingTheActivity() {
        val drawerState = setDrawer(enabledShortcuts = SidebarShortcutKeys.DEFAULT)
        composeRule.runOnIdle { assertThat(drawerState.isOpen).isTrue() }

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }

        composeRule.waitUntil(timeoutMillis = 5_000) { drawerState.isClosed }
        composeRule.runOnIdle {
            assertThat(drawerState.isClosed).isTrue()
            assertThat(composeRule.activity.isFinishing).isFalse()
        }
    }

    @Test
    fun backClosesTheDrawerBeforeAScreenBehindItHandlesBack() {
        var screenBacks = 0
        val drawerState = setDrawer(
            enabledShortcuts = SidebarShortcutKeys.DEFAULT,
            initialValue = DrawerValue.Closed
        ) {
            // Like the NavHost, which registers once its start destination has been read.
            var loaded by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { loaded = true }
            if (loaded) BackHandler { screenBacks++ }
        }
        composeRule.runOnIdle { scope.launch { drawerState.open() } }
        composeRule.waitUntil(timeoutMillis = 5_000) { drawerState.isOpen }

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }

        composeRule.waitUntil(timeoutMillis = 5_000) { drawerState.isClosed }
        composeRule.runOnIdle { assertThat(screenBacks).isEqualTo(0) }
    }

    @Test
    fun keyboardFocusSkipsTheClosedDrawer() {
        val button = FocusRequester()
        lateinit var focusManager: FocusManager
        var isButtonFocused = false
        setDrawer(enabledShortcuts = SidebarShortcutKeys.DEFAULT, initialValue = DrawerValue.Closed) {
            focusManager = LocalFocusManager.current
            Box(
                Modifier
                    .size(48.dp)
                    .focusRequester(button)
                    .onFocusChanged { isButtonFocused = it.isFocused }
                    .focusable()
            )
        }
        composeRule.runOnIdle { button.requestFocus() }

        composeRule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }

        // The only stop on the screen: the focus came back to it.
        composeRule.runOnIdle { assertThat(isButtonFocused).isTrue() }
    }

    private lateinit var scope: CoroutineScope

    private fun setDrawer(
        enabledShortcuts: Set<String>,
        initialValue: DrawerValue = DrawerValue.Open,
        onDestinationSelected: (DrawerDestination) -> Unit = {},
        screen: @Composable () -> Unit = {}
    ): DrawerState {
        lateinit var drawerState: DrawerState
        composeRule.setContent {
            scope = rememberCoroutineScope()
            drawerState = rememberDrawerState(initialValue = initialValue)
            MaterialTheme {
                AppSidebarDrawer(
                    drawerState = drawerState,
                    selectedRoute = DrawerDestination.Home.route,
                    enabledShortcuts = enabledShortcuts,
                    onShortcutsChanged = {},
                    onDestinationSelected = onDestinationSelected
                ) {
                    Box(modifier = Modifier.fillMaxSize()) { screen() }
                }
            }
        }
        composeRule.waitForIdle()
        return drawerState
    }

    private fun statsLabel(): String =
        composeRule.activity.getString(R.string.presentation_batch_g_stats_title)
}
