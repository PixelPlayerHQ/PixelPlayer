package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlaybackAudioMetadataResolverTest {
    private val resolver = PlaybackAudioMetadataResolver()

    private fun audioTracks(mimeType: String, bitrate: Int, sampleRate: Int): Tracks = Tracks(
        listOf(
            Tracks.Group(
                TrackGroup(
                    Format.Builder()
                        .setSampleMimeType(mimeType)
                        .setAverageBitrate(bitrate)
                        .setSampleRate(sampleRate)
                        .build()
                ),
                false,
                intArrayOf(C.FORMAT_HANDLED),
                booleanArrayOf(true)
            )
        )
    )

    private val flacTracks = audioTracks(MimeTypes.AUDIO_FLAC, 1_046_000, 44_100)
    private val aacTracks = audioTracks(MimeTypes.AUDIO_AAC, 127_000, 48_000)

    @Test
    fun previousItemTracksAreNotLabelledWithTheNextItem() {
        resolver.onTracksReported("flac")
        val flac = resolver.resolve("flac", flacTracks, PlaybackAudioMetadata())

        // Skipped to "aac", but the controller still exposes the FLAC tracks.
        val beforeTracks = resolver.resolve("aac", flacTracks, flac)

        assertThat(beforeTracks).isEqualTo(PlaybackAudioMetadata(mediaId = "aac"))
    }

    @Test
    fun reportedTracksDescribeTheCurrentItem() {
        resolver.onTracksReported("flac")
        val flac = resolver.resolve("flac", flacTracks, PlaybackAudioMetadata())
        resolver.onTracksReported("aac")

        val aac = resolver.resolve("aac", aacTracks, flac)

        assertThat(aac.mimeType).isEqualTo(MimeTypes.AUDIO_AAC)
        assertThat(aac.bitrate).isEqualTo(127_000)
        assertThat(aac.sampleRate).isEqualTo(48_000)
    }

    @Test
    fun switchingBackShowsTheFirstTrackAgainNotTheSecond() {
        resolver.onTracksReported("flac")
        var metadata = resolver.resolve("flac", flacTracks, PlaybackAudioMetadata())
        resolver.onTracksReported("aac")
        metadata = resolver.resolve("aac", aacTracks, metadata)

        // Back to "flac": a refresh before its tracks arrive, then the tracks themselves.
        metadata = resolver.resolve("flac", aacTracks, PlaybackAudioMetadata(mediaId = "flac"))
        resolver.onTracksReported("flac")
        metadata = resolver.resolve("flac", flacTracks, metadata)

        assertThat(metadata.mimeType).isEqualTo(MimeTypes.AUDIO_FLAC)
        assertThat(metadata.bitrate).isEqualTo(1_046_000)
    }

    @Test
    fun aLaterRefreshKeepsFieldsTheReportedTracksAlreadyGave() {
        resolver.onTracksReported("flac")
        val flac = resolver.resolve("flac", flacTracks, PlaybackAudioMetadata())

        val refreshed = resolver.resolve("flac", Tracks.EMPTY, flac)

        assertThat(refreshed).isEqualTo(flac)
    }

    @Test
    fun resetForgetsWhichItemTheTracksBelongTo() {
        resolver.onTracksReported("flac")
        resolver.reset()

        val metadata = resolver.resolve("flac", flacTracks, PlaybackAudioMetadata())

        assertThat(metadata).isEqualTo(PlaybackAudioMetadata(mediaId = "flac"))
    }
}
