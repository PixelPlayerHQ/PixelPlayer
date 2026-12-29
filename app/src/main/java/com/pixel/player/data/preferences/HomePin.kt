package com.pixel.player.data.preferences

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Only the library identity is stored. The title, cover and playback data stay live. */
@Serializable
sealed interface HomePin {
    @Serializable
    @SerialName("song")
    data class Song(val id: String) : HomePin

    @Serializable
    @SerialName("album")
    data class Album(val id: Long) : HomePin

    @Serializable
    @SerialName("playlist")
    data class Playlist(val id: String) : HomePin
}
