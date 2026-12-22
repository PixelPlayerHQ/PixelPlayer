package com.lostf1sh.pixelplayeross.data.service

import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MediaButtonStartPolicyTest {

    @Test
    fun `first press of any play key starts the closed app`() {
        for (keyCode in PLAY_KEYS) {
            assertThat(isPlayKeyPress(KeyEvent.ACTION_DOWN, repeatCount = 0, keyCode = keyCode)).isTrue()
        }
    }

    @Test
    fun `releasing or holding a play key does not start the app again`() {
        for (keyCode in PLAY_KEYS) {
            assertThat(isPlayKeyPress(KeyEvent.ACTION_UP, repeatCount = 0, keyCode = keyCode)).isFalse()
            assertThat(isPlayKeyPress(KeyEvent.ACTION_DOWN, repeatCount = 1, keyCode = keyCode)).isFalse()
        }
    }

    @Test
    fun `keys that cannot begin playback do not start the closed app`() {
        val otherKeys = listOf(
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        )
        for (keyCode in otherKeys) {
            assertThat(isPlayKeyPress(KeyEvent.ACTION_DOWN, repeatCount = 0, keyCode = keyCode)).isFalse()
        }
    }

    private companion object {
        val PLAY_KEYS = listOf(
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
        )
    }
}
