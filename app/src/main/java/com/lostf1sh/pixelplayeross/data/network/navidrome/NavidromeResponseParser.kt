package com.lostf1sh.pixelplayeross.data.network.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAlbum
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeArtist
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeArtistRef
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromePlaylist
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeReplayGain
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.utils.GenreParser
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Parser for Subsonic API JSON responses.
 * Converts JSON objects to Navidrome data models.
 */
object NavidromeResponseParser {

    private const val TAG = "NavidromeParser"

    /**
     * Parse a music folder from JSON.
     */
    fun parseMusicFolder(json: JSONObject): NavidromeMusicFolder {
        return NavidromeMusicFolder(
            id = json.optString("id", ""),
            name = json.optString("name", "Unknown Folder")
        )
    }

    fun parseMusicFolders(jsonArray: List<JSONObject>): List<NavidromeMusicFolder> {
        return jsonArray.map { parseMusicFolder(it) }
    }

    /**
     * Parse an artist from JSON (ArtistID3 format).
     */
    fun parseArtist(json: JSONObject): NavidromeArtist {
        return NavidromeArtist(
            id = json.optString("id", ""),
            name = json.optString("name", "Unknown Artist"),
            coverArt = json.optString("coverArt").takeIf { it.isNotEmpty() },
            albumCount = json.optInt("albumCount", 0),
            artistImageUrl = json.optString("artistImageUrl").takeIf { it.isNotEmpty() },
            starred = parseOptionalTimestamp(json, "starred")
        )
    }

    /**
     * Parse a list of artists from JSON array.
     */
    fun parseArtists(jsonArray: List<JSONObject>): List<NavidromeArtist> {
        return jsonArray.map { parseArtist(it) }
    }

    /**
     * Parse an album from JSON (AlbumID3 format).
     */
    fun parseAlbum(json: JSONObject): NavidromeAlbum {
        return NavidromeAlbum(
            id = json.optString("id", ""),
            name = json.optString("name", "Unknown Album"),
            artist = json.optString("artist", "Unknown Artist"),
            artistId = json.optString("artistId").takeIf { it.isNotEmpty() },
            coverArt = json.optString("coverArt").takeIf { it.isNotEmpty() },
            songCount = json.optInt("songCount", 0),
            duration = json.optLong("duration", 0L) * 1000L,
            playCount = json.optInt("playCount", 0),
            year = json.optInt("year", 0),
            genre = parseGenre(json),
            starred = parseOptionalTimestamp(json, "starred"),
            created = parseTimestamp(json.optString("created"))
        )
    }

    /**
     * The item's genres. OpenSubsonic servers list every genre in `genres` ([{"name": ...}]),
     * while the legacy `genre` field only holds one of them.
     */
    private fun parseGenre(json: JSONObject, genreNames: List<String> = parseGenreNames(json)): String? =
        GenreParser.joinValues(genreNames)
            ?: json.optString("genre").takeIf { it.isNotEmpty() }

