package com.pixel.player.desktop.server

import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.network.jellyfin.JellyfinResponseParser
import com.pixel.player.data.network.navidrome.jsonObjects
import com.pixel.player.data.repository.toAppLyrics
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.model.AudioFormat
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration
import org.json.JSONObject

/** Jellyfin 10.8 and newer. [token] comes from [signIn] and lasts until somebody ends the session on the server. */
internal class JellyfinClient(private val http: Http, private val server: Server, private val token: String) : ServerClient {
    private val userId get() = server.details.userId

    override suspend fun readSongs(lastMark: String?, onPage: suspend (List<ServerSong>, Int?) -> Unit): SongPass {
        // By the clock of the server, and early enough for what it saves right now.
        val now = now()
        val changedSince = lastMark?.let { listOf("MinDateLastSaved" to it) }.orEmpty()
        val isComplete = readPages(
            "Fields" to "MediaSources,Genres,Path,DateCreated", "SortBy" to "DateCreated,SortName", *changedSince.toTypedArray(),
        ) { songs, total -> onPage(songs.map(::songOf), total) }
        if (lastMark == null) return SongPass.Everything(now.takeIf { isComplete }, isComplete)
        return SongPass.Changes(now, if (isComplete) get("/Users/$userId/Items", *SONGS, "Limit" to "0").total() else null)
    }

    /** Gives each song once. True if they are as many as the server says, and it says the same with every page. */
    private suspend fun readPages(vararg parameters: Pair<String, String>, onPage: suspend (songs: List<JSONObject>, total: Int?) -> Unit): Boolean {
        val seen = HashSet<String>()
        val totals = HashSet<Int?>()
        var start = 0
        do {
            val page = get("/Users/$userId/Items", *SONGS, *parameters, "StartIndex" to "$start", "Limit" to "$PAGE")
            val items = page.items()
            val total = page.total().also(totals::add)
            start += items.size
            val new = items.filter { seen.add(it.optString("Id")) }
            if (new.isNotEmpty()) onPage(new, total)
            // Without a new one, the server does not know the start.
        } while (new.isNotEmpty() && (total == null || start < total))
        return totals.singleOrNull() == seen.size
    }

