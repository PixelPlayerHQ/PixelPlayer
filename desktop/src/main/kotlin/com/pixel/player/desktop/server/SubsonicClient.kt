package com.pixel.player.desktop.server

import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.navidrome.model.NavidromeAlbum
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.NavidromeResponseParser
import com.pixel.player.data.network.navidrome.OpenSubsonicExtension
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.SubsonicErrorCode
import com.pixel.player.data.network.navidrome.SubsonicException
import com.pixel.player.data.network.navidrome.SubsonicLibrarySyncStrategy
import com.pixel.player.data.network.navidrome.SubsonicLyricLine
import com.pixel.player.data.network.navidrome.SubsonicLyricsSource
import com.pixel.player.data.network.navidrome.SubsonicScanStatus
import com.pixel.player.data.network.navidrome.SubsonicStructuredLyrics
import com.pixel.player.data.network.navidrome.jsonObjects
import com.pixel.player.data.network.navidrome.parseOpenSubsonicExtensions
import com.pixel.player.data.network.navidrome.parseRetryAfterSeconds
import com.pixel.player.data.network.navidrome.preferredLyrics
import com.pixel.player.data.repository.toAppLyrics
import com.pixel.player.desktop.library.logWarning
import com.pixel.player.desktop.model.AudioFormat
import java.security.MessageDigest
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Navidrome, Gonic, Airsonic, Nextcloud Music and everything else that speaks Subsonic. What a server
 * can do beyond that comes from OpenSubsonic's list of extensions; nothing of it is taken for granted.
 */
