package com.pixel.player.data.network.jellyfin

import com.pixel.player.data.jellyfin.model.JellyfinAlbum
import com.pixel.player.data.jellyfin.model.JellyfinArtist
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.jellyfin.model.JellyfinLyricCue
import com.pixel.player.data.jellyfin.model.JellyfinLyricLine
import com.pixel.player.data.jellyfin.model.JellyfinLyrics
import com.pixel.player.data.jellyfin.model.JellyfinPlaylist
import com.pixel.player.data.jellyfin.model.JellyfinSong
import com.pixel.player.utils.GenreParser
import org.json.JSONObject
import timber.log.Timber

/**
 * Parser for Jellyfin API JSON responses.
 * Converts JSON objects to Jellyfin data models.
 */
object JellyfinResponseParser {

    private const val TAG = "JellyfinParser"

    fun parseSong(json: JSONObject): JellyfinSong {
        val artistNames = buildList {
            json.optJSONArray("Artists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i)?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        val albumArtist = json.optString("AlbumArtist").takeIf { it.isNotBlank() }
        val albumArtistNames = buildList {
            json.optJSONArray("AlbumArtists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.optString("Name")?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        val artist = artistNames.joinToString(", ").ifBlank {
            albumArtist ?: "Unknown Artist"
        }

        val artistIds = buildList {
            json.optJSONArray("ArtistItems")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.optString("Id")?.let { add(it) }
                }
            }
        }

        val genres = buildList {
            json.optJSONArray("Genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i)?.let { add(it) }
                }
            }
        }

        val mediaSources = json.optJSONArray("MediaSources")
        val firstSource = mediaSources?.optJSONObject(0)

        val userData = json.optJSONObject("UserData")

        return JellyfinSong(
            id = json.optString("Id", ""),
            title = json.optString("Name", "Unknown Title"),
            artist = artist,
            artistId = artistIds.firstOrNull(),
            albumArtist = albumArtist,
            album = json.optString("Album", "Unknown Album"),
            albumId = json.optString("AlbumId").takeIf { it.isNotBlank() },
            duration = (json.optLong("RunTimeTicks", 0L) / 10_000),
            trackNumber = json.optInt("IndexNumber", 0),
            discNumber = json.optInt("ParentIndexNumber", 0),
            year = json.optInt("ProductionYear", 0),
            genre = GenreParser.joinValues(genres),
            bitRate = firstSource?.optInt("Bitrate")?.let { it / 1000 },
            contentType = firstSource?.optString("Container")?.let { containerToMimeType(it) },
            path = firstSource?.optString("Path", "") ?: json.optString("Path", ""),
            size = firstSource?.optLong("Size"),
            playCount = userData?.optInt("PlayCount", 0) ?: 0,
            isFavorite = userData?.optBoolean("IsFavorite", false) ?: false,
            dateAdded = parseTimestamp(json.optString("DateCreated")),
            artists = artistNames,
            albumArtists = albumArtistNames,
            replayGainTrackDb = json.optGainOrNull("NormalizationGain"),
            replayGainAlbumDb = json.optGainOrNull("AlbumNormalizationGain")
        )
    }

    private fun JSONObject.optGainOrNull(key: String): Float? =
        optDouble(key).toFloat().takeIf { it.isFinite() }

    fun parseSongs(jsonArray: List<JSONObject>): List<JellyfinSong> {
        return jsonArray.mapNotNull { json ->
            try {
                parseSong(json)
            } catch (e: Exception) {
                Timber.w(e, "$TAG: Failed to parse song")
                null
            }
        }
    }

    fun parseAlbum(json: JSONObject): JellyfinAlbum {
        val genres = buildList {
            json.optJSONArray("Genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i)?.let { add(it) }
                }
            }
        }

