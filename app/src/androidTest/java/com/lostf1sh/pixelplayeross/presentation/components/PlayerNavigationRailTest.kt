package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lostf1sh.pixelplayeross.MainNavItems
import com.lostf1sh.pixelplayeross.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for #335: in a short window the rail items (64.dp tall
 * each) do not all fit, and measuring one with less than its minimum
 * height crashed with "Cannot coerce value to an empty range: maximum
 * 29.866667.dp is less than minimum 64.0.dp". The rail must scroll instead.
 */
@RunWith(AndroidJUnit4::class)
class PlayerNavigationRailTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun railInShortWindowDoesNotCrash() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 80.dp, height = 200.dp)) {
                    PlayerNavigationRail(
                        navController = rememberNavController(),
                        navItems = MainNavItems,
                        currentRoute = null
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // The last destination starts clipped in the short box; scrolling
        // the rail must bring it fully into view (not just avoid crashing).
        val lastLabel = InstrumentationRegistry.getInstrumentation()
            .targetContext.getString(R.string.tab_library)
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasText(lastLabel))
        composeRule.waitForIdle()
        composeRule.onNode(hasText(lastLabel)).assertIsDisplayed()
    }
}
