package com.pixel.player.data.service.player

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.AudioOutputMode
import org.junit.jupiter.api.Test

class AudioOffloadPolicyTest {

    @Test
    fun outputModePolicy_enablesOffloadOnlyForSystemDefault() {
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = true,
                audioOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                audioEffectsEnabled = false
            )
        ).isTrue()
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = true,
                audioOutputMode = AudioOutputMode.DIRECT,
                audioEffectsEnabled = false
            )
        ).isFalse()
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = true,
                audioOutputMode = AudioOutputMode.PCM_FLOAT,
                audioEffectsEnabled = false
            )
        ).isFalse()
    }

    @Test
    fun outputModePolicy_keepsOffloadDisabledWhenUnavailableForSession() {
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = false,
                audioOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                audioEffectsEnabled = false
            )
        ).isFalse()
    }

    @Test
    fun outputModePolicy_disablesOffloadWhileAudioEffectsAreEnabled() {
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = true,
                audioOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                audioEffectsEnabled = true
            )
        ).isFalse()
    }

    @Test
    fun defaultPolicy_disablesOffloadForReportedLavaMtkDeviceOnAndroid15() {
        val disabled = shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = "LAVA",
            brand = "LAVA",
            model = "LXX521",
            hardware = "k69v1_64",
            sdkInt = 35
        )

        assertThat(disabled).isTrue()
    }

    @Test
    fun defaultPolicy_keepsOffloadForPixelOnAndroid15() {
        val disabled = shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 9",
            hardware = "tokay",
            sdkInt = 35
        )

        assertThat(disabled).isFalse()
    }

    @Test
    fun defaultPolicy_disablesOffloadForPixelOnSdk37() {
        val disabled = shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 9",
            hardware = "tokay",
            sdkInt = 37
        )

        assertThat(disabled).isTrue()
    }

    @Test
    fun defaultPolicy_keepsOffloadForUnrelatedLavaDeviceWithoutMtkSignal() {
        val disabled = shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = "LAVA",
            brand = "LAVA",
            model = "Agni",
            hardware = "generic",
            sdkInt = 35
        )

        assertThat(disabled).isFalse()
    }

    @Test
    fun defaultPolicy_preservesExistingXiaomiAndroid16Disable() {
        val disabled = shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = "Xiaomi",
            brand = "Redmi",
            model = "25010PN30G",
            hardware = "qcom",
            sdkInt = 36
        )

        assertThat(disabled).isTrue()
    }

    @Test
    fun stallFallback_triggersForBufferingPlaybackIntentWithoutAudio() {
        val shouldFallback = shouldTriggerAudioOffloadStallFallback(
            audioOffloadEnabled = true,
            transitionRunning = false,
            isCurrentMasterPlayer = true,
            mediaIdMatches = true,
            playbackState = Player.STATE_BUFFERING,
            isPlaying = false,
            playWhenReady = true,
            playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        )

        assertThat(shouldFallback).isTrue()
    }

    @Test
    fun stallFallback_triggersForReadyPlaybackIntentWithoutAudio() {
        val shouldFallback = shouldTriggerAudioOffloadStallFallback(
            audioOffloadEnabled = true,
            transitionRunning = false,
            isCurrentMasterPlayer = true,
            mediaIdMatches = true,
            playbackState = Player.STATE_READY,
            isPlaying = false,
            playWhenReady = true,
            playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        )

        assertThat(shouldFallback).isTrue()
    }

    @Test
    fun stallFallback_doesNotTriggerForSuppressedPlayback() {
        val shouldFallback = shouldTriggerAudioOffloadStallFallback(
            audioOffloadEnabled = true,
            transitionRunning = false,
            isCurrentMasterPlayer = true,
            mediaIdMatches = true,
            playbackState = Player.STATE_READY,
            isPlaying = false,
            playWhenReady = true,
            playbackSuppressionReason = 1
        )

        assertThat(shouldFallback).isFalse()
    }

    @Test
    fun earlyBuffering_disablesOffloadForGenuineHalReset() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isTrue()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadRightAfterCrossfade() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = true,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadRightAfterSeek() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = true,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadDuringActiveTransition() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = true,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadAfterLongSteadyPlayback() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 5_000L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadRightAfterMediaItemTransition() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = true,
            isPostQueueEditBuffering = false
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun earlyBuffering_doesNotDisableOffloadRightAfterQueueEdit() {
        val shouldDisable = shouldDisableAudioOffloadOnEarlyBuffering(
            audioOffloadEnabled = true,
            transitionRunning = false,
            lastPlayingAtMs = 1_000L,
            timeSincePlayingMs = 120L,
            isPostSeekBuffering = false,
            isPostTransitionBuffering = false,
            isPostMediaItemTransition = false,
            isPostQueueEditBuffering = true
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun offloadHealth_skipsOffloadWhenItStalledOnThisExactBuild() {
        assertThat(
            isAudioOffloadMarkedBroken(
                storedBuildFingerprint = "OnePlus/PJZ110/OP5D0DL1:17/BP4A:user/release-keys",
                currentBuildFingerprint = "OnePlus/PJZ110/OP5D0DL1:17/BP4A:user/release-keys"
            )
        ).isTrue()
    }

    @Test
    fun offloadHealth_retestsOffloadAfterSystemUpdate() {
        assertThat(
            isAudioOffloadMarkedBroken(
                storedBuildFingerprint = "OnePlus/PJZ110/OP5D0DL1:17/BP4A:user/release-keys",
                currentBuildFingerprint = "OnePlus/PJZ110/OP5D0DL1:17/BP4B:user/release-keys"
            )
        ).isFalse()
    }

    @Test
    fun offloadHealth_keepsOffloadWhenNothingWasRecorded() {
        assertThat(isAudioOffloadMarkedBroken(null, "any/build")).isFalse()
        assertThat(isAudioOffloadMarkedBroken("", "any/build")).isFalse()
    }

    @Test
    fun outputModePolicy_disablesOffloadWhileBluetoothOutputIsActive() {
        assertThat(
            shouldEnableAudioOffloadForMode(
                audioOffloadAvailableForSession = true,
                audioOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                audioEffectsEnabled = false,
                bluetoothAudioOutputActive = true
            )
        ).isFalse()
        assertThat(
            isBluetoothAudioDeviceType(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        ).isTrue()
        assertThat(
            isBluetoothAudioDeviceType(android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        ).isFalse()
    }
}
