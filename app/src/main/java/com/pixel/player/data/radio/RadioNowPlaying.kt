package com.pixel.player.data.radio

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame

/** What a live stream says it is playing right now. */
data class RadioTrack(val title: String, val artist: String?)

/** What stream metadata says about the playing song: the [track], or null for a song without a title. */
data class RadioAnnouncement(val track: RadioTrack?)

/**
 * Live "now playing" for radio stations: reads ICY `StreamTitle` (Shoutcast/Icecast) and ID3
 * title/artist frames (HLS) and turns them into the title and artist the player, the
 * notification and connected controllers show.
 */
@OptIn(UnstableApi::class)
object RadioNowPlaying {
    private val SEPARATORS = listOf(" - ", " – ", " — ")
    private const val EXTRA_STATION_DESCRIPTION = "com.pixel.player.radio.DESCRIPTION"

    /**
     * Splits an ICY `StreamTitle`. Most stations send `Artist - Title`; anything without a
     * separator is a title on its own. Blank titles, dash-only placeholders and the station
     * repeating its own name mean nothing is announced.
     */
    fun parseStreamTitle(raw: String?, stationName: String? = null): RadioTrack? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.all { it == '-' || it == '–' || it == '—' || it.isWhitespace() }) return null
        if (stationName != null && text.equals(stationName.trim(), ignoreCase = true)) return null
        // Padding finds a separator at either end too ("- Title", "Artist -").
        val padded = " $text "
        for (separator in SEPARATORS) {
            val index = padded.indexOf(separator)
            if (index < 0) continue
            val artist = padded.substring(0, index).trim()
            val title = padded.substring(index + separator.length).trim()
            return when {
                artist.isNotEmpty() && title.isNotEmpty() -> RadioTrack(title = title, artist = artist)
                title.isNotEmpty() -> RadioTrack(title = title, artist = null)
                else -> RadioTrack(title = artist, artist = null)
            }
        }
        return RadioTrack(title = text, artist = null)
    }

    /**
     * What [metadata] announces, or null when it says nothing about the song. HLS streams put ID3
     * tags with only a timestamp at every segment, and the announced song plays on through those.
     */
    fun announcementFrom(metadata: Metadata, stationName: String?): RadioAnnouncement? {
        var id3Title: String? = null
        var id3Artist: String? = null
        for (index in 0 until metadata.length()) {
            when (val entry = metadata.get(index)) {
                is IcyInfo -> if (entry.title != null) {
                    return RadioAnnouncement(parseStreamTitle(entry.title, stationName))
                }
                is TextInformationFrame -> when (entry.id) {
                    "TIT2" -> id3Title = entry.values.firstOrNull()?.trim().orEmpty()
                    "TPE1" -> id3Artist = entry.values.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
        }
        val title = id3Title ?: return null
        val track = if (id3Artist == null || title.isEmpty()) {
            parseStreamTitle(title, stationName)
        } else {
            RadioTrack(title, id3Artist)
        }
        return RadioAnnouncement(track)
    }

    /**
     * [item] showing [track], or null when it already does. The station name stays the album
     * so lists and the queue can still name the station; without a track the station's own
     * title and description come back.
     */
    fun itemWithTrack(item: MediaItem, track: RadioTrack?): MediaItem? {
        val metadata = item.mediaMetadata
        val stationName = metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val description = metadata.extras?.getString(EXTRA_STATION_DESCRIPTION)
            ?: metadata.artist?.toString()
            ?: stationName
        val title = track?.title ?: stationName
        val artist = when {
            track == null -> description
            track.artist != null -> track.artist
            else -> stationName
        }
        if (metadata.title?.toString() == title && metadata.artist?.toString() == artist) return null
        val extras = Bundle(metadata.extras ?: Bundle()).apply {
            putString(EXTRA_STATION_DESCRIPTION, description)
        }
        return item.buildUpon()
            .setMediaMetadata(
                metadata.buildUpon()
                    .setTitle(title)
                    .setArtist(artist)
                    .setStation(stationName)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
