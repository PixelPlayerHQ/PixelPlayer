package com.pixel.player.data.radio

import androidx.media3.common.MimeTypes
import com.pixel.player.data.model.Song

/**
 * How a live station travels through the player: as a [Song] whose id starts with [ID_PREFIX]
 * and whose content URI is the stream URL.
 *
 * The prefix is what keeps a station out of library features. Station ids are never numeric
 * library ids, so favorites, playlists, ListenBrainz and Navidrome lookups find nothing for them;
 * listening stats, Keep playing, lyrics and the audio file probe check [isStation] explicitly.
 * The id survives the queue snapshot, so a restored station is still recognised as live.
 */
object RadioStationMedia {
    const val ID_PREFIX = "radio:"

    fun mediaId(uuid: String): String = ID_PREFIX + uuid

    fun isStation(mediaId: String?): Boolean = mediaId != null && mediaId.startsWith(ID_PREFIX)

    fun stationUuid(mediaId: String?): String? =
        mediaId?.takeIf(::isStation)?.removePrefix(ID_PREFIX)?.takeIf { it.isNotEmpty() }

    /** Listening stats, play counts and scrobbles are for library songs, not live streams. */
    fun countsTowardListeningStats(mediaId: String?): Boolean = !isStation(mediaId)

    /**
     * The station as a playable [Song]. Title and album are the station name; the artist line
     * describes the station until the stream announces what it plays. HLS streams carry their
     * MIME type because their URL does not always end in `.m3u8`; other streams are sniffed.
     */
    fun toSong(station: RadioStation): Song = Song(
        id = mediaId(station.uuid),
        title = station.name,
        artist = describe(station),
        artistId = -1L,
        album = station.name,
        albumId = -1L,
        path = "",
        contentUriString = station.streamUrl,
        albumArtUriString = station.favicon,
        duration = 0L,
        genre = station.tags.firstOrNull(),
        mimeType = if (station.isHls) MimeTypes.APPLICATION_M3U8 else null,
        bitrate = station.bitrateKbps.takeIf { it > 0 }?.let { it * 1000 },
        sampleRate = null,
    )

    /**
     * Short description of a station: country and the first genres, e.g. `Germany · jazz, swing`.
     * [country] replaces the directory's English name of it.
     */
    fun describe(station: RadioStation, country: String? = station.country): String {
        val genres = station.tags.take(2).joinToString(", ")
        return listOfNotNull(country, genres.takeIf { it.isNotEmpty() })
            .joinToString(" · ")
            .ifEmpty { station.name }
    }

    /** [song] with the title and artist the stream currently announces; [song] itself when unchanged. */
    fun withNowPlaying(song: Song, title: String, artist: String): Song =
        if (song.title == title && song.artist == artist) song else song.copy(title = title, artist = artist)
}