internal class SubsonicClient(
    private val http: Http,
    private val server: Server,
    private val password: String,
    /** Called when there is something new to remember about the server. */
    private val onDetails: (ServerDetails) -> Unit = {},
) : ServerClient {
    @Volatile private var method = NavidromeAuthMethod.fromStorageKey(server.details.auth)
    @Volatile private var capabilities = ServerCapabilities.fromJson(server.details.capabilities)

    /** Signs in and reads a first song. Returns what to remember. */
    suspend fun connect(): ServerDetails = guarded {
        val found = readCapabilities()
        call("search3", "query" to "\"\"", "artistCount" to "0", "albumCount" to "0", "songCount" to "1")
        details(found)
    }

    private fun details(capabilities: ServerCapabilities) =
        ServerDetails(product = capabilities.type.orEmpty(), auth = method.name, capabilities = capabilities.toJson())

    private suspend fun readCapabilities(): ServerCapabilities {
        val envelope = call("ping")
        val isOpen = envelope.optBoolean("openSubsonic", false)
        val extensions = if (isOpen) {
            callIfThere("getOpenSubsonicExtensions")?.optJSONArray("openSubsonicExtensions").let(::parseOpenSubsonicExtensions)
        } else {
            emptyMap()
        }
        val found = ServerCapabilities(
            openSubsonic = isOpen,
            type = envelope.optString("type").ifEmpty { null },
            serverVersion = envelope.optString("serverVersion").ifEmpty { null },
            apiVersion = envelope.optString("version").ifEmpty { null },
            extensions = extensions,
        )
        if (found != capabilities) {
            capabilities = found
            onDetails(details(found))
        }
        return found
    }

    // Songs

    override suspend fun readSongs(lastMark: String?, onPage: suspend (List<ServerSong>, Int?) -> Unit): SongPass = guarded {
        val abilities = readCapabilities()
        val before = scanStatus()
        val mark = mark(abilities, before)
        if (mark != null && mark == lastMark) return@guarded SongPass.Unchanged(mark)

        val total = before?.count?.toInt()
        val albums = albums()
        // One picture for all songs of an album is loaded once.
        val reader = SongReader(albums.mapNotNull { album -> album.coverArt?.let { album.id to it } }.toMap(), total, onPage)
        val isListed = when (val strategy = abilities.librarySync) {
            SubsonicLibrarySyncStrategy.AlbumWalk -> false
            is SubsonicLibrarySyncStrategy.SearchAll -> searchAll(strategy, total, reader)
        }
        if (!isListed) walkAlbums(albums.map { it.id }, reader)
        // While a server scans its files, it hides some of them.
        val isQuiet = before?.scanning != true && scanStatus() == before
        // Some do not count, or only what the last scan found new.
        val expected = total?.takeIf { it > 0 } ?: albums.sumOf { it.songCount }
        val isComplete = isQuiet && reader.count == expected
        SongPass.Everything(mark.takeIf { isComplete }, isComplete)
    }

    /** Null if there is no such song. */
    suspend fun titleOf(songId: String): String? = guarded {
        callIfThere("getSong", "id" to songId)?.optJSONObject("song")?.let { NavidromeResponseParser.parseSong(it).title }
    }

    private suspend fun scanStatus(): SubsonicScanStatus? = callIfThere("getScanStatus")?.let(NavidromeResponseParser::parseScanStatus)

    /** Changes with the library. Null for a server that does not tell when it looked at its files. */
    private suspend fun mark(abilities: ServerCapabilities, status: SubsonicScanStatus?): String? {
        val scannedAt = status?.lastScan
            ?: callIfThere("getIndexes")?.let { NavidromeResponseParser.parseArtistIndex(it, "indexes").lastModified }?.takeIf { it > 0 }
            ?: return null
        return "$READER_VERSION|${abilities.type}|${abilities.serverVersion}|$scannedAt|${status?.count}"
    }

    private suspend fun page(query: String, offset: Int, count: Int): List<JSONObject> = call(
        "search3", "query" to query, "artistCount" to "0", "albumCount" to "0", "songCount" to "$count", "songOffset" to "$offset",
    ).optJSONObject("searchResult3")?.optJSONArray("song").jsonObjects()

    /** Pages through a search for everything. False when the server does not list its songs that way. */
    private suspend fun searchAll(strategy: SubsonicLibrarySyncStrategy.SearchAll, total: Int?, reader: SongReader): Boolean {
        var query = strategy.query.value
        var first = page(query, 0, PAGE)
        if (first.isEmpty()) {
            query = strategy.fallbackQuery?.value ?: return false
            first = page(query, 0, PAGE)
            if (first.isEmpty()) return false
        }
        reader.take(first)
        // A short page is the last one, or from a server that gives fewer at a time than it is asked for.
        val step = first.size
        val parallel = if (step < PAGE) 1 else PARALLEL_PAGES
        var offset = step
        while (true) {
            val pages = coroutineScope { List(parallel) { async { page(query, offset + it * step, step) } }.awaitAll() }
            val isNew = reader.take(pages.flatten())
            if (pages.any { it.size < step }) break
            // The server does not know the offset.
            if (!isNew) return false
            offset += parallel * step
        }
        return strategy.stableOrder || total == null || reader.count >= total
    }

    private suspend fun walkAlbums(ids: List<String>, reader: SongReader) {
        for (some in ids.chunked(PARALLEL_ALBUMS)) {
            val songs = coroutineScope {
                some.map { async { call("getAlbum", "id" to it).optJSONObject("album")?.optJSONArray("song").jsonObjects() } }.awaitAll()
            }
            reader.take(songs.flatten())
        }
    }

    private suspend fun albums(): Collection<NavidromeAlbum> {
        val albums = LinkedHashMap<String, NavidromeAlbum>()
        try {
            var offset = 0
            do {
                val before = albums.size
                val page = call("getAlbumList2", "type" to "alphabeticalByName", "size" to "$PAGE", "offset" to "$offset")
                    .optJSONObject("albumList2")?.optJSONArray("album").jsonObjects()
                page.map(NavidromeResponseParser::parseAlbum).associateByTo(albums) { it.id }
                offset += page.size
                // Without a new one, the server does not know the offset.
            } while (page.size == PAGE && albums.size > before)
        } catch (e: SubsonicException) {
            logWarning("The server does not list its albums: ${e.code}")
        }
        return albums.values
    }

    /** Takes each song once, in whatever order they come. */
    private inner class SongReader(
        private val covers: Map<String, String>,
        private val total: Int?,
        private val onPage: suspend (List<ServerSong>, Int?) -> Unit,
    ) {
        private val seen = HashSet<String>()
        val count: Int get() = seen.size

        /** False if there was no new one. */
        suspend fun take(songs: List<JSONObject>): Boolean {
            val new = songs.filter { song -> song.optString("id").let { it.isNotEmpty() && seen.add(it) } }
            if (new.isNotEmpty()) onPage(new.map { songOf(it, covers) }, total)
            return new.isNotEmpty()
        }
    }

    private fun songOf(json: JSONObject, covers: Map<String, String>): ServerSong {
        val song = NavidromeResponseParser.parseSong(json)
        val suffix = (song.suffix ?: song.path.substringAfterLast('.', "")).lowercase()
        val bitDepth = json.optInt("bitDepth", 0)
        val codec = codecName(suffix, isLossless = bitDepth > 0 || (song.bitRate ?: 0) > MAX_LOSSY_KBPS)
        return ServerSong(
            id = song.id,
            tags = songTags(
                title = song.title,
                credit = song.artist,
                artists = song.artists.map { it.name },
                album = song.album,
                albumArtist = song.albumArtist ?: song.albumArtists.joinToString(", ") { it.name }.ifEmpty { null },
                albumKey = song.albumId?.let { "${server.id}/$it" },
                trackNumber = song.trackNumber,
                discNumber = song.discNumber,
                year = song.year,
                genre = song.genre,
                gainTrackDb = song.replayGain?.trackGain,
                gainAlbumDb = song.replayGain?.albumGain,
            ),
            durationMs = song.duration,
            format = AudioFormat(
                codec,
                sampleRate = json.optInt("samplingRate", 0),
                bitDepth = if (codec in LOSSY_CODECS) 0 else bitDepth,
                bitrateKbps = song.bitRate ?: 0,
                channels = json.optInt("channelCount", 2),
            ),
            suffix = suffix,
            size = song.size ?: 0,
            addedMs = song.created,
            cover = covers[song.albumId] ?: song.coverArt,
            folderPath = song.path,
        )
    }

    // Favorites and playlists

    override suspend fun ping() = guarded {
        call("ping")
        Unit
    }

    override suspend fun favorites(): Listing<Set<String>> = guarded {
        val answer = call("getStarred2")
        Listing(NavidromeResponseParser.parseStarred2(answer).songs.mapTo(HashSet()) { it.id }, isComplete = answer.has("starred2"))
    }

    override suspend fun setFavorite(songId: String, isFavorite: Boolean) = tell(if (isFavorite) "star" else "unstar", "id" to songId)

    private suspend fun tell(endpoint: String, vararg parameters: Pair<String, String>): Unit = guarded {
        try {
            call(endpoint, *parameters)
        } catch (e: SubsonicException) {
            if (!e.isNotFound) throw e
        }
    }

    override suspend fun playlists(): Listing<List<ServerPlaylist>> = guarded {
        val answer = call("getPlaylists")
        val playlists = NavidromeResponseParser.parsePlaylists(answer.optJSONObject("playlists")?.optJSONArray("playlist").jsonObjects())
            .filter { it.id.isNotEmpty() }
            .map { ServerPlaylist(it.id, it.name, if (it.changed > 0) "${it.changed}|${it.songCount}" else null) }
        Listing(playlists, isComplete = answer.has("playlists"))
    }

    override suspend fun playlistSongs(playlistId: String): Listing<List<String>> = guarded {
        val playlist = call("getPlaylist", "id" to playlistId).optJSONObject("playlist")
            ?: throw ServerException(ServerProblem.NotA(ServerKind.Subsonic))
        val songs = playlist.optJSONArray("entry").jsonObjects().map { it.optString("id") }
        Listing(songs, isComplete = playlist.optInt("songCount", songs.size) == songs.size)
    }

    // Lyrics

    override suspend fun lyrics(songId: String, artist: String, title: String): Lyrics? = guarded {
        val source = (capabilities ?: readCapabilities()).lyricsSource
        val structured = if (source == SubsonicLyricsSource.LEGACY) {
            null
        } else {
            val enhanced = listOf("enhanced" to "true").takeIf { source == SubsonicLyricsSource.STRUCTURED_ENHANCED }.orEmpty()
            callIfThere("getLyricsBySongId", "id" to songId, *enhanced.toTypedArray())?.let(NavidromeResponseParser::parseLyricsList)?.preferredLyrics()
        }
        (structured ?: plainLyrics(artist, title))?.toAppLyrics()?.copy(areFromRemote = true)
    }

    private suspend fun plainLyrics(artist: String, title: String): SubsonicStructuredLyrics? {
        val text = callIfThere("getLyrics", "artist" to artist, "title" to title)?.optJSONObject("lyrics")?.optString("value").orEmpty()
        if (text.isBlank()) return null
        return SubsonicStructuredLyrics(lang = null, synced = false, lines = text.lines().map { SubsonicLyricLine(it) })
    }

    // Playback

    override suspend fun reportPlayback(songId: String, state: PlaybackState, positionMs: Long) = guarded {
        if (capabilities?.supports(OpenSubsonicExtension.PLAYBACK_REPORT) == true) {
            val name = when (state) {
                PlaybackState.Started -> "starting"
                PlaybackState.Playing -> "playing"
                PlaybackState.Paused -> "paused"
                PlaybackState.Stopped -> "stopped"
            }
            // Plays are counted by countPlay(), which also works for those from before the connection was back.
            call(
                "reportPlayback", "mediaId" to songId, "mediaType" to "song", "positionMs" to "$positionMs", "state" to name,
                "playbackRate" to "1.0", "ignoreScrobble" to "true",
            )
        } else if (state == PlaybackState.Started) {
            call("scrobble", "id" to songId, "submission" to "false")
        }
        Unit
    }

    override val countsReports get() = false

    override suspend fun countPlay(songId: String, atMs: Long) = tell("scrobble", "id" to songId, "submission" to "true", "time" to "$atMs")

    /** Every request signs in by itself. */
    override suspend fun signOut() = Unit

    // Files

    override fun song(songId: String) = HttpRequest(mediaUrl("stream", "id" to songId, "format" to "raw"))

    override fun cover(cover: String, sizePx: Int) = HttpRequest(mediaUrl("getCoverArt", "id" to cover, "size" to "$sizePx"))

    override suspend fun load(request: HttpRequest): ByteArray? = guarded {
        val answer = http.ask(request)
        // The other servers answer with a picture that says that there is none.
        if (answer.isSuccess && answer.headers["content-type"]?.startsWith("image/") == false) {
            try {
                readEnvelope(answer)
            } catch (e: SubsonicException) {
                if (!e.isNotFound) throw e
            }
            null
        } else {
            answer.picture()
        }
    }

    private fun mediaUrl(endpoint: String, vararg parameters: Pair<String, String>) =
        "${server.url}/rest/$endpoint.view?${query(login(method) + parameters)}"

    // Requests

    private fun login(method: NavidromeAuthMethod): List<Pair<String, String>> = buildList {
        when (method) {
            NavidromeAuthMethod.TOKEN -> {
                val salt = UUID.randomUUID().toString().take(8)
                add("u" to server.userName)
                add("t" to MessageDigest.getInstance("MD5").digest("$password$salt".encodeToByteArray()).toHexString())
                add("s" to salt)
            }
            NavidromeAuthMethod.PASSWORD -> {
                add("u" to server.userName)
                add("p" to "enc:${password.encodeToByteArray().toHexString()}")
            }
            NavidromeAuthMethod.API_KEY -> add("apiKey" to password)
        }
        add("v" to "1.16.1")
        add("c" to "PixelPlayer")
    }

    /** Throws [SubsonicException] and [HttpStatusException], which [guarded] explains. */
    private suspend fun call(endpoint: String, vararg parameters: Pair<String, String>): JSONObject {
        val used = method
        return try {
            exchange(endpoint, used, parameters)
        } catch (e: SubsonicException) {
            // Servers that keep only hashes of passwords can't check a token.
            val wantsPassword = e.code == SubsonicErrorCode.TOKEN_AUTH_UNSUPPORTED || e.code == SubsonicErrorCode.AUTH_MECHANISM_UNSUPPORTED
            if (used != NavidromeAuthMethod.TOKEN || !wantsPassword) throw e
            exchange(endpoint, NavidromeAuthMethod.PASSWORD, parameters).also {
                method = NavidromeAuthMethod.PASSWORD
                capabilities?.let { onDetails(details(it)) }
            }
        }
    }

    /** Null when the server does not know [endpoint], or nothing of the kind is there. */
    private suspend fun callIfThere(endpoint: String, vararg parameters: Pair<String, String>): JSONObject? = try {
        call(endpoint, *parameters)
    } catch (e: HttpStatusException) {
        if (e.status in MISSING_STATUSES) null else throw e
    } catch (e: SubsonicException) {
        if (e.isAuthenticationFailure) throw e
        null
    }

    private suspend fun exchange(endpoint: String, method: NavidromeAuthMethod, parameters: Array<out Pair<String, String>>): JSONObject {
        val query = query(login(method) + ("f" to "json") + parameters)
        val url = "${server.url}/rest/$endpoint.view"
        // In a body, the login does not get into the log of a proxy.
        val request = if (capabilities?.usesFormPost == true) {
            HttpRequest(url, "POST", mapOf("Content-Type" to "application/x-www-form-urlencoded"), query.encodeToByteArray())
        } else {
            HttpRequest("$url?$query")
        }
        repeat(MAX_WAITS) {
            val answer = http.ask(request)
            if (answer.status != TOO_MANY_REQUESTS) return readEnvelope(answer)
            val wait = parseRetryAfterSeconds(answer.headers["retry-after"]) ?: 1
            if (wait > LONGEST_WAIT) throw HttpStatusException(answer.status, wait)
            delay(wait.seconds)
        }
        return readEnvelope(http.ask(request))
    }

    private fun readEnvelope(answer: HttpResponse): JSONObject {
        if (!answer.isSuccess) throw HttpStatusException(answer.status)
        val envelope = answer.json(ServerKind.Subsonic).optJSONObject("subsonic-response")
            ?: throw ServerException(ServerProblem.NotA(ServerKind.Subsonic))
        if (envelope.optString("status") == "ok") return envelope
        val error = envelope.optJSONObject("error")
        throw SubsonicException(error?.optInt("code", -1) ?: -1, error?.optString("message").orEmpty())
    }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: HttpStatusException) {
        throw ServerException(
            when (e.status) {
                401, 403, 407 -> ServerProblem.NotAllowed
                in MISSING_STATUSES -> ServerProblem.NotA(ServerKind.Subsonic)
                else -> ServerProblem.Failed(e.status)
            },
        )
    } catch (e: SubsonicException) {
        throw ServerException(
            when {
                e.isAuthenticationFailure -> ServerProblem.WrongLogin
                e.code == SubsonicErrorCode.NOT_AUTHORIZED -> ServerProblem.NotAllowed
                e.code == SubsonicErrorCode.SERVER_TOO_OLD || e.code == SubsonicErrorCode.CLIENT_TOO_OLD -> ServerProblem.TooOld
                else -> ServerProblem.Failed(0, e.serverMessage)
            },
        )
    }

    private companion object {
        /** Goes up when songs have to be read again although nothing changed on the server. */
        const val READER_VERSION = 1
        const val PAGE = 500
        const val PARALLEL_PAGES = 3
        const val PARALLEL_ALBUMS = 5
        const val MAX_LOSSY_KBPS = 520
        const val TOO_MANY_REQUESTS = 429
        const val MAX_WAITS = 2
        const val LONGEST_WAIT = 30L
        val MISSING_STATUSES = setOf(404, 405, 410, 501)
    }
}
