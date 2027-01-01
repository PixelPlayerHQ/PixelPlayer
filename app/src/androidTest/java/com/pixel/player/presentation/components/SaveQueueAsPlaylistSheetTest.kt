package com.pixel.player.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.model.Song
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SaveQueueAsPlaylistSheetTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var savedIds: List<String>? = null

    /** Opens the sheet for a queue with the song "Twice" before and after the song "Once". */
    private fun showSheet() {
        val twice = Song.emptySong().copy(id = "1", title = "Twice")
        val once = Song.emptySong().copy(id = "2", title = "Once")
        val songs = persistentListOf(twice, once, twice)
        composeRule.setContent {
            MaterialTheme {
                SaveQueueAsPlaylistSheet(
                    songs = songs,
                    defaultName = "Mix",
                    onDismiss = {},
                    onConfirm = { _, picked -> savedIds = picked.map { it.id } }
                )
            }
        }
    }

    private fun clickText(resId: Int) {
        composeRule.onNodeWithText(composeRule.activity.getString(resId)).performClick()
    }

    @Test
    fun copiesOfASongAreShownAndPickedOnTheirOwn() {
        showSheet()

        composeRule.onAllNodesWithText("Twice")[0].performClick()
        clickText(R.string.action_save)

        composeRule.runOnIdle { assertThat(savedIds).containsExactly("2", "1").inOrder() }
    }

    @Test
    fun afterDeselectAllOnlyTheSongsPickedAgainAreSaved() {
        showSheet()

        clickText(R.string.presentation_batch_e_deselect_all)
        composeRule.onAllNodesWithText("Twice")[1].performClick()
        composeRule.onNodeWithText("Once").performClick()
        composeRule.onNodeWithText("Once").performClick()
        clickText(R.string.action_save)

        composeRule.runOnIdle { assertThat(savedIds).containsExactly("1") }
    }
}
