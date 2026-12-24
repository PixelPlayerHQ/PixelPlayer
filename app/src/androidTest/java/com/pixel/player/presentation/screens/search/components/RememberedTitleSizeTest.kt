package com.pixel.player.presentation.screens.search.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RememberedTitleSizeTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** Rotating a tablet and turning it back gives a tile a width it already had. */
    @Test
    fun titleIsLaidOutForItsTileAfterTheTileReturnsToAnEarlierWidth() {
        var tileWidth by mutableStateOf(150.dp)
        var layout: TextLayoutResult? = null
        composeRule.setContent {
            Box(modifier = Modifier.width(tileWidth)) {
                val title = remember {
                    GenreTypography.resolveTitlePresentationFast(genreId = "pop", genreName = "Pop", isGridView = true)
                }
                Text(
                    text = title.text,
                    style = title.style,
                    autoSize = remember { RememberedTitleSize(title.autoSize, title.style, title.maxLines) },
                    maxLines = title.maxLines,
                    onTextLayout = { layout = it },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        val firstWidth = composeRule.runOnIdle { layout!!.size.width }

        composeRule.runOnIdle { tileWidth = 250.dp }
        composeRule.runOnIdle { assertThat(layout!!.size.width).isGreaterThan(firstWidth) }
        composeRule.runOnIdle { tileWidth = 150.dp }

        composeRule.runOnIdle { assertThat(layout!!.size.width).isEqualTo(firstWidth) }
    }
}