        return JellyfinAlbum(
            id = json.optString("Id", ""),
            name = json.optString("Name", "Unknown Album"),
            artist = json.optString("AlbumArtist", "Unknown Artist"),
            artistId = json.optJSONArray("ArtistItems")?.optJSONObject(0)?.optString("Id"),
            songCount = json.optInt("ChildCount", json.optInt("SongCount", 0)),
            duration = (json.optLong("RunTimeTicks", 0L) / 10_000),
            year = json.optInt("ProductionYear", 0),
            genre = GenreParser.joinValues(genres)
        )
    }

    fun parseAlbums(jsonArray: List<JSONObject>): List<JellyfinAlbum> {
        return jsonArray.map { parseAlbum(it) }
    }

    fun parseArtist(json: JSONObject): JellyfinArtist {
        return JellyfinArtist(
            id = json.optString("Id", ""),
            name = json.optString("Name", "Unknown Artist"),
            albumCount = json.optInt("AlbumCount", 0)
        )
    }

    fun parseArtists(jsonArray: List<JSONObject>): List<JellyfinArtist> {
        return jsonArray.map { parseArtist(it) }
    }

    fun parseLibrary(json: JSONObject): JellyfinLibrary {
        return JellyfinLibrary(
            id = json.optString("Id", ""),
            name = json.optString("Name", "Unknown Library"),
            collectionType = json.optString("CollectionType").takeIf { it.isNotBlank() }
        )
    }

    fun parseLibraries(jsonArray: List<JSONObject>): List<JellyfinLibrary> {
        return jsonArray.map { parseLibrary(it) }
    }

    fun parsePlaylist(json: JSONObject): JellyfinPlaylist {
        return JellyfinPlaylist(
            id = json.optString("Id", ""),
            name = json.optString("Name", "Unknown Playlist"),
            songCount = json.optInt("ChildCount", json.optInt("SongCount", 0)),
            duration = (json.optLong("RunTimeTicks", 0L) / 10_000),
            created = parseTimestamp(json.optString("DateCreated")),
            changed = parseTimestamp(json.optString("DateLastMediaAdded",
                json.optString("DateCreated")))
        )
    }

    fun parsePlaylists(jsonArray: List<JSONObject>): List<JellyfinPlaylist> {
        return jsonArray.map { parsePlaylist(it) }
    }

    /**
     * Whether a playlist item can hold audio.
     *
     * Since Jellyfin 10.10 playlists can hold mixed content, so audio playlists are frequently
     * reported with an empty or `Unknown` MediaType. Only playlists that explicitly declare
     * another media type are rejected.
     */
    fun isAudioPlaylist(json: JSONObject): Boolean {
        val mediaType = json.optString("MediaType").takeIf { it.isNotBlank() } ?: return true
        return mediaType.equals("Audio", ignoreCase = true) ||
            mediaType.equals("Unknown", ignoreCase = true)
    }

    /**
     * Whether a playlist child is a track.
     *
     * Playlists kept by [isAudioPlaylist] may still hold mixed content, and every real media item
     * carries a concrete MediaType, so anything that does not declare itself audio is skipped
     * rather than persisted as a song.
     */
    fun isAudioItem(json: JSONObject): Boolean {
        return json.optString("MediaType").equals("Audio", ignoreCase = true) ||
            json.optString("Type").equals("Audio", ignoreCase = true)
    }

    /** A `LyricDto` from `/Audio/{itemId}/Lyrics`; Jellyfin sends times in 100 ns ticks. */
    fun parseLyrics(json: JSONObject): JellyfinLyrics {
        val metadata = json.optJSONObject("Metadata")
        val lyrics = json.optJSONArray("Lyrics")
        val lines = (0 until (lyrics?.length() ?: 0)).mapNotNull { index ->
            val line = lyrics?.optJSONObject(index) ?: return@mapNotNull null
            val cues = line.optJSONArray("Cues")
            JellyfinLyricLine(
                text = line.optString("Text", ""),
                startMs = line.optTicksAsMs("Start"),
                cues = (0 until (cues?.length() ?: 0)).mapNotNull { cueIndex ->
                    val cue = cues?.optJSONObject(cueIndex) ?: return@mapNotNull null
                    JellyfinLyricCue(
                        position = cue.optInt("Position", 0),
                        endPosition = cue.optInt("EndPosition", 0),
                        startMs = cue.optTicksAsMs("Start") ?: return@mapNotNull null,
                        endMs = cue.optTicksAsMs("End")
                    )
                }
            )
        }
        return JellyfinLyrics(
            lines = lines,
            offsetMs = metadata?.optTicksAsMs("Offset") ?: 0L,
            isSynced = metadata?.takeIf { it.has("IsSynced") && !it.isNull("IsSynced") }?.optBoolean("IsSynced")
        )
    }

    private fun JSONObject.optTicksAsMs(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) / TICKS_PER_MS else null

    private const val TICKS_PER_MS = 10_000L

    private fun containerToMimeType(container: String?): String? {
        if (container.isNullOrBlank()) return null
        return when (container.lowercase()) {
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "ogg", "oga" -> "audio/ogg"
            "m4a", "mp4", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "wma" -> "audio/x-ms-wma"
            "opus" -> "audio/opus"
            "webm" -> "audio/webm"
            else -> "audio/$container"
        }
    }

    private fun parseTimestamp(timestamp: String?): Long {
        if (timestamp.isNullOrBlank()) return 0L
        return try {
            java.time.OffsetDateTime.parse(timestamp).toInstant().toEpochMilli()
        } catch (e: Exception) {
            try {
                java.time.LocalDateTime.parse(timestamp.substringBefore('.'))
                    .atZone(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            } catch (e2: Exception) {
                Timber.w(e2, "$TAG: Failed to parse timestamp: $timestamp")
                0L
            }
        }
    }
}
