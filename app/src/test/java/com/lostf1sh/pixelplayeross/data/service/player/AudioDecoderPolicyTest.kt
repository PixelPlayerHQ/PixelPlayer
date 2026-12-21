package com.lostf1sh.pixelplayeross.data.service.player

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlaybackException
import com.lostf1sh.pixelplayeross.data.model.AudioOutputMode
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

class AudioDecoderPolicyTest {

    @AfterEach
    fun clearRuntimeFallbacks() {
        AudioDecoderPolicy.clearRuntimeFallbacks()
    }

    @ParameterizedTest
    @EnumSource(AudioOutputMode::class)
    fun selectPlatformDecoders_neverHandsAlacToBrokenQtiDecoders(outputMode: AudioOutputMode) {
        // Both variants abort with MediaCodec error 0x80000000 on first render (CPH2653,
        // Android 16), after Media3's init-time decoder fallback has already passed.
        val decoders = listOf("c2.qti.alac.sw.decoder", "c2.qti.alac.hw.decoder")

        assertThat(AudioDecoderPolicy.selectPlatformDecoders("AUDIO/ALAC", decoders, outputMode)).isEmpty()
    }

    @Test
    fun fallbackToExtensionRenderer_divertsFailedPlatformFormatToFfmpeg() {
        val flacDecoders = listOf("c2.qti.flac.decoder", "c2.android.flac.decoder")
        val aacDecoders = listOf("c2.android.aac.decoder")

        val activated = AudioDecoderPolicy.fallbackToExtensionRenderer(
            rendererName = "MediaCodecAudioRenderer",
            mimeType = MimeTypes.AUDIO_FLAC,
            extensionSupportsFormat = { true }
        )

        assertThat(activated).isTrue()
        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_FLAC, flacDecoders, AudioOutputMode.SYSTEM_DEFAULT)
        ).isEmpty()
        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_AAC, aacDecoders, AudioOutputMode.SYSTEM_DEFAULT)
        ).containsExactlyElementsIn(aacDecoders).inOrder()
    }

    @Test
    fun fallbackToExtensionRenderer_doesNotRetryOnceFfmpegAlreadyOwnsTheFormat() {
        val first = AudioDecoderPolicy.fallbackToExtensionRenderer(
            "MediaCodecAudioRenderer", MimeTypes.AUDIO_FLAC, extensionSupportsFormat = { true }
        )
        val second = AudioDecoderPolicy.fallbackToExtensionRenderer(
            "MediaCodecAudioRenderer", "AUDIO/FLAC", extensionSupportsFormat = { true }
        )

        assertThat(first).isTrue()
        assertThat(second).isFalse()
    }

    @Test
    fun fallbackToExtensionRenderer_ignoresFailuresOutsideThePlatformRenderer() {
        val activated = AudioDecoderPolicy.fallbackToExtensionRenderer(
            "FfmpegAudioRenderer", MimeTypes.AUDIO_FLAC, extensionSupportsFormat = { true }
        )

        assertThat(activated).isFalse()
        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(
                MimeTypes.AUDIO_FLAC, listOf("c2.android.flac.decoder"), AudioOutputMode.SYSTEM_DEFAULT
            )
        ).containsExactly("c2.android.flac.decoder")
    }

    @Test
    fun fallbackToExtensionRenderer_keepsPlatformDecoderWhenFfmpegCannotDecode() {
        val activated = AudioDecoderPolicy.fallbackToExtensionRenderer(
            "MediaCodecAudioRenderer", MimeTypes.AUDIO_AC4, extensionSupportsFormat = { false }
        )

        assertThat(activated).isFalse()
        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(
                MimeTypes.AUDIO_AC4, listOf("c2.dolby.ac4.decoder"), AudioOutputMode.SYSTEM_DEFAULT
            )
        ).containsExactly("c2.dolby.ac4.decoder")
    }

    @Test
    fun fallbackToExtensionRenderer_rejectsMissingOrNonAudioFormats() {
        assertThat(
            AudioDecoderPolicy.fallbackToExtensionRenderer("MediaCodecAudioRenderer", null) { true }
        ).isFalse()
        assertThat(
            AudioDecoderPolicy.fallbackToExtensionRenderer("MediaCodecVideoRenderer", MimeTypes.VIDEO_H264) { true }
        ).isFalse()
    }

    @Test
    fun fallbackToExtensionRenderer_jocFailureAlsoDivertsTheEac3DecoderMedia3WouldRetry() {
        val activated = AudioDecoderPolicy.fallbackToExtensionRenderer(
            "MediaCodecAudioRenderer", MimeTypes.AUDIO_E_AC3_JOC, extensionSupportsFormat = { true }
        )

        assertThat(activated).isTrue()
        for (mime in listOf(MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3)) {
            assertThat(
                AudioDecoderPolicy.selectPlatformDecoders(mime, listOf("c2.dolby.eac3.decoder"), AudioOutputMode.SYSTEM_DEFAULT)
            ).isEmpty()
        }
        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(
                MimeTypes.AUDIO_AC3, listOf("c2.dolby.ac3.decoder"), AudioOutputMode.SYSTEM_DEFAULT
            )
        ).containsExactly("c2.dolby.ac3.decoder")
    }

    @Test
    fun fallbackToExtensionRenderer_ignoresAudioTrackSinkAndResourceReclaimErrors() {
        val nonDecoderErrors = listOf(
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
        )
        val mp3Decoders = listOf("c2.android.mp3.decoder")

        for (code in nonDecoderErrors) {
            val activated = AudioDecoderPolicy.fallbackToExtensionRenderer(
                rendererName = "MediaCodecAudioRenderer",
                mimeType = MimeTypes.AUDIO_MPEG,
                errorCode = code,
                extensionSupportsFormat = { true }
            )
            assertThat(activated).isFalse()
        }

        assertThat(
            AudioDecoderPolicy.selectPlatformDecoders(
                MimeTypes.AUDIO_MPEG, mp3Decoders, AudioOutputMode.SYSTEM_DEFAULT
            )
        ).containsExactlyElementsIn(mp3Decoders)
    }

    @Test
    fun decoderFallbackCoordinator_recoversBeforeDownstreamListenersAndMatchesCopiedErrors() {
        val coordinator = DecoderFallbackCoordinator(extensionSupportsFormat = { true })
        val events = mutableListOf<String>()
        val listeners = mutableListOf<Player.Listener>()

        // Mirrors buildPlayer(): recovery listener registered first, before MusicService attaches.
        listeners += object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (coordinator.tryRecover(error) != null) {
                    events += "recover"
                }
            }
        }
        listeners += object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (coordinator.isRecoveringFrom(error)) return
                events += "skip"
            }
        }

        val error = ExoPlaybackException.createForRenderer(
            IllegalStateException("codec failed mid-stream"),
            "MediaCodecAudioRenderer",
            0,
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC).build(),
            androidx.media3.common.C.FORMAT_HANDLED,
            /* isRecoverable= */ false,
            PlaybackException.ERROR_CODE_DECODING_FAILED
        )
        listeners.forEach { it.onPlayerError(error) }

        assertThat(events).containsExactly("recover")
        assertThat(coordinator.isRecoveringFrom(error)).isTrue()
        // MediaController delivers a copy with matching errorCode and timestampMs.
        val controllerCopy = object : PlaybackException("copy", null, error.errorCode, Bundle(), error.timestampMs) {}
        assertThat(coordinator.isRecoveringFrom(controllerCopy)).isTrue()

        coordinator.clear()
        assertThat(coordinator.isRecoveringFrom(error)).isFalse()
    }

    @Test
    fun decoderFallbackCoordinator_doesNotSwallowAudioTrackErrors() {
        val coordinator = DecoderFallbackCoordinator(extensionSupportsFormat = { true })
        val sinkError = ExoPlaybackException.createForRenderer(
            IllegalStateException("audio track write failed"),
            "MediaCodecAudioRenderer",
            0,
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).build(),
            androidx.media3.common.C.FORMAT_HANDLED,
            /* isRecoverable= */ false,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        )

        assertThat(coordinator.tryRecover(sinkError)).isNull()
        assertThat(coordinator.isRecoveringFrom(sinkError)).isFalse()
    }

    @Test
    fun platformDecoderMimeTypes_fallsBackFromJocToEac3InMedia3Order() {
        assertThat(AudioDecoderPolicy.platformDecoderMimeTypes("AUDIO/EAC3-JOC"))
            .containsExactly(MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3).inOrder()
        assertThat(AudioDecoderPolicy.platformDecoderMimeTypes(MimeTypes.AUDIO_E_AC3))
            .containsExactly(MimeTypes.AUDIO_E_AC3)
        assertThat(AudioDecoderPolicy.platformDecoderMimeTypes(MimeTypes.AUDIO_AC3))
            .containsExactly(MimeTypes.AUDIO_AC3)
    }

    @ParameterizedTest
    @EnumSource(AudioOutputMode::class)
    fun selectPlatformDecoders_routesAlacToExtensionRenderer(outputMode: AudioOutputMode) {
        val decoders = listOf("c2.qti.alac.decoder", "c2.android.alac.decoder")

        val selected = AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_ALAC, decoders, outputMode)

        assertThat(selected).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(AudioOutputMode::class)
    fun selectPlatformDecoders_routesMidiToExtensionRenderer(outputMode: AudioOutputMode) {
        val decoders = listOf("platform-midi-decoder")

        val selected = AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_EXOPLAYER_MIDI, decoders, outputMode)

        assertThat(selected).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(AudioOutputMode::class)
    fun selectPlatformDecoders_preservesMedia3OrderForCoreFormats(outputMode: AudioOutputMode) {
        val decoders = listOf("c2.android.aac.decoder", "c2.qti.aac.decoder")

        val selected = AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_AAC, decoders, outputMode)

        assertThat(selected).containsExactlyElementsIn(decoders).inOrder()
    }

    @Test
    fun selectPlatformDecoders_routesFlacToExtensionRendererForFloatOutput() {
        val decoders = listOf("c2.qti.flac.decoder", "c2.android.flac.decoder")

        val selected = AudioDecoderPolicy.selectPlatformDecoders(
            MimeTypes.AUDIO_FLAC, decoders, AudioOutputMode.PCM_FLOAT
        )

        assertThat(selected).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(value = AudioOutputMode::class, names = ["SYSTEM_DEFAULT", "DIRECT"])
    fun selectPlatformDecoders_preservesFlacDecodersForIntegerOutput(outputMode: AudioOutputMode) {
        val decoders = listOf("c2.qti.flac.decoder", "c2.android.flac.decoder")

        val selected = AudioDecoderPolicy.selectPlatformDecoders(MimeTypes.AUDIO_FLAC, decoders, outputMode)

        assertThat(selected).containsExactlyElementsIn(decoders).inOrder()
    }

    @Test
    fun selectPlatformDecoders_matchesFlacMimeTypeIgnoringCase() {
        val selected = AudioDecoderPolicy.selectPlatformDecoders(
            "AUDIO/FLAC", listOf("c2.qti.flac.decoder"), AudioOutputMode.PCM_FLOAT
        )

        assertThat(selected).isEmpty()
    }

    @Test
    fun isLikelyHardwareDecoder_marksSoftwareRenderersAsSoftware() {
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("OMX.google.aac.decoder")).isFalse()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.android.aac.decoder")).isFalse()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("ffmpegAudioRenderer")).isFalse()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("MidiRenderer(JSyn)")).isFalse()
        // An explicit ".sw." marker outranks the vendor prefix.
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.qti.alac.sw.decoder")).isFalse()
    }

    @Test
    fun isLikelyHardwareDecoder_marksVendorCodecsAsHardware() {
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.qti.aac.decoder")).isTrue()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.qti.flac.decoder")).isTrue()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("OMX.qcom.audio.decoder.aac")).isTrue()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.sec.aac.decoder")).isTrue()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.qti.alac.hw.decoder")).isTrue()
        assertThat(AudioDecoderPolicy.isLikelyHardwareDecoder("c2.dolby.eac3.decoder")).isTrue()
    }

    private fun audioTracks(vararg support: Int): Tracks = Tracks(
        support.map { capability ->
            Tracks.Group(
                TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()),
                false,
                intArrayOf(capability),
                booleanArrayOf(capability != C.FORMAT_UNSUPPORTED_SUBTYPE)
            )
        }
    )

    @Test
    fun hasUnsupportedAudio_trackExceedingAdvertisedCapabilitiesStillHasADecoder() {
        // PixelPlayerOSS#293: Media3 selects and plays FORMAT_EXCEEDS_CAPABILITIES tracks, so they
        // must not be reported as having no decoder.
        assertThat(
            AudioDecoderPolicy.hasUnsupportedAudio(audioTracks(C.FORMAT_EXCEEDS_CAPABILITIES))
        ).isFalse()
    }

    @Test
    fun hasUnsupportedAudio_trackWithNoDecoderIsUnsupported() {
        assertThat(
            AudioDecoderPolicy.hasUnsupportedAudio(audioTracks(C.FORMAT_UNSUPPORTED_SUBTYPE))
        ).isTrue()
        assertThat(
            AudioDecoderPolicy.hasUnsupportedAudio(audioTracks(C.FORMAT_UNSUPPORTED_TYPE))
        ).isTrue()
    }

    @Test
    fun hasUnsupportedAudio_handledTrackAndEmptyTracksAreNotUnsupported() {
        assertThat(AudioDecoderPolicy.hasUnsupportedAudio(audioTracks(C.FORMAT_HANDLED))).isFalse()
        assertThat(AudioDecoderPolicy.hasUnsupportedAudio(Tracks.EMPTY)).isFalse()
    }
}
