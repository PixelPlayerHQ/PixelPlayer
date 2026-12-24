package com.pixel.player.presentation.components.subcomps

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EnhancedSongListItemTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** Home's Daily Mix puts other songs into rows that were already touched. */
    @Test
    fun touchedRowActsOnTheSongItShowsNow() {
        var shownSong by mutableStateOf(song("first"))
        val playedSongIds = mutableListOf<String>()
        val longPressedSongIds = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                val song = shownSong
                EnhancedSongListItem(
                    song = song,
                    isPlaying = false,
                    showAlbumArt = false,
                    onLongPress = { longPressedSongIds += song.id },
                    onMoreOptionsClick = {},
                    onClick = { playedSongIds += song.id }
                )
            }
        }

        composeRule.onNodeWithText("Song first").performTouchInput { click() }
        composeRule.runOnIdle { shownSong = song("second") }
        composeRule.onNodeWithText("Song second").performTouchInput { click() }
        composeRule.onNodeWithText("Song second").performTouchInput { longClick() }

        composeRule.runOnIdle {
            assertThat(playedSongIds).containsExactly("first", "second").inOrder()
            assertThat(longPressedSongIds).containsExactly("second")
        }
    }

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id", artist = "Artist $id")
}