    /** The OpenSubsonic `genres` list (objects with `name`, or plain strings). */
    private fun parseGenreNames(json: JSONObject): List<String> {
        val array = json.optJSONArray("genres") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            (array.optJSONObject(index)?.optString("name") ?: array.optString(index))
                .takeIf { it.isNotBlank() }
        }
    }

    private fun parseArtistRefs(array: JSONArray?): List<NavidromeArtistRef> =
        array.jsonObjects().mapNotNull { ref ->
            val name = ref.optString("name")
            if (name.isEmpty()) null else NavidromeArtistRef(ref.optString("id").ifEmpty { null }, name)
        }

    private fun parseReplayGain(json: JSONObject?): NavidromeReplayGain? {
        if (json == null) return null
        val gain = NavidromeReplayGain(
            trackGain = json.optFloatOrNull("trackGain"),
            albumGain = json.optFloatOrNull("albumGain"),
            trackPeak = json.optFloatOrNull("trackPeak"),
            albumPeak = json.optFloatOrNull("albumPeak"),
            baseGain = json.optFloatOrNull("baseGain"),
            fallbackGain = json.optFloatOrNull("fallbackGain")
        )
        return gain.takeUnless { it == NavidromeReplayGain() }
    }

    /**
     * Parse a list of albums from JSON array.
     */
    fun parseAlbums(jsonArray: List<JSONObject>): List<NavidromeAlbum> {
        return jsonArray.map { parseAlbum(it) }
    }

    /**
     * Parse a song from JSON (Child format from Subsonic API).
     */
    fun parseSong(json: JSONObject): NavidromeSong {
        val genreNames = parseGenreNames(json)
        return NavidromeSong(
            id = json.optString("id", ""),
            title = json.optString("title", json.optString("name", "Unknown Title")),
            artist = json.optString("artist", "Unknown Artist"),
            artistId = json.optString("artistId").takeIf { it.isNotEmpty() },
            albumArtist = json.optString("albumArtist").takeIf { it.isNotEmpty() },
            album = json.optString("album", "Unknown Album"),
            albumId = json.optString("albumId").takeIf { it.isNotEmpty() },
            coverArt = json.optString("coverArt").takeIf { it.isNotEmpty() },
            duration = json.optLong("duration", 0L) * 1000L,
            trackNumber = json.optInt("track", 0),
            discNumber = json.optInt("discNumber", 0),
            year = json.optInt("year", 0),
            genre = parseGenre(json, genreNames),
            bitRate = json.optInt("bitRate", 0).takeIf { it > 0 },
            contentType = json.optString("contentType").takeIf { it.isNotEmpty() },
            suffix = json.optString("suffix").takeIf { it.isNotEmpty() },
            path = json.optString("path", ""),
            size = json.optLong("size", 0).takeIf { it > 0 },
            playCount = json.optInt("playCount", 0),
            created = parseTimestamp(json.optString("created")),
            starred = parseOptionalTimestamp(json, "starred"),
            userRating = json.optInt("userRating", 0),
            played = parseOptionalTimestamp(json, "played") ?: 0L,
            replayGain = parseReplayGain(json.optJSONObject("replayGain")),
            artists = parseArtistRefs(json.optJSONArray("artists")),
            albumArtists = parseArtistRefs(json.optJSONArray("albumArtists")),
            genres = genreNames,
            musicBrainzId = json.optString("musicBrainzId").takeIf { it.isNotEmpty() }
        )
    }

    /** Parses the songs of a JSON array, skipping malformed entries. */
    fun parseSongArray(array: JSONArray?): List<NavidromeSong> =
        array.jsonObjects().mapNotNull { json ->
            try {
                parseSong(json)
            } catch (e: Exception) {
                Timber.w(e, "$TAG: Failed to parse song")
                null
            }
        }

    /** Songs under `response[container].song`, e.g. `randomSongs`, `similarSongs2`, `topSongs`. */
    fun parseSongContainer(response: JSONObject, container: String): List<NavidromeSong> =
        parseSongArray(response.optJSONObject(container)?.optJSONArray("song"))

    /** `getScanStatus`. */
    fun parseScanStatus(response: JSONObject): SubsonicScanStatus {
        val status = response.optJSONObject("scanStatus") ?: JSONObject()
        return SubsonicScanStatus(
            scanning = status.optBoolean("scanning", false),
            count = status.optLongOrNull("count"),
            folderCount = status.optLongOrNull("folderCount"),
            lastScan = parseOptionalTimestamp(status, "lastScan"),
            scanType = status.optString("scanType").ifEmpty { null }
        )
    }

    /** `getArtists` (`container = "artists"`) or `getIndexes` (`container = "indexes"`). */
    fun parseArtistIndex(response: JSONObject, container: String): SubsonicArtistIndex {
        val root = response.optJSONObject(container) ?: return SubsonicArtistIndex()
        val artists = root.optJSONArray("index").jsonObjects().flatMap { index ->
            index.optJSONArray("artist").jsonObjects().map(::parseArtist)
        }
        return SubsonicArtistIndex(
            lastModified = root.optLongOrNull("lastModified"),
            ignoredArticles = root.optString("ignoredArticles").ifEmpty { null },
            artists = artists
        )
    }

    /** `getStarred2`. */
    fun parseStarred2(response: JSONObject): SubsonicStarred {
        val starred = response.optJSONObject("starred2") ?: return SubsonicStarred()
        return SubsonicStarred(
            artists = starred.optJSONArray("artist").jsonObjects().map(::parseArtist),
            albums = starred.optJSONArray("album").jsonObjects().map(::parseAlbum),
            songs = parseSongArray(starred.optJSONArray("song"))
        )
    }

    /** `getPlayQueue` (`container = "playQueue"`) or `getPlayQueueByIndex` (`"playQueueByIndex"`). */
    fun parsePlayQueue(response: JSONObject, container: String): SubsonicPlayQueue? {
        val queue = response.optJSONObject(container) ?: return null
        return SubsonicPlayQueue(
            songs = parseSongArray(queue.optJSONArray("entry")),
            currentId = queue.optString("current").ifEmpty { null },
            currentIndex = if (queue.has("currentIndex")) queue.optInt("currentIndex") else null,
            positionMs = queue.optLong("position", 0L),
            changed = parseTimestamp(queue.optString("changed")).coerceAtLeast(0L),
            changedBy = queue.optString("changedBy").ifEmpty { null },
            username = queue.optString("username").ifEmpty { null }
        )
    }

    /** Every `structuredLyrics` entry of a `getLyricsBySongId` response, in server order. */
    fun parseLyricsList(response: JSONObject): List<SubsonicStructuredLyrics> =
        response.optJSONObject("lyricsList")?.optJSONArray("structuredLyrics")
            .jsonObjects()
            .map(::parseStructuredLyrics)

    fun parseStructuredLyrics(json: JSONObject): SubsonicStructuredLyrics = SubsonicStructuredLyrics(
        lang = json.optString("lang").ifEmpty { null },
        synced = json.optBoolean("synced", false),
        lines = json.optJSONArray("line").jsonObjects().map { line ->
            SubsonicLyricLine(
                value = line.optString("value", ""),
                startMs = line.optLongOrNull("start"),
                endMs = line.optLongOrNull("end")
            )
        },
        offsetMs = json.optLong("offset", 0L),
        kind = json.optString("kind").ifEmpty { null },
        displayArtist = json.optString("displayArtist").ifEmpty { null },
        displayTitle = json.optString("displayTitle").ifEmpty { null },
        agents = json.optJSONArray("agents").jsonObjects().mapNotNull { agent ->
            val id = agent.optString("id")
            if (id.isEmpty()) null else SubsonicLyricAgent(
                id = id,
                role = agent.optString("role").ifEmpty { null },
                name = agent.optString("name").ifEmpty { null }
            )
        },
        cueLines = json.optJSONArray("cueLine").jsonObjects().map { cueLine ->
            SubsonicLyricCueLine(
                index = cueLine.optInt("index", 0),
                value = cueLine.optString("value", ""),
                startMs = cueLine.optLongOrNull("start"),
                endMs = cueLine.optLongOrNull("end"),
                agentId = cueLine.optString("agentId").ifEmpty { null },
                cues = cueLine.optJSONArray("cue").jsonObjects().map { cue ->
                    SubsonicLyricCue(
                        value = cue.optString("value", ""),
                        startMs = cue.optLong("start", 0L),
                        endMs = cue.optLongOrNull("end"),
                        byteStart = cue.optIntOrNull("byteStart"),
                        byteEnd = cue.optIntOrNull("byteEnd")
                    )
                }
            )
        }
    )

    /**
     * Parse a list of songs from JSON array.
     */
    fun parseSongs(jsonArray: List<JSONObject>): List<NavidromeSong> {
        return jsonArray.map { parseSong(it) }
    }

    /**
     * Parse songs from an album response.
     */
    fun parseSongsFromAlbumResponse(response: JSONObject): List<NavidromeSong> {
        val album = response.optJSONObject("album") ?: return emptyList()
        val songs = album.optJSONArray("song") ?: return emptyList()

        return (0 until songs.length()).mapNotNull { index ->
            try {
                parseSong(songs.getJSONObject(index))
            } catch (e: Exception) {
                Timber.w(e, "$TAG: Failed to parse song at index $index")
                null
            }
        }
    }

    /**
     * Parse a playlist from JSON.
     */
    fun parsePlaylist(json: JSONObject): NavidromePlaylist {
        return NavidromePlaylist(
            id = json.optString("id", ""),
            name = json.optString("name", json.optString("title", "Unknown Playlist")),
            comment = json.optString("comment").takeIf { it.isNotEmpty() },
            owner = json.optString("owner").takeIf { it.isNotEmpty() },
            songCount = json.optInt("songCount", json.optInt("entryCount", 0)),
            duration = json.optLong("duration", 0L) * 1000L,
            coverArt = json.optString("coverArt").takeIf { it.isNotEmpty() },
            public = json.optBoolean("public", false),
            created = parseTimestamp(json.optString("created")),
            changed = parseTimestamp(json.optString("changed")),
            // OpenSubsonic `readonly`; smart playlists (Navidrome .nsp) carry `validUntil` instead.
            readOnly = json.optBoolean("readonly", false) || json.has("validUntil")
        )
    }

    /**
     * Parse a list of playlists from JSON array.
     */
    fun parsePlaylists(jsonArray: List<JSONObject>): List<NavidromePlaylist> {
        return jsonArray.map { parsePlaylist(it) }
    }

    /**
     * Parse songs from a playlist response.
     */
    fun parseSongsFromPlaylistResponse(response: JSONObject): Pair<NavidromePlaylist?, List<NavidromeSong>> {
        val playlistJson = response.optJSONObject("playlist")
        val playlist = playlistJson?.let { parsePlaylist(it) }

        val entries = playlistJson?.optJSONArray("entry") ?: return Pair(playlist, emptyList())
        val songs = (0 until entries.length()).mapNotNull { index ->
            try {
                parseSong(entries.getJSONObject(index))
            } catch (e: Exception) {
                Timber.w(e, "$TAG: Failed to parse playlist entry at index $index")
                null
            }
        }

        return Pair(playlist, songs)
    }

    /**
     * Parse search results from search3 response.
     */
    fun parseSearchResults(response: JSONObject): SearchResults {
        val searchResult = response.optJSONObject("searchResult3") ?: return SearchResults()

        val artists = searchResult.optJSONArray("artist")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                try {
                    parseArtist(array.getJSONObject(index))
                } catch (e: Exception) {
                    Timber.w(e, "$TAG: Failed to parse search artist at index $index")
                    null
                }
            }
        } ?: emptyList()

        val albums = searchResult.optJSONArray("album")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                try {
                    parseAlbum(array.getJSONObject(index))
                } catch (e: Exception) {
                    Timber.w(e, "$TAG: Failed to parse search album at index $index")
                    null
                }
            }
        } ?: emptyList()

        val songs = searchResult.optJSONArray("song")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                try {
                    parseSong(array.getJSONObject(index))
                } catch (e: Exception) {
                    Timber.w(e, "$TAG: Failed to parse search song at index $index")
                    null
                }
            }
        } ?: emptyList()

        return SearchResults(artists, albums, songs)
    }

    /** An ISO 8601 field as epoch milliseconds, or null when absent or unparseable. */
    private fun parseOptionalTimestamp(json: JSONObject, key: String): Long? {
        val value = json.optString(key)
        if (value.isEmpty()) return null
        return parseTimestamp(value).takeIf { it > 0L }
    }

    /**
     * Parse ISO 8601 timestamp string to epoch milliseconds.
     */
    private fun parseTimestamp(timestamp: String?): Long {
        if (timestamp.isNullOrBlank()) return 0L
        return try {
            java.time.OffsetDateTime.parse(timestamp).toInstant().toEpochMilli()
        } catch (e: Exception) {
            try {
                java.time.LocalDateTime.parse(timestamp)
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

internal fun JSONArray?.jsonObjects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

private fun JSONObject.hasValue(key: String): Boolean = has(key) && !isNull(key)

private fun JSONObject.optLongOrNull(key: String): Long? = if (hasValue(key)) optLong(key) else null

private fun JSONObject.optIntOrNull(key: String): Int? = if (hasValue(key)) optInt(key) else null

private fun JSONObject.optFloatOrNull(key: String): Float? =
    if (hasValue(key)) optDouble(key).takeUnless { it.isNaN() }?.toFloat() else null

/**
 * Container for search results.
 */
data class SearchResults(
    val artists: List<NavidromeArtist> = emptyList(),
    val albums: List<NavidromeAlbum> = emptyList(),
    val songs: List<NavidromeSong> = emptyList()
)
