package com.pixel.player.desktop.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** One playable song of the library. [id] is stable across scans of the same file. */
@Immutable
@Serializable
data class Track(
    val id: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val albumId: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val genre: String,
    val durationMs: Long,
    val format: AudioFormat,
    val replayGainTrackDb: Float?,
    val replayGainAlbumDb: Float?,
    val addedAtMs: Long,
    val hasCover: Boolean,
)

/** What the audio quality chip shows. [bitDepth] is 0 for lossy codecs, [bitrateKbps] 0 if unknown. */
@Immutable
@Serializable
data class AudioFormat(
    val codec: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val channels: Int,
)

@Immutable
data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val year: Int,
    val trackCount: Int,
    val durationMs: Long,
    /** A track whose embedded cover stands for the album. */
    val coverTrackId: Long?,
)

@Immutable
data class Artist(val name: String, val trackCount: Int, val albumCount: Int, val coverTrackId: Long?)
