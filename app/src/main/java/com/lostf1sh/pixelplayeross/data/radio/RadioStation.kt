package com.lostf1sh.pixelplayeross.data.radio

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * An internet radio station from the Radio Browser directory.
 *
 * Also the stored form of favorite and recently played stations, so every field names its key
 * explicitly and new fields need a default.
 */
@Immutable
@Serializable
data class RadioStation(
    @SerialName("uuid") val uuid: String,
    @SerialName("name") val name: String,
    /** The stream to play: Radio Browser's resolved URL when it has one (playlists already unpacked). */
    @SerialName("streamUrl") val streamUrl: String,
    @SerialName("homepage") val homepage: String? = null,
    @SerialName("favicon") val favicon: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("country") val country: String? = null,
    /** ISO 3166-1 alpha-2, upper case. */
    @SerialName("countryCode") val countryCode: String? = null,
    @SerialName("language") val language: String? = null,
    /** Codec as reported by Radio Browser's stream check, e.g. `MP3`, `AAC+`, `OGG`. */
    @SerialName("codec") val codec: String? = null,
    @SerialName("bitrate") val bitrateKbps: Int = 0,
    @SerialName("hls") val isHls: Boolean = false,
    @SerialName("votes") val votes: Int = 0,
    @SerialName("clicks") val clickCount: Int = 0,
    @SerialName("trend") val clickTrend: Int = 0,
)

/** A genre tag with the number of stations carrying it. */
@Immutable
data class RadioTag(val name: String, val stationCount: Int)

/** A country with the number of stations in it. */
@Immutable
data class RadioCountry(val code: String, val name: String, val stationCount: Int)
