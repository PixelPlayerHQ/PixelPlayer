package com.pixel.player.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SongTapActionTest {

    @Test
    fun `storage keys round trip`() {
        SongTapAction.entries.forEach { action ->
            assertThat(SongTapAction.fromStorageKey(action.storageKey)).isEqualTo(action)
        }
    }

    @Test
    fun `missing or unknown storage key falls back to playing now`() {
        assertThat(SongTapAction.DEFAULT).isEqualTo(SongTapAction.PLAY_NOW)
        assertThat(SongTapAction.fromStorageKey(null)).isEqualTo(SongTapAction.PLAY_NOW)
        assertThat(SongTapAction.fromStorageKey("")).isEqualTo(SongTapAction.PLAY_NOW)
        assertThat(SongTapAction.fromStorageKey("shuffle")).isEqualTo(SongTapAction.PLAY_NOW)
    }

    @Test
    fun `storage keys are stable`() {
        assertThat(SongTapAction.PLAY_NOW.storageKey).isEqualTo("play_now")
        assertThat(SongTapAction.PLAY_NEXT.storageKey).isEqualTo("play_next")
        assertThat(SongTapAction.ADD_TO_QUEUE.storageKey).isEqualTo("add_to_queue")
        assertThat(SongTapAction.PLAY_LAST.storageKey).isEqualTo("play_last")
        assertThat(SongTapAction.ASK.storageKey).isEqualTo("ask")
    }

    @Test
    fun `tapping another song during a live session uses the setting`() {
        SongTapAction.entries.forEach { action ->
            assertThat(action.effectiveFor("b", currentSongId = "a", hasActiveSession = true))
                .isEqualTo(action)
        }
    }

    @Test
    fun `tapping the current song always plays it`() {
        SongTapAction.entries.forEach { action ->
            assertThat(action.effectiveFor("a", currentSongId = "a", hasActiveSession = true))
                .isEqualTo(SongTapAction.PLAY_NOW)
        }
    }

    @Test
    fun `without a live session the tap plays as before`() {
        SongTapAction.entries.forEach { action ->
            assertThat(action.effectiveFor("b", currentSongId = "a", hasActiveSession = false))
                .isEqualTo(SongTapAction.PLAY_NOW)
            assertThat(action.effectiveFor("b", currentSongId = null, hasActiveSession = true))
                .isEqualTo(SongTapAction.PLAY_NOW)
        }
    }
}
