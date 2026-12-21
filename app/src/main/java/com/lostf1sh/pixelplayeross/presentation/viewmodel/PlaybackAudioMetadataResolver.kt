package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

/**
 * Builds the player file info (codec, bitrate, sample rate) from the selected audio track.
 *
 * A MediaController can announce the next item while it still exposes the previous item's
 * tracks: a skip lands before the new item's tracks are reported, and a crossfade swaps the
 * session player. Tracks therefore describe an item only once they were reported while that item
 * was current; until then the previous item's codec and bitrate must not be labelled with the new
 * media id.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackAudioMetadataResolver {
    private var tracksMediaId: String? = null

    /**
     * The player's tracks were reported (a tracks-changed event, or a fresh controller snapshot)
     * while [mediaId] was the current item, so they belong to it.
     */
    fun onTracksReported(mediaId: String?) {
        tracksMediaId = mediaId
    }

    fun reset() {
        tracksMediaId = null
    }

    fun resolve(
        mediaId: String,
        tracks: Tracks,
        current: PlaybackAudioMetadata
    ): PlaybackAudioMetadata {
        val format = if (tracksMediaId == mediaId) tracks.selectedAudioFormat() else null
        val known = current.takeIf { it.mediaId == mediaId }
        return PlaybackAudioMetadata(
            mediaId = mediaId,
            mimeType = format?.sampleMimeType ?: format?.containerMimeType ?: known?.mimeType,
            bitrate = format?.bitrate?.takeIf { it > 0 } ?: known?.bitrate,
            sampleRate = format?.sampleRate?.takeIf { it > 0 } ?: known?.sampleRate,
            channelCount = format?.channelCount?.takeIf { it > 0 } ?: known?.channelCount,
            bitDepth = format?.pcmEncoding?.let(::bitDepthOf) ?: known?.bitDepth
        )
    }

    private fun Tracks.selectedAudioFormat(): Format? {
        for (group in groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (index in 0 until group.length) {
                if (group.isTrackSelected(index)) return group.getTrackFormat(index)
            }
        }
        return null
    }

    private fun bitDepthOf(pcmEncoding: Int): Int? = when (pcmEncoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
        else -> null
    }
}
