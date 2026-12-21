package com.lostf1sh.pixelplayeross.data.stream

import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.worker.collectArtistNames
import com.lostf1sh.pixelplayeross.data.worker.primaryAlbumArtistName
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * A server song's artists as the server lists them one by one (OpenSubsonic `artists` /
 * `albumArtists`, Jellyfin `Artists` / `AlbumArtists`), for a song whose joined credit string
 * doesn't already name exactly those artists.
 *
 * @property artists The track artists, in server order; empty when the credit string says the same.
 * @property albumArtist The first album artist; null when the album artist string says the same.
 */
data class CloudArtistCredit(
    val artists: List<String> = emptyList(),
    val albumArtist: String? = null
)

/**
 * The [CloudArtistCredit] worth keeping for a song whose credit strings are [artist] and
 * [albumArtist] and whose server lists are [artists] and [albumArtists]; null when the lists add
 * nothing to the strings (one artist, spelled the same, or no list at all).
 */
fun cloudArtistCreditOf(
    artist: String,
    albumArtist: String?,
    artists: List<String>,
    albumArtists: List<String>
): CloudArtistCredit? {
    val trackArtists = artists.map(String::trim).filter(String::isNotEmpty)
    val keptArtists = trackArtists.takeUnless { it == listOf(artist.trim()) }.orEmpty()
    val albumArtistNames = albumArtists.map(String::trim).filter(String::isNotEmpty)
    val keptAlbumArtist = albumArtistNames.firstOrNull()
        ?.takeUnless { albumArtistNames == listOf(albumArtist?.trim()) }
    if (keptArtists.isEmpty() && keptAlbumArtist == null) return null
    return CloudArtistCredit(artists = keptArtists, albumArtist = keptAlbumArtist)
}

/** The user's artist parsing settings, which cloud libraries apply the way local scans do. */
internal data class CloudArtistParsingSettings(
    val delimiters: List<String>,
    val wordDelimiters: List<String>,
    val extractFromTitle: Boolean
) {
    /** Part of a unified-library rebuild state, so changing a setting rebuilds the library. */
    fun stateValue(): String = buildString {
        append(delimiters.joinToString("\u0000"))
        append('\u0001')
        append(wordDelimiters.joinToString("\u0000"))
        append('\u0001')
        append(extractFromTitle)
    }

    companion object {
        suspend fun read(preferences: UserPreferencesRepository) = CloudArtistParsingSettings(
            delimiters = preferences.artistDelimitersFlow.first(),
            wordDelimiters = preferences.artistWordDelimitersFlow.first(),
            extractFromTitle = preferences.extractArtistsFromTitleFlow.first()
        )
    }
}

/**
 * A cloud song's artists in the unified library.
 *
 * @property artistNames Every credited artist, the primary one first; never empty.
 * @property albumArtistName The artist the song's album groups under in the Artists tab, or null
 *   when the song has no album artist (it then groups under its primary artist).
 */
internal data class CloudSongArtists(
    val artistNames: List<String>,
    val albumArtistName: String?
)

/**
 * Splits a cloud song's credits like a local scan splits tags: each of the server's own artist
 * entries (or the joined credit string when the server gave none) is split with the user's
 * delimiters, guests in the title are added when enabled, and the album artist is the first
 * credited one. A slash, ampersand or plus without spaces never splits, so AC/DC stays one artist.
 */
internal fun resolveCloudSongArtists(
    artist: String,
    albumArtist: String?,
    title: String,
    credit: CloudArtistCredit?,
    settings: CloudArtistParsingSettings
): CloudSongArtists {
    val artistNames = collectArtistNames(
        rawArtistNames = credit?.artists?.takeIf { it.isNotEmpty() } ?: listOf(artist),
        title = title,
        artistDelimiters = settings.delimiters,
        wordDelimiters = settings.wordDelimiters,
        extractFromTitle = settings.extractFromTitle
    ).ifEmpty { listOf(UNKNOWN_ARTIST) }
    val albumArtistName = primaryAlbumArtistName(
        credit?.albumArtist ?: albumArtist,
        settings.delimiters,
        settings.wordDelimiters
    )?.let { name ->
        // Reuse a track artist's spelling so both land on one artist row.
        artistNames.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
    }
    return CloudSongArtists(artistNames, albumArtistName)
}

private const val UNKNOWN_ARTIST = "Unknown Artist"

/** Stores song id → [CloudArtistCredit] maps as compact JSON. */
internal object CloudArtistCreditCodec {
    private const val ARTISTS = "a"
    private const val ALBUM_ARTIST = "aa"

    fun encode(credits: Map<String, CloudArtistCredit>): String = JSONObject().apply {
        credits.forEach { (songId, credit) ->
            put(songId, JSONObject().apply {
                if (credit.artists.isNotEmpty()) put(ARTISTS, JSONArray(credit.artists))
                credit.albumArtist?.let { put(ALBUM_ARTIST, it) }
            })
        }
    }.toString()

    /** Decodes [json]; entries it can't read are skipped. */
    fun decode(json: String): Map<String, CloudArtistCredit> {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val credits = HashMap<String, CloudArtistCredit>(obj.length())
        obj.keys().forEach { songId ->
            val entry = obj.optJSONObject(songId) ?: return@forEach
            val artists = entry.optJSONArray(ARTISTS)
                ?.let { array -> (0 until array.length()).mapNotNull { array.optString(it).ifEmpty { null } } }
                .orEmpty()
            val albumArtist = entry.optString(ALBUM_ARTIST).ifEmpty { null }
            if (artists.isNotEmpty() || albumArtist != null) {
                credits[songId] = CloudArtistCredit(artists, albumArtist)
            }
        }
        return credits
    }
}
