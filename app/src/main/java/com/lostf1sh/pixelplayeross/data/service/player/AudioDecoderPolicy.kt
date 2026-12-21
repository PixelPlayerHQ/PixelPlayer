package com.lostf1sh.pixelplayeross.data.service.player

import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import com.lostf1sh.pixelplayeross.data.model.AudioOutputMode
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

@androidx.annotation.OptIn(UnstableApi::class)
internal object AudioDecoderPolicy {
    private const val AUDIO_MIDI = "audio/midi"

    /**
     * Never decoded by MediaCodec. ALAC goes to FFmpeg because vendor ALAC decoders are unstable
     * on the playback path: `c2.qti.alac.sw.decoder` and `c2.qti.alac.hw.decoder` both abort with
     * MediaCodec error `0x80000000` on their first render (CPH2653, Android 16), after reaching
     * STARTED, so Media3's decoder fallback never gets a chance to rescue them.
     */
    private val extensionOnlyMimeTypes = setOf(
        MimeTypes.AUDIO_ALAC,
        MimeTypes.AUDIO_EXOPLAYER_MIDI,
        AUDIO_MIDI
    )

    /**
     * Lower-cased MIME types whose platform decoder failed mid-stream in this process. Media3's
     * decoder fallback only covers codecs that fail to initialize; one that starts and then errors
     * stops playback instead, so players built afterwards hand these formats to FFmpeg.
     */
    private val runtimeExtensionFallbackMimeTypes = ConcurrentHashMap.newKeySet<String>()

    /**
     * Error codes that point to a broken platform decoder rather than a transient AudioTrack,
     * offload-sink, or codec-resource preemption failure.
     */
    private val RECOVERABLE_DECODER_ERROR_CODES = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )

    /**
     * True when the item exposes audio but no audio track can be decoded by any renderer
     * (FFmpeg included), so ExoPlayer would advance a silent clock.
     *
     * A track reported as [C.FORMAT_EXCEEDS_CAPABILITIES] does have a decoder: its sample
     * rate, channel count or codec profile merely exceeds what that decoder advertises.
     * Media3's track selector still selects such a track when nothing better exists
     * (`exceedRendererCapabilitiesIfNecessary` defaults to true) and it commonly plays, so
     * it must not trigger the "no decoder" warning or pause playback (PixelPlayerOSS#293).
     * [Tracks.Group.isTrackSupported] without the flag only accepts
     * [C.FORMAT_HANDLED], which misreports those playable tracks as undecodable.
     */
    fun hasUnsupportedAudio(tracks: Tracks): Boolean {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        return audio.isNotEmpty() && audio.none { group ->
            (0 until group.length).any { group.isTrackSupported(it, true) }
        }
    }

    fun shouldUseExtensionRenderer(mimeType: String, outputMode: AudioOutputMode): Boolean {
        // Some platform FLAC decoders produce corrupt audio when Media3 requests PCM_FLOAT
        // (reported on the Galaxy S25 Ultra, issue #122). FFmpeg can decode FLAC directly to
        // float PCM without that platform negotiation. Keep the normal decoder order in the
        // integer output modes, where the reporter confirmed playback works.
        return (outputMode.usesFloatOutput && MimeTypes.AUDIO_FLAC.equals(mimeType, ignoreCase = true)) ||
            extensionOnlyMimeTypes.any { it.equals(mimeType, ignoreCase = true) } ||
            mimeType.lowercase(Locale.US) in runtimeExtensionFallbackMimeTypes
    }

    fun <T> selectPlatformDecoders(
        mimeType: String,
        decoderInfos: List<T>,
        outputMode: AudioOutputMode
    ): List<T> {
        return if (shouldUseExtensionRenderer(mimeType, outputMode)) {
            emptyList()
        } else {
            decoderInfos
        }
    }

    /**
     * MIME types whose platform decoders Media3 tries for [mimeType], in its order. A plain
     * E-AC-3 decoder plays the channel-based audio of an E-AC-3 JOC stream, without Atmos.
     */
    fun platformDecoderMimeTypes(mimeType: String): List<String> =
        if (MimeTypes.AUDIO_E_AC3_JOC.equals(mimeType, ignoreCase = true)) {
            listOf(MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3)
        } else {
            listOf(mimeType)
        }

    /**
     * Moves [mimeType] off MediaCodec for the rest of the process after the platform renderer
     * named [rendererName] failed on it, so a rebuilt player decodes it with FFmpeg. Covers every
     * platform decoder Media3 would retry for the format, since any of them may be the broken one.
     *
     * Returns true when the fallback was newly activated, i.e. a rebuild is worth attempting;
     * false when FFmpeg cannot decode the format, the failing renderer was not MediaCodec, or the
     * fallback was already active (FFmpeg itself failed).
     */
    fun fallbackToExtensionRenderer(
        rendererName: String?,
        mimeType: String?,
        errorCode: Int = PlaybackException.ERROR_CODE_DECODING_FAILED,
        extensionSupportsFormat: (String) -> Boolean = FfmpegLibrary::supportsFormat
    ): Boolean {
        if (errorCode !in RECOVERABLE_DECODER_ERROR_CODES) return false
        if (mimeType == null || !MimeTypes.isAudio(mimeType)) return false
        if (rendererName?.contains("MediaCodec", ignoreCase = true) != true) return false
        if (!extensionSupportsFormat(mimeType)) return false
        var activated = false
        for (platformMimeType in platformDecoderMimeTypes(mimeType)) {
            activated = runtimeExtensionFallbackMimeTypes.add(platformMimeType.lowercase(Locale.US)) || activated
        }
        return activated
    }

    @VisibleForTesting
    internal fun clearRuntimeFallbacks() {
        runtimeExtensionFallbackMimeTypes.clear()
    }

    fun isLikelyHardwareDecoder(decoderName: String): Boolean {
        val normalized = decoderName.lowercase(Locale.US)
        val knownSoftwareTokens = listOf(
            "omx.google.",
            "c2.android.",
            // Vendors ship both variants of a codec and mark them explicitly, e.g.
            // c2.qti.alac.sw.decoder next to c2.qti.alac.hw.decoder. The ".sw." marker wins
            // over the vendor prefixes below, which would otherwise call both hardware.
            ".sw.",
            "ffmpeg",
            "midi",
            "jsyn",
            "libgav1",
            "dav1d"
        )
        if (knownSoftwareTokens.any(normalized::contains)) return false

        return normalized.startsWith("omx.") ||
            normalized.startsWith("c2.") ||
            normalized.contains(".qti.") ||
            normalized.contains(".qcom.") ||
            normalized.contains(".sec.") ||
            normalized.contains(".mtk.") ||
            normalized.contains(".exynos.") ||
            normalized.contains(".dolby.")
    }
}
