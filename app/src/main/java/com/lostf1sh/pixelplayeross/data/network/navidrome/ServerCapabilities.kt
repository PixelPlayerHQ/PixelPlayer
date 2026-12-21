package com.lostf1sh.pixelplayeross.data.network.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a Subsonic server supports, read from the `ping` envelope and `getOpenSubsonicExtensions`.
 *
 * @property openSubsonic Whether the envelope carried `openSubsonic: true`.
 * @property type Server implementation (`navidrome`, `gonic`, `lms`, ...), when reported.
 * @property serverVersion Server build version; a change means the extension list must be re-read.
 * @property apiVersion Subsonic API version from the envelope's `version`.
 * @property extensions OpenSubsonic extension name to its supported versions.
 */
data class ServerCapabilities(
    val openSubsonic: Boolean,
    val type: String? = null,
    val serverVersion: String? = null,
    val apiVersion: String? = null,
    val extensions: Map<String, List<Int>> = emptyMap()
) {
    /** Whether [extension] is listed with a version of at least [minVersion]. */
    fun supports(extension: String, minVersion: Int = 1): Boolean =
        extensions[extension]?.any { it >= minVersion } == true

    val serverType: SubsonicServerType
        get() = SubsonicServerType.from(type, openSubsonic)

    val isNavidrome: Boolean
        get() = serverType == SubsonicServerType.NAVIDROME

    /** Send parameters as a form POST body (`formPost`); otherwise GET. */
    val usesFormPost: Boolean
        get() = supports(OpenSubsonicExtension.FORM_POST)

    /** Auth modes to offer at login; API key only when `apiKeyAuthentication` is listed. */
    val authMethods: List<NavidromeAuthMethod>
        get() = buildList {
            add(NavidromeAuthMethod.TOKEN)
            add(NavidromeAuthMethod.PASSWORD)
            if (supports(OpenSubsonicExtension.API_KEY_AUTHENTICATION)) add(NavidromeAuthMethod.API_KEY)
        }

    /** `getLyricsBySongId` (v2 = `enhanced=true`) when `songLyrics` is listed, else legacy `getLyrics`. */
    val lyricsSource: SubsonicLyricsSource
        get() = when {
            supports(OpenSubsonicExtension.SONG_LYRICS, minVersion = 2) -> SubsonicLyricsSource.STRUCTURED_ENHANCED
            supports(OpenSubsonicExtension.SONG_LYRICS) -> SubsonicLyricsSource.STRUCTURED
            else -> SubsonicLyricsSource.LEGACY
        }

    /** `reportPlayback` when `playbackReport` is listed, else `scrobble(submission=false)`. */
    val nowPlayingSource: SubsonicNowPlayingSource
        get() = if (supports(OpenSubsonicExtension.PLAYBACK_REPORT)) {
            SubsonicNowPlayingSource.PLAYBACK_REPORT
        } else {
            SubsonicNowPlayingSource.SCROBBLE
        }

    /** `savePlayQueueByIndex` when `indexBasedQueue` is listed, else id-based `savePlayQueue`. */
    val playQueueMode: SubsonicPlayQueueMode
        get() = if (supports(OpenSubsonicExtension.INDEX_BASED_QUEUE)) {
            SubsonicPlayQueueMode.BY_INDEX
        } else {
            SubsonicPlayQueueMode.BY_ID
        }

    /** `getTopSongs?id=` when `topSongsByArtistId` is listed; otherwise only by artist name. */
    val topSongsByArtistId: Boolean
        get() = supports(OpenSubsonicExtension.TOP_SONGS_BY_ARTIST_ID)

    /** `stream?timeOffset=` when `transcodeOffset` is listed; otherwise seek with Range requests. */
    val streamTimeOffset: Boolean
        get() = supports(OpenSubsonicExtension.TRANSCODE_OFFSET)

    /**
     * How to list the whole library. OpenSubsonic requires `search3` to return everything for an
     * empty query; the literal differs per server. Legacy Subsonic/Airsonic need the album walk.
     */
    val librarySync: SubsonicLibrarySyncStrategy
        get() = if (!openSubsonic) {
            SubsonicLibrarySyncStrategy.AlbumWalk
        } else {
            when (serverType) {
                // gonic only treats the literal "" as "all", and its paging has no ORDER BY.
                SubsonicServerType.GONIC -> SubsonicLibrarySyncStrategy.SearchAll(
                    query = SubsonicSearchAllQuery.QUOTED,
                    fallbackQuery = null,
                    stableOrder = false
                )
                SubsonicServerType.NEXTCLOUD_MUSIC -> SubsonicLibrarySyncStrategy.SearchAll(
                    query = SubsonicSearchAllQuery.EMPTY,
                    fallbackQuery = SubsonicSearchAllQuery.QUOTED
                )
                else -> SubsonicLibrarySyncStrategy.SearchAll(
                    query = SubsonicSearchAllQuery.QUOTED,
                    fallbackQuery = SubsonicSearchAllQuery.EMPTY
                )
            }
        }

    fun toJson(): String = JSONObject().apply {
        put(KEY_OPEN_SUBSONIC, openSubsonic)
        type?.let { put(KEY_TYPE, it) }
        serverVersion?.let { put(KEY_SERVER_VERSION, it) }
        apiVersion?.let { put(KEY_API_VERSION, it) }
        put(KEY_EXTENSIONS, extensionsToJson(extensions))
    }.toString()

    companion object {
        private const val KEY_OPEN_SUBSONIC = "openSubsonic"
        private const val KEY_TYPE = "type"
        private const val KEY_SERVER_VERSION = "serverVersion"
        private const val KEY_API_VERSION = "apiVersion"
        private const val KEY_EXTENSIONS = "extensions"

        /** Reads a value written by [toJson]; null for missing or corrupt input. */
        fun fromJson(json: String?): ServerCapabilities? {
            if (json.isNullOrBlank()) return null
            return try {
                val obj = JSONObject(json)
                ServerCapabilities(
                    openSubsonic = obj.optBoolean(KEY_OPEN_SUBSONIC, false),
                    type = obj.optString(KEY_TYPE).ifEmpty { null },
                    serverVersion = obj.optString(KEY_SERVER_VERSION).ifEmpty { null },
                    apiVersion = obj.optString(KEY_API_VERSION).ifEmpty { null },
                    extensions = parseOpenSubsonicExtensions(obj.optJSONArray(KEY_EXTENSIONS))
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun extensionsToJson(extensions: Map<String, List<Int>>): JSONArray = JSONArray().apply {
            extensions.forEach { (name, versions) ->
                put(JSONObject().put("name", name).put("versions", JSONArray(versions)))
            }
        }
    }
}

/** Server implementation, from the envelope's `type` (only OpenSubsonic servers send one). */
enum class SubsonicServerType {
    NAVIDROME,
    GONIC,
    LMS,
    NEXTCLOUD_MUSIC,
    AIRSONIC,
    /** OpenSubsonic server of another or unreported type. */
    OTHER_OPEN_SUBSONIC,
    /** No OpenSubsonic support: original Subsonic, Airsonic(-Advanced) and similar. */
    LEGACY;

    companion object {
        fun from(type: String?, openSubsonic: Boolean): SubsonicServerType {
            val normalized = type?.trim()?.lowercase().orEmpty()
            return when {
                normalized == "navidrome" -> NAVIDROME
                normalized == "gonic" -> GONIC
                normalized == "lms" -> LMS
                normalized.contains("nextcloud") || normalized.contains("owncloud") -> NEXTCLOUD_MUSIC
                normalized.contains("airsonic") -> AIRSONIC
                openSubsonic -> OTHER_OPEN_SUBSONIC
                else -> LEGACY
            }
        }
    }
}

enum class SubsonicLyricsSource { STRUCTURED_ENHANCED, STRUCTURED, LEGACY }

enum class SubsonicNowPlayingSource { PLAYBACK_REPORT, SCROBBLE }

enum class SubsonicPlayQueueMode { BY_INDEX, BY_ID }

sealed interface SubsonicLibrarySyncStrategy {
    /**
     * Page `search3` songs with [query]; if it returns nothing on a non-empty library, retry with
     * [fallbackQuery]. Without [stableOrder] pages may overlap or skip, so de-duplicate by id and
     * verify the total (e.g. against `getScanStatus.count`).
     */
    data class SearchAll(
        val query: SubsonicSearchAllQuery,
        val fallbackQuery: SubsonicSearchAllQuery?,
        val stableOrder: Boolean = true
    ) : SubsonicLibrarySyncStrategy

    /** Page `getAlbumList2(alphabeticalByName)` and call `getAlbum` per album. */
    data object AlbumWalk : SubsonicLibrarySyncStrategy
}

/** OpenSubsonic extension names as returned by `getOpenSubsonicExtensions`. */
object OpenSubsonicExtension {
    const val API_KEY_AUTHENTICATION = "apiKeyAuthentication"
    const val FORM_POST = "formPost"
    const val GET_PODCAST_EPISODE = "getPodcastEpisode"
    const val INDEX_BASED_QUEUE = "indexBasedQueue"
    const val PLAYBACK_REPORT = "playbackReport"
    /** Version 2 adds `enhanced=true`: `kind`, `line.end`, `cueLine` word timing. */
    const val SONG_LYRICS = "songLyrics"
    const val SONIC_SIMILARITY = "sonicSimilarity"
    const val TOP_SONGS_BY_ARTIST_ID = "topSongsByArtistId"
    const val TRANSCODE_OFFSET = "transcodeOffset"
    const val TRANSCODING = "transcoding"
}

/**
 * Parses the `openSubsonicExtensions` array (`[{"name": "formPost", "versions": [1]}]`).
 */
internal fun parseOpenSubsonicExtensions(array: JSONArray?): Map<String, List<Int>> {
    if (array == null) return emptyMap()
    val result = LinkedHashMap<String, List<Int>>(array.length())
    for (i in 0 until array.length()) {
        val ext = array.optJSONObject(i) ?: continue
        val name = ext.optString("name").takeIf { it.isNotEmpty() } ?: continue
        val versions = ext.optJSONArray("versions")
        result[name] = if (versions == null) {
            emptyList()
        } else {
            (0 until versions.length()).map { versions.optInt(it) }
        }
    }
    return result
}
