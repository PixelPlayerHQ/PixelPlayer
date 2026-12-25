package com.pixel.player.data.model

import java.util.Base64
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
data class QueueItem(
    /** The player's id for the song, which is not a number for files opened from other apps. */
    val mediaId: String,
    val albumArtUri: String? = null,
    val title: String = "",
    val artist: String = "",
)

@Serializable
data class WidgetThemeColors(
    val lightSurfaceContainer: Int,
    val lightSurfaceContainerLowest: Int = 0,
    val lightSurfaceContainerLow: Int = 0,
    val lightSurfaceContainerHigh: Int = 0,
    val lightSurfaceContainerHighest: Int = 0,
    val lightTitle: Int,
    val lightArtist: Int,
    val lightPlayPauseBackground: Int,
    val lightPlayPauseIcon: Int,
    val lightPrevNextBackground: Int,
    val lightPrevNextIcon: Int,

    val darkSurfaceContainer: Int,
    val darkSurfaceContainerLowest: Int = 0,
    val darkSurfaceContainerLow: Int = 0,
    val darkSurfaceContainerHigh: Int = 0,
    val darkSurfaceContainerHighest: Int = 0,
    val darkTitle: Int,
    val darkArtist: Int,
    val darkPlayPauseBackground: Int,
    val darkPlayPauseIcon: Int,
    val darkPrevNextBackground: Int,
    val darkPrevNextIcon: Int
)

/** The player as the widgets show it. */
@Serializable
data class PlayerInfo(
    val mediaId: String = "",
    val songTitle: String = "",
    val artistName: String = "",
    val isPlaying: Boolean = false,
    /** The encoded cover, small enough for a widget. */
    @Serializable(with = Base64ByteArraySerializer::class)
    val albumArt: ByteArray? = null,
    val isFavorite: Boolean = false,
    val queue: List<QueueItem> = emptyList(),
    /** Null for the system's colors. */
    val themeColors: WidgetThemeColors? = null,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlayerInfo) return false
        return mediaId == other.mediaId &&
            songTitle == other.songTitle &&
            artistName == other.artistName &&
            isPlaying == other.isPlaying &&
            isFavorite == other.isFavorite &&
            queue == other.queue &&
            themeColors == other.themeColors &&
            isShuffleEnabled == other.isShuffleEnabled &&
            repeatMode == other.repeatMode &&
            albumArt.contentEquals(other.albumArt)
    }

    override fun hashCode(): Int {
        var result = mediaId.hashCode()
        result = 31 * result + songTitle.hashCode()
        result = 31 * result + artistName.hashCode()
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + albumArt.contentHashCode()
        result = 31 * result + isFavorite.hashCode()
        result = 31 * result + queue.hashCode()
        result = 31 * result + (themeColors?.hashCode() ?: 0)
        result = 31 * result + isShuffleEnabled.hashCode()
        result = 31 * result + repeatMode
        return result
    }
}

/** JSON writes a byte array as a list of numbers, almost four times its size. */
internal object Base64ByteArraySerializer : KSerializer<ByteArray> {
    override val descriptor = PrimitiveSerialDescriptor("Base64ByteArray", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ByteArray) =
        encoder.encodeString(Base64.getEncoder().encodeToString(value))

    override fun deserialize(decoder: Decoder): ByteArray = try {
        Base64.getDecoder().decode(decoder.decodeString())
    } catch (e: IllegalArgumentException) {
        throw SerializationException("Not Base64", e)
    }
}
