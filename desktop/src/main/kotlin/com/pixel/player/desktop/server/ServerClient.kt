package com.pixel.player.desktop.server

import com.pixel.player.data.model.Lyrics
import com.pixel.player.desktop.library.ARTIST_DELIMITERS
import com.pixel.player.desktop.library.TrackTags
import com.pixel.player.desktop.library.UNKNOWN_ARTIST
import com.pixel.player.desktop.library.stableHash
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.foldText
import com.pixel.player.utils.splitArtistsByDelimiters
import java.net.URLEncoder
import org.json.JSONException
import org.json.JSONObject

/** What the app needs from a server, whatever it speaks. Everything that fails does so with a [ServerException]. */
internal interface ServerClient {
    /**
     * Gives the songs to [onPage] as they come, with the number of all if it is known. [lastMark] is
     * the one that the last complete pass returned: with it, a server can leave out what is unchanged.
     */
    suspend fun readSongs(lastMark: String?, onPage: suspend (songs: List<ServerSong>, total: Int?) -> Unit): SongPass

    /** The smallest question there is: whether somebody answers. */
    suspend fun ping()

    suspend fun favorites(): Listing<Set<String>>
    /** Returns when the server has taken it, or does not know the song. Everything else may work later. */
    suspend fun setFavorite(songId: String, isFavorite: Boolean)

    suspend fun playlists(): Listing<List<ServerPlaylist>>
    /** The ids of its songs in order. */
    suspend fun playlistSongs(playlistId: String): Listing<List<String>>

    suspend fun lyrics(songId: String, artist: String, title: String): Lyrics?

    suspend fun reportPlayback(songId: String, state: PlaybackState, positionMs: Long)
    /** Counts a play, and returns as [setFavorite] does. Not for one that the server [countsReports] of. */
    suspend fun countPlay(songId: String, atMs: Long)
    /** Whether it takes the start of a song in [reportPlayback] for a play. */
    val countsReports: Boolean

    /** Ends what the login has begun, if the server keeps anything of it. */
    suspend fun signOut()

    /** The file as it is on the server. */
    fun song(songId: String): HttpRequest
    /** [cover] comes from [ServerSong.cover]. The answer may be smaller than [sizePx]. */
    fun cover(cover: String, sizePx: Int): HttpRequest

    /** Null if [request] got no cover because there is none. */
    suspend fun load(request: HttpRequest): ByteArray?
}

/** What a server lists. Only if that [isComplete] is something gone that is not in it. */
internal class Listing<T>(val items: T, val isComplete: Boolean)

internal enum class PlaybackState { Started, Playing, Paused, Stopped }

/** How a pass over the songs of a server ended. [mark] is for the next one; null if that has to read everything. */
internal sealed interface SongPass {
    val mark: String?

    /** Nothing was read, because nothing changed. */
    class Unchanged(override val mark: String) : SongPass
    /** Only what changed was read. [total] is how many songs there are now, null if that is not certain. */
    class Changes(override val mark: String, val total: Int?) : SongPass
    /** Everything that the server listed was read. Only if that [isComplete] are other songs gone. */
    class Everything(override val mark: String?, val isComplete: Boolean) : SongPass
}

internal class ServerSong(
    val id: String,
    val tags: TrackTags,
    val durationMs: Long,
    val format: AudioFormat,
    /** The ending of the file name, such as `flac`. */
    val suffix: String,
    val size: Long,
    val addedMs: Long,
    /** What [ServerClient.cover] takes. Changes with the picture. Null if there is none. */
    val cover: String?,
    /** Where the file is in the folders of the server, or empty. */
    val folderPath: String,
)

/** [stamp] changes with the songs in it. Null if the server does not tell. */
internal class ServerPlaylist(val id: String, val name: String, val stamp: String?)

/** [albumKey] tells albums of all servers apart. Without one, the names have to do. */
internal fun songTags(
    title: String,
    credit: String,
    artists: List<String>,
    album: String,
    albumArtist: String?,
    albumKey: String?,
    trackNumber: Int,
    discNumber: Int,
    year: Int,
    genre: String?,
    gainTrackDb: Float?,
    gainAlbumDb: Float?,
): TrackTags {
    val names = artists.ifEmpty { credit.splitArtistsByDelimiters(ARTIST_DELIMITERS) }.ifEmpty { listOf(UNKNOWN_ARTIST) }
    val owner = albumArtist ?: names.first()
    return TrackTags(
        title, credit.ifEmpty { UNKNOWN_ARTIST }, names, album, owner,
        albumId = stableHash(albumKey ?: "${foldText(album)}\nserver\n${foldText(owner)}"),
        trackNumber, discNumber, year, GenreParser.split(genre).joinToString(", "),
        gainTrackDb?.takeIf { it in PLAUSIBLE_GAIN_DB }, gainAlbumDb?.takeIf { it in PLAUSIBLE_GAIN_DB },
    )
}

/** As ReplayGainTags has it for files. More is a mistake that would be very loud, or no number at all in the end. */
private val PLAUSIBLE_GAIN_DB = -60f..60f

/** The name of the codec as the engine gives it for files. [codec] is what the server says, or the ending of the file name. */
internal fun codecName(codec: String, isLossless: Boolean): String = when (codec.lowercase()) {
    "ogg", "oga" -> "Vorbis"
    "opus" -> "Opus"
    "vorbis" -> "Vorbis"
    "m4a", "m4b", "mp4" -> if (isLossless) "ALAC" else "AAC"
    "wv", "wavpack" -> "WavPack"
    "aif", "aiff", "aifc" -> "AIFF"
    "wave" -> "WAV"
    else -> if (codec.startsWith("pcm_", ignoreCase = true)) "WAV" else codec.uppercase()
}

internal val LOSSY_CODECS = setOf("MP3", "AAC", "HE-AAC", "Opus", "Vorbis", "WMA", "MPC")

/** Turns what can go wrong between here and the server into a [ServerProblem]. */
internal suspend fun Http.ask(request: HttpRequest): HttpResponse = try {
    send(request)
} catch (e: HttpFailure) {
    throw ServerException(
        when (e.problem) {
            HttpProblem.Offline -> ServerProblem.Offline
            HttpProblem.NoHost -> ServerProblem.NotFound
            HttpProblem.Untrusted -> ServerProblem.Untrusted
            HttpProblem.InvalidUrl -> ServerProblem.InvalidAddress
            else -> ServerProblem.NoAnswer
        },
    )
}

internal fun HttpResponse.json(kind: ServerKind): JSONObject = try {
    JSONObject(text())
} catch (_: JSONException) {
    throw ServerException(ServerProblem.NotA(kind))
}

/** A picture, or null for a cover that is not there. Servers send errors as text. */
internal fun HttpResponse.picture(): ByteArray? = when {
    isSuccess -> body.takeIf { it.isNotEmpty() && headers["content-type"]?.startsWith("image/") != false }
    status == 404 || status == 400 -> null
    else -> throw ServerException(ServerProblem.Failed(status))
}

internal fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

internal fun query(parameters: List<Pair<String, String>>): String =
    parameters.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
