package com.lostf1sh.pixelplayeross.data.service.player

import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.AudioOutputMode
import org.junit.jupiter.api.Test

class PlaybackRecoveryPolicyTest {

    @Test
    fun offloadFallback_coversAudioTrackFailuresOnly() {
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED)).isTrue()
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED)).isTrue()
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED)).isTrue()
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)).isTrue()
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)).isFalse()
        assertThat(isOffloadRecoverableError(PlaybackException.ERROR_CODE_DECODING_FAILED)).isFalse()
    }

    @Test
    fun transientRecovery_retriesAudioTrackFailuresButNotSourceErrors() {
        assertThat(isTransientAudioTrackRecoverableError(error(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED))).isTrue()
        assertThat(isTransientAudioTrackRecoverableError(error(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))).isTrue()
        assertThat(isTransientAudioTrackRecoverableError(error(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))).isFalse()
    }

    @Test
    fun transientRecovery_followsTheSinkWhenItMarksTheFailureRecoverable() {
        val deadObject = AudioSink.WriteException(DEAD_OBJECT, Format.Builder().build(), true)
        val fatalWrite = AudioSink.WriteException(DEAD_OBJECT, Format.Builder().build(), false)

        assertThat(isTransientAudioTrackRecoverableError(error(PlaybackException.ERROR_CODE_UNSPECIFIED, deadObject))).isTrue()
        assertThat(isTransientAudioTrackRecoverableError(error(PlaybackException.ERROR_CODE_UNSPECIFIED, fatalWrite))).isFalse()
    }

    @Test
    fun floatFallback_coversOutputAndDecoderErrorsOnly() {
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED)).isTrue()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)).isTrue()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)).isTrue()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)).isTrue()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)).isFalse()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)).isFalse()
        assertThat(isFloatOutputRecoverableError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)).isFalse()
    }

    @Test
    fun floatOutput_usesTheStandardPathWhileSpeedOrPitchIsChanged() {
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.PCM_FLOAT, floatOutputFailed = false, timeStretched = false))
            .isEqualTo(AudioOutputMode.PCM_FLOAT)
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.PCM_FLOAT, floatOutputFailed = false, timeStretched = true))
            .isEqualTo(AudioOutputMode.SYSTEM_DEFAULT)
    }

    @Test
    fun floatOutput_usesTheStandardPathAfterItFailed() {
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.PCM_FLOAT, floatOutputFailed = true, timeStretched = false))
            .isEqualTo(AudioOutputMode.SYSTEM_DEFAULT)
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.BIT_PERFECT_USB, floatOutputFailed = true, timeStretched = false))
            .isEqualTo(AudioOutputMode.SYSTEM_DEFAULT)
    }

    @Test
    fun nonFloatModesAndBitPerfectSpeedChangesKeepTheRequestedMode() {
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.BIT_PERFECT_USB, floatOutputFailed = false, timeStretched = true))
            .isEqualTo(AudioOutputMode.BIT_PERFECT_USB)
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.DIRECT, floatOutputFailed = true, timeStretched = true))
            .isEqualTo(AudioOutputMode.DIRECT)
        assertThat(effectiveAudioOutputModeFor(AudioOutputMode.SYSTEM_DEFAULT, floatOutputFailed = true, timeStretched = true))
            .isEqualTo(AudioOutputMode.SYSTEM_DEFAULT)
    }

    @Test
    fun timeStretch_isAnySpeedOrPitchOtherThanOne() {
        assertThat(isTimeStretched(PlaybackParameters.DEFAULT)).isFalse()
        assertThat(isTimeStretched(PlaybackParameters(1.25f))).isTrue()
        assertThat(isTimeStretched(PlaybackParameters(1f, 0.9f))).isTrue()
    }

    @Test
    fun floatFallback_doesNotReboundBackToFloatWhenStandardRetryAlsoFails() {
        val state = PlaybackErrorRecoveryState()
        val writeError = error(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)

        // Pass 1: float fails -> fall back to 16-bit.
        assertThat(
            state.decideRecovery(
                mediaId = "track-1",
                builtOutputMode = AudioOutputMode.PCM_FLOAT,
                error = writeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { false }
            )
        ).isEqualTo(PlaybackRecoveryAction.FLOAT_FALLBACK)
        assertThat(state.floatOutputFailed).isTrue()

        // Pass 2: 16-bit fails with transient AudioTrack error -> retry stays on 16-bit, NOT float.
        assertThat(
            state.decideRecovery(
                mediaId = "track-1",
                builtOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                error = writeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { false }
            )
        ).isEqualTo(PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK)
        assertThat(state.floatOutputFailed).isTrue()
        assertThat(
            effectiveAudioOutputModeFor(AudioOutputMode.PCM_FLOAT, state.floatOutputFailed, timeStretched = false)
        ).isEqualTo(AudioOutputMode.SYSTEM_DEFAULT)

        // Pass 3: 16-bit retry fails again -> no further recovery rebuild, float is now cleared of blame.
        assertThat(
            state.decideRecovery(
                mediaId = "track-1",
                builtOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                error = writeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { false }
            )
        ).isEqualTo(PlaybackRecoveryAction.NONE)
        assertThat(state.floatOutputFailed).isFalse()
    }

    @Test
    fun floatFallback_keepsStandardModeDuringFfmpegFallback() {
        val state = PlaybackErrorRecoveryState()
        val decodeError = error(PlaybackException.ERROR_CODE_DECODING_FAILED)

        assertThat(
            state.decideRecovery(
                mediaId = "track-2",
                builtOutputMode = AudioOutputMode.PCM_FLOAT,
                error = decodeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { error("must not run on float fallback") }
            )
        ).isEqualTo(PlaybackRecoveryAction.FLOAT_FALLBACK)
        assertThat(state.floatOutputFailed).isTrue()

        assertThat(
            state.decideRecovery(
                mediaId = "track-2",
                builtOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                error = decodeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { true }
            )
        ).isEqualTo(PlaybackRecoveryAction.FFMPEG_FALLBACK)
        assertThat(state.floatOutputFailed).isTrue()

        assertThat(
            state.decideRecovery(
                mediaId = "track-2",
                builtOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
                error = decodeError,
                audioOffloadActive = false,
                transitionRunning = false,
                tryFallbackToFfmpeg = { false }
            )
        ).isEqualTo(PlaybackRecoveryAction.NONE)
        assertThat(state.floatOutputFailed).isFalse()
    }

    @Test
    fun transientRecovery_resetsAfterPlaybackResumesOrTrackChanges() {
        val state = PlaybackErrorRecoveryState()
        val writeError = error(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)

        assertThat(
            state.decideRecovery("track-1", AudioOutputMode.SYSTEM_DEFAULT, writeError, false, false) { false }
        ).isEqualTo(PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK)
        // Immediate repeated failure before playback resumes does not loop.
        assertThat(
            state.decideRecovery("track-1", AudioOutputMode.SYSTEM_DEFAULT, writeError, false, false) { false }
        ).isEqualTo(PlaybackRecoveryAction.NONE)

        // Once playback actually resumes, a later Bluetooth disconnect / route change recovers again.
        state.onPlaybackStarted()
        assertThat(
            state.decideRecovery("track-1", AudioOutputMode.SYSTEM_DEFAULT, writeError, false, false) { false }
        ).isEqualTo(PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK)

        // Moving to another track and returning also clears the per-track latch.
        state.onTrackChanged("track-2")
        assertThat(
            state.decideRecovery("track-1", AudioOutputMode.SYSTEM_DEFAULT, writeError, false, false) { false }
        ).isEqualTo(PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK)
    }

    private fun error(errorCode: Int, cause: Throwable? = null) =
        PlaybackException("playback failed", cause, errorCode)

    private companion object {
        /** android.media.AudioTrack.ERROR_DEAD_OBJECT */
        const val DEAD_OBJECT = -6
    }
}
