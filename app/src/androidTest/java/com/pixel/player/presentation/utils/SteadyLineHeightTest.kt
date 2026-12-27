package com.pixel.player.presentation.utils

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.ui.theme.RoundedSans
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SteadyLineHeightTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun symbolsAndStackedMarksTakeTheHeightOfPlainLetters() {
        composeRule.setContent {
            MaterialTheme {
                Column {
                    Name("Clémentine", "plain")
                    Name("✧ ๋࣭ ⭑", "marks")
                    Name("☽ Aurora ☾", "symbols")
                }
            }
        }

        val plain = heightOf("plain")
        assertThat(plain).isGreaterThan(0)
        assertThat(heightOf("marks")).isEqualTo(plain)
        assertThat(heightOf("symbols")).isEqualTo(plain)
    }

    @Composable
    private fun Name(text: String, tag: String) {
        val style = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans)
        // The tag is outside, where the row or card that holds the text sees it.
        Column(Modifier.testTag(tag)) {
            Text(text, style = style, maxLines = 1, modifier = Modifier.steadyLineHeight(style))
        }
    }

    private fun heightOf(tag: String): Int = composeRule.onNodeWithTag(tag).fetchSemanticsNode().size.height
}