    private suspend fun now(): String {
        val date = request("GET", "/System/Info/Public").headers["date"]
        val now = try {
            ZonedDateTime.parse(date.orEmpty(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        } catch (_: DateTimeParseException) {
            Instant.now()
        }
        return now.minus(2.minutes.toJavaDuration()).toString()
    }

    private fun songOf(json: JSONObject): ServerSong {
        val song = JellyfinResponseParser.parseSong(json)
        val source = json.optJSONArray("MediaSources")?.optJSONObject(0)
        val audio = source?.optJSONArray("MediaStreams").jsonObjects().firstOrNull { it.optString("Type") == "Audio" }
        val suffix = song.path.substringAfterLast('/').substringAfterLast('.', "").ifEmpty { source?.optString("Container").orEmpty() }
            .substringBefore(',').lowercase()
        val bitDepth = audio?.optInt("BitDepth", 0) ?: 0
        val codec = codecName(audio?.optString("Codec").orEmpty().ifEmpty { suffix }, isLossless = bitDepth > 0)
        return ServerSong(
            id = song.id,
            tags = songTags(
                title = song.title,
                credit = song.artist,
                artists = song.artists,
                album = song.album,
                albumArtist = song.albumArtist,
                albumKey = song.albumId?.let { "${server.id}/$it" },
                trackNumber = song.trackNumber,
                discNumber = song.discNumber,
                year = song.year,
                genre = song.genre,
                gainTrackDb = song.replayGainTrackDb,
                gainAlbumDb = song.replayGainAlbumDb,
            ),
            durationMs = song.duration,
            format = AudioFormat(
                codec,
                sampleRate = audio?.optInt("SampleRate", 0) ?: 0,
                bitDepth = if (codec in LOSSY_CODECS) 0 else bitDepth,
                bitrateKbps = audio?.optInt("BitRate", 0)?.takeIf { it > 0 }?.let { it / 1000 } ?: song.bitRate ?: 0,
                channels = audio?.optInt("Channels", 2) ?: 2,
            ),
            suffix = suffix,
            size = song.size ?: 0,
            addedMs = song.dateAdded,
            cover = coverOf(json),
            folderPath = song.path,
        )
    }

    /** The picture of the album is loaded once for all its songs. The tag behind the id changes with it. */
    private fun coverOf(json: JSONObject): String? {
        val albumTag = json.optString("AlbumPrimaryImageTag")
        if (albumTag.isNotEmpty()) return "${json.optString("AlbumId")}/$albumTag"
        val ownTag = json.optJSONObject("ImageTags")?.optString("Primary").orEmpty()
        return if (ownTag.isEmpty()) null else "${json.optString("Id")}/$ownTag"
    }

    override suspend fun ping() {
        get("/Users/$userId/Items", *SONGS, "Limit" to "1")
    }

    override suspend fun favorites(): Listing<Set<String>> {
        val ids = HashSet<String>()
        val isComplete = readPages("Filters" to "IsFavorite") { songs, _ -> songs.mapTo(ids) { it.optString("Id") } }
        return Listing(ids, isComplete)
    }

    override suspend fun setFavorite(songId: String, isFavorite: Boolean) =
        tell(if (isFavorite) "POST" else "DELETE", "/Users/$userId/FavoriteItems/$songId")

    private suspend fun tell(method: String, path: String, vararg parameters: Pair<String, String>) {
        val answer = ask(method, path, *parameters)
        // A proxy says the same while Jellyfin is away. Then this fails too.
        if (answer.status == 404 || answer.status == 400) ping() else answer.checked().json(ServerKind.Jellyfin)
    }

    override suspend fun playlists(): Listing<List<ServerPlaylist>> {
        val page = get("/Users/$userId/Items", "IncludeItemTypes" to "Playlist", "Recursive" to "true", "Fields" to "ChildCount,DateLastSaved", "SortBy" to "SortName")
        // Nothing that Jellyfin tells about a playlist changes for certain when its songs do.
        val playlists = page.items().filter(JellyfinResponseParser::isAudioPlaylist).map { ServerPlaylist(it.optString("Id"), it.optString("Name"), stamp = null) }
        return Listing(playlists, isComplete = page.total() == page.items().size)
    }

    override suspend fun playlistSongs(playlistId: String): Listing<List<String>> {
        val page = get("/Playlists/$playlistId/Items", "UserId" to userId)
        val songs = page.items().filter(JellyfinResponseParser::isAudioItem).map { it.optString("Id") }
        return Listing(songs, isComplete = page.total() == page.items().size)
    }

    override suspend fun lyrics(songId: String, artist: String, title: String): Lyrics? {
        val answer = http.ask(HttpRequest("${server.url}/Audio/$songId/Lyrics", headers = headers()))
        // Also from a server that is too old for lyrics.
        if (answer.status == 404) return null
        return JellyfinResponseParser.parseLyrics(answer.checked().json(ServerKind.Jellyfin)).toAppLyrics()?.copy(areFromRemote = true)
    }

    override suspend fun reportPlayback(songId: String, state: PlaybackState, positionMs: Long) {
        val body = JSONObject()
            .put("ItemId", songId)
            .put("MediaSourceId", songId)
            .put("PositionTicks", positionMs * TICKS_PER_MS)
            .put("IsPaused", state == PlaybackState.Paused)
            .put("CanSeek", true)
            .put("PlayMethod", "DirectPlay")
        val path = when (state) {
            PlaybackState.Started -> "/Sessions/Playing"
            PlaybackState.Playing, PlaybackState.Paused -> "/Sessions/Playing/Progress"
            PlaybackState.Stopped -> "/Sessions/Playing/Stopped"
        }
        request("POST", path, body = body)
    }

    override val countsReports get() = true

    override suspend fun countPlay(songId: String, atMs: Long) {
        tell("POST", "/Users/$userId/PlayedItems/$songId", "DatePlayed" to Instant.ofEpochMilli(atMs).toString())
    }

    override suspend fun signOut() {
        request("POST", "/Sessions/Logout")
    }

    override fun song(songId: String) = HttpRequest("${server.url}/Audio/$songId/stream?static=true", headers = headers())

    override fun cover(cover: String, sizePx: Int): HttpRequest {
        val (item, tag) = cover.split('/', limit = 2)
        return HttpRequest("${server.url}/Items/$item/Images/Primary?${query(listOf("maxWidth" to "$sizePx", "quality" to "90", "tag" to tag))}", headers = headers())
    }

    override suspend fun load(request: HttpRequest): ByteArray? = http.ask(request).also { if (it.status == 401) it.checked() }.picture()

    private fun headers() = mapOf("Authorization" to authorization(server.details.deviceId, token), "Accept" to "application/json")

    private suspend fun get(path: String, vararg parameters: Pair<String, String>): JSONObject =
        request("GET", path, *parameters).json(ServerKind.Jellyfin)

    private suspend fun request(method: String, path: String, vararg parameters: Pair<String, String>, body: JSONObject? = null): HttpResponse =
        ask(method, path, *parameters, body = body).checked()

    private suspend fun ask(method: String, path: String, vararg parameters: Pair<String, String>, body: JSONObject? = null): HttpResponse {
        val query = if (parameters.isEmpty()) "" else "?${query(parameters.asList())}"
        val headers = if (body == null) headers() else headers() + ("Content-Type" to "application/json")
        return http.ask(HttpRequest("${server.url}$path$query", method, headers, body?.toString()?.encodeToByteArray()))
    }

    companion object {
        private const val PAGE = 500
        private const val TICKS_PER_MS = 10_000L
        private val SONGS = arrayOf("IncludeItemTypes" to "Audio", "Recursive" to "true")

        /** Returns what to remember of the server, and the token that stands for the password from now on. */
        suspend fun signIn(http: Http, url: String, userName: String, password: String, deviceId: String): Pair<ServerDetails, String> {
            val info = http.ask(HttpRequest("$url/System/Info/Public"))
            val product = if (info.isSuccess) info.json(ServerKind.Jellyfin).optString("ProductName") else ""
            if (!product.startsWith("Jellyfin")) {
                throw ServerException(if (info.status >= 500) ServerProblem.Failed(info.status) else ServerProblem.NotA(ServerKind.Jellyfin))
            }
            val login = JSONObject().put("Username", userName).put("Pw", password).toString()
            val headers = mapOf("Authorization" to authorization(deviceId, null), "Content-Type" to "application/json")
            val answer = http.ask(HttpRequest("$url/Users/AuthenticateByName", "POST", headers, login.encodeToByteArray())).checked().json(ServerKind.Jellyfin)
            val details = ServerDetails("jellyfin", userId = answer.optJSONObject("User")?.optString("Id").orEmpty(), deviceId)
            val token = answer.optString("AccessToken")
            if (details.userId.isEmpty() || token.isEmpty() || token.any(Char::isISOControl)) throw ServerException(ServerProblem.NotA(ServerKind.Jellyfin))
            return details to token
        }

        private fun authorization(deviceId: String, token: String?): String =
            "MediaBrowser Client=\"PixelPlayer\", Device=\"${Host.current.device}\", DeviceId=\"$deviceId\", Version=\"1.0\"" +
                if (token == null) "" else ", Token=\"$token\""

        private fun HttpResponse.checked(): HttpResponse {
            if (isSuccess) return this
            throw ServerException(
                when (status) {
                    401 -> ServerProblem.WrongLogin
                    403 -> ServerProblem.NotAllowed
                    404, 405 -> ServerProblem.NotA(ServerKind.Jellyfin)
                    else -> ServerProblem.Failed(status)
                },
            )
        }

        /** Null if the server does not tell, which is not the same as none. */
        private fun JSONObject.total(): Int? = if (has("TotalRecordCount")) optInt("TotalRecordCount") else null

        private fun JSONObject.items(): List<JSONObject> =
            (optJSONArray("Items") ?: throw ServerException(ServerProblem.NotA(ServerKind.Jellyfin))).jsonObjects()
    }
}
