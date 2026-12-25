package com.pixel.player.data.service.player

import android.media.AudioFocusRequest
import android.media.AudioManager
import com.pixel.player.MainCoroutineExtension
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** What a phone call, which takes the audio focus for a while, does to playback. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class AudioFocusPauseTest {

    @AfterEach
    fun tearDown() = CrossfadeTestRig.tearDown()

    @Test
    fun `music a call paused goes on after it`() = runTest {
        val rig = CrossfadeTestRig(this, songs(2), currentIndex = 0)

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(rig.outgoing.playing)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)

        assertTrue(rig.outgoing.playing)
    }

    @Test
    fun `music paused during a call stays paused after it`() = runTest {
        val rig = CrossfadeTestRig(this, songs(2), currentIndex = 0)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)

        // What the session's player does before it pauses.
        rig.engine.cancelTransitionOnPauseOrStop()
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)

        assertFalse(rig.outgoing.playing)
    }

    @Test
    fun `play during a call asks for the audio focus it lost`() = runTest {
        val rig = CrossfadeTestRig(this, songs(2), currentIndex = 0)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)

        rig.outgoing.player.play()

        verify(exactly = 1) { rig.audioManager.requestAudioFocus(any<AudioFocusRequest>()) }
    }
}
