package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AudioOffloadPolicyTest {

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
            isPostMediaItemTransition = false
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
            isPostMediaItemTransition = false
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
            isPostMediaItemTransition = false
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
            isPostMediaItemTransition = false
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
            isPostMediaItemTransition = false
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
            isPostMediaItemTransition = true
        )

        assertThat(shouldDisable).isFalse()
    }

    @Test
    fun defaultEnablePolicy_disablesOffloadByDefaultForLockScreenReliability() {
        val enabled = shouldEnableAudioOffloadByDefaultForDevice(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 9",
            hardware = "tokay",
            sdkInt = 35
        )

        assertThat(DEFAULT_AUDIO_OFFLOAD_ENABLED).isFalse()
        assertThat(enabled).isFalse()
    }

    @Test
    fun audioSinkRecovery_triggersOnceAndRespectsCooldown() {
        val firstAttempt = shouldRecoverFromAudioSinkError(
            playWhenReady = true,
            transitionRunning = false,
            mediaItemCount = 5,
            nowMs = 20_000L,
            lastRecoveryAtMs = 0L
        )
        val withinCooldown = shouldRecoverFromAudioSinkError(
            playWhenReady = true,
            transitionRunning = false,
            mediaItemCount = 5,
            nowMs = 25_000L,
            lastRecoveryAtMs = 20_000L
        )
        val afterCooldown = shouldRecoverFromAudioSinkError(
            playWhenReady = true,
            transitionRunning = false,
            mediaItemCount = 5,
            nowMs = 31_000L,
            lastRecoveryAtMs = 20_000L
        )

        assertThat(firstAttempt).isTrue()
        assertThat(withinCooldown).isFalse()
        assertThat(afterCooldown).isTrue()
    }

    @Test
    fun audioSinkRecovery_skipsWhenPausedTransitioningOrEmptyQueue() {
        assertThat(
            shouldRecoverFromAudioSinkError(
                playWhenReady = false,
                transitionRunning = false,
                mediaItemCount = 5,
                nowMs = 20_000L,
                lastRecoveryAtMs = 0L
            )
        ).isFalse()

        assertThat(
            shouldRecoverFromAudioSinkError(
                playWhenReady = true,
                transitionRunning = true,
                mediaItemCount = 5,
                nowMs = 20_000L,
                lastRecoveryAtMs = 0L
            )
        ).isFalse()

        assertThat(
            shouldRecoverFromAudioSinkError(
                playWhenReady = true,
                transitionRunning = false,
                mediaItemCount = 0,
                nowMs = 20_000L,
                lastRecoveryAtMs = 0L
            )
        ).isFalse()
    }
}
