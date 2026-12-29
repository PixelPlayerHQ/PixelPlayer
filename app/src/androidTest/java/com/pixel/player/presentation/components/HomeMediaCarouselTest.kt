package com.pixel.player.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.HomePin
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeMediaCarouselTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aSinglePinCanBePlayedAndUnpinnedWithoutPlayingItAgain() {
        val song = Song.emptySong().copy(id = "42", title = "Afterglow", artist = "Echo")
        var items by mutableStateOf(persistentListOf<HomeMediaItem>(HomeMediaItem.SongEntry(song)))
        val opened = mutableListOf<HomeMediaItem>()
        compose.setContent {
            MaterialTheme {
                HomeMediaCarousel(
                    title = "Pinned",
                    items = items,
                    onItemClick = { opened += it },
                    onUnpin = { pin ->
                        assertThat(pin).isEqualTo(HomePin.Song("42"))
                        items = persistentListOf()
                    }
                )
            }
        }
        val card = compose.onNodeWithText(song.title).assertIsDisplayed()
        card.performClick()
        card.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText("Pinned").assertDoesNotExist()
        assertThat(opened).containsExactly(HomeMediaItem.SongEntry(song))
    }
}
