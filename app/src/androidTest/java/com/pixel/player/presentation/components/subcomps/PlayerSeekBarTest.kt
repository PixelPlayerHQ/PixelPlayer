package com.pixel.player.presentation.components.subcomps

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The lyrics sheet composes its seek bar before the song's duration is known, and keeps it across
 * song changes. The bar must follow playback through both.
 */
@RunWith(AndroidJUnit4::class)
class PlayerSeekBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val label = InstrumentationRegistry.getInstrumentation().targetContext
        .getString(R.string.cd_playback_position)

    private var position by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var songId by mutableStateOf("a")

    @Test
    fun followsPlaybackWhenDurationArrivesAfterFirstComposition() {
        position = 50_000L
        setSeekBar()
        assertProgress(0f)

        composeRule.runOnUiThread { duration = 200_000L }
        assertProgress(0.25f)

        composeRule.runOnUiThread { position = 100_000L }
        assertProgress(0.5f)
    }

    @Test
    fun followsPlaybackAfterSongChange() {
        position = 100_000L
        duration = 200_000L
        setSeekBar()
        assertProgress(0.5f)

        composeRule.runOnUiThread {
            songId = "b"
            position = 0L
            duration = 400_000L
        }
        assertProgress(0f)

        composeRule.runOnUiThread { position = 100_000L }
        assertProgress(0.25f)
    }

    @Test
    fun keepsFollowingPlaybackAfterSeek() {
        setSeekBar()
        composeRule.runOnUiThread { duration = 200_000L }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(label)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        composeRule.runOnIdle { assertThat(position).isEqualTo(100_000L) }
        assertProgress(0.5f)

        composeRule.runOnUiThread { position = 104_000L }
        assertProgress(0.52f)

        composeRule.runOnUiThread { position = 180_000L }
        assertProgress(0.9f)
    }

    private fun setSeekBar() {
        composeRule.setContent {
            PlayerSeekBar(
                backgroundColor = Color.Black,
                primaryColor = Color.White,
                songId = songId,
                currentPositionProvider = { position },
                totalDuration = duration,
                onSeek = { position = it },
                isPlaying = false
            )
        }
    }

    private fun assertProgress(expected: Float) {
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithContentDescription(label).fetchSemanticsNode()
        assertThat(node.config[SemanticsProperties.ProgressBarRangeInfo].current)
            .isWithin(TOLERANCE)
            .of(expected)
    }

    private companion object {
        const val TOLERANCE = 0.011f
    }
}
