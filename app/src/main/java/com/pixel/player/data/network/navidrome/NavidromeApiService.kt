package com.pixel.player.data.network.navidrome

import com.pixel.player.data.navidrome.model.NavidromeAlbum
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.model.NavidromePlaylist
import com.pixel.player.data.navidrome.model.NavidromeSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Query/form parameters. A list, not a map, because Subsonic repeats keys (`id=a&id=b`). */
typealias SubsonicParams = List<Pair<String, String>>

/**
 * Navidrome/Subsonic API client.
 *
 * Implements the Subsonic API protocol with token-based authentication, falling back
 * to password authentication for servers that reject tokens (see [NavidromeAuthMethod]).
 * Compatible with Navidrome, Gonic, Airsonic, Nextcloud Music, and other
 * Subsonic-compatible servers.
 *
 * Transport rules:
 * - parameters are sent as a form POST body when the server lists the `formPost` extension,
 *   otherwise as GET query parameters, unless the URL would be longer than servers commonly
 *   accept. Nearly all servers read a form POST without announcing it; an endpoint that refuses
 *   one gets the long URL;
 * - a non-2xx status fails with [HttpStatusException] before any parsing; a `status="failed"`
 *   envelope fails with [SubsonicException];
 * - HTTP 429 is retried up to [MAX_RATE_LIMIT_RETRIES] times when `Retry-After` is short;
 * - authentication errors (40, 44) are never retried, since Navidrome locks out repeated failures.
 *
 * No OpenSubsonic extension is assumed. Feature calls that have a fallback ([getSongLyrics],
 * [reportNowPlaying], [savePlayQueueState], [loadPlayQueueState], [getArtistTopSongs]) pick the
 * path from [serverCapabilities] and degrade when the endpoint turns out to be missing
 * (see [isUnsupportedEndpointError]), so they work on legacy Subsonic/Airsonic too.
 *
 * One instance per account ([com.pixel.player.data.navidrome.NavidromeAccounts]).
 *
 * API Reference: https://opensubsonic.netlify.app/docs/
 */
class NavidromeApiService(
    baseOkHttpClient: OkHttpClient
) {

    companion object {
        private const val TAG = "NavidromeApi"
        private const val API_VERSION = "1.16.1"

        /** Constant `c` value: Navidrome keys per-player settings (transcoding, scrobbling) by it. */
        const val CLIENT_NAME = "PixelPlayer"
        private const val RESPONSE_FORMAT = "json"

        /** Servers and proxies commonly refuse request lines over 8 KB. */
        internal const val MAX_GET_URL_LENGTH = 6 * 1024

        internal const val MAX_RATE_LIMIT_RETRIES = 2
        /** Longer `Retry-After` waits fail immediately so the caller can reschedule. */
        internal const val MAX_RETRY_AFTER_SECONDS = 30L
        /** Wait used when a 429 has no `Retry-After` (Navidrome's cover-art limiter sends none). */
        internal const val DEFAULT_RETRY_AFTER_SECONDS = 1L
    }

    @Volatile
    private var credentials: NavidromeCredentials? = null

    @Volatile
    private var authMethod: NavidromeAuthMethod = NavidromeAuthMethod.TOKEN

    @Volatile
    private var capabilities: ServerCapabilities? = null

    /** Set when a response reports a `serverVersion` different from [capabilities]. */
    @Volatile
    private var capabilitiesStale = false

    private val capabilitiesMutex = Mutex()

    /** Endpoints this server answered with 404/405/410/501 during the current session. */
    private val missingEndpoints: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Endpoints that refused a form POST during the current session, on a server that doesn't list `formPost`. */
    private val formPostRefusals: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Notified when the client switches auth method after a server rejection, so the
     * choice can be persisted and reused on the next launch instead of re-discovered.
     */
    @Volatile
    var onAuthMethodChanged: ((NavidromeAuthMethod) -> Unit)? = null

    /** Notified when newly fetched [ServerCapabilities] differ from the cached ones, for persistence. */
    @Volatile
    var onCapabilitiesChanged: ((ServerCapabilities) -> Unit)? = null

    private val okHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * Set the server credentials for API calls.
     *
     * @param authMethod The auth method to start with. Pass the previously discovered
     *   method for a known server; [NavidromeAuthMethod.TOKEN] servers that reject
     *   tokens are detected on the first request.
     * @param capabilities Previously persisted capabilities of this server, if any.
     */
    fun setCredentials(
        credentials: NavidromeCredentials,
        authMethod: NavidromeAuthMethod = NavidromeAuthMethod.TOKEN,
        capabilities: ServerCapabilities? = null
    ) {
        this.credentials = credentials
        this.authMethod = authMethod
        this.capabilities = capabilities
        this.capabilitiesStale = false
        missingEndpoints.clear()
        formPostRefusals.clear()
        Timber.d("$TAG: Credentials set for server: ${credentials.normalizedServerUrl}, auth: $authMethod")
    }

    /**
     * Clear the stored credentials.
     */
    fun clearCredentials() {
        this.credentials = null
        this.authMethod = NavidromeAuthMethod.TOKEN
        this.capabilities = null
        this.capabilitiesStale = false
        missingEndpoints.clear()
        formPostRefusals.clear()
        Timber.d("$TAG: Credentials cleared")
    }

    /**
     * The auth method currently in use, after any server-driven fallback.
     */
    val activeAuthMethod: NavidromeAuthMethod
        get() = authMethod

    /**
     * Check if credentials are configured.
     */
    fun hasCredentials(): Boolean = credentials?.isValidFor(authMethod) == true

    /**
     * Get the current server URL.
     */
    fun getServerUrl(): String? = credentials?.normalizedServerUrl

    // ---------------------------------------------------------------------------------------
    // Capabilities
    // ---------------------------------------------------------------------------------------

    /** The cached capabilities, without any network call. */
    val cachedCapabilities: ServerCapabilities?
        get() = capabilities

    /** Whether the cached capabilities list [extension] at [minVersion] or newer. */
    fun supports(extension: String, minVersion: Int = 1): Boolean =
        capabilities?.supports(extension, minVersion) == true

    /**
     * The server's capabilities: cached, or fetched with `ping` + `getOpenSubsonicExtensions`
     * when unknown, when a response reported a new `serverVersion`, or when [forceRefresh].
     */
    suspend fun serverCapabilities(forceRefresh: Boolean = false): Result<ServerCapabilities> {
        capabilities?.takeIf { !forceRefresh && !capabilitiesStale }?.let { return Result.success(it) }
        return capabilitiesMutex.withLock {
            capabilities?.takeIf { !forceRefresh && !capabilitiesStale }?.let { return@withLock Result.success(it) }
            val forCredentials = credentials
            fetchCapabilities().onSuccess { fetched ->
                if (credentials !== forCredentials) return@onSuccess
                val previous = capabilities
                capabilities = fetched
                capabilitiesStale = false
                if (fetched != previous) onCapabilitiesChanged?.invoke(fetched)
            }
        }
    }

    private suspend fun fetchCapabilities(): Result<ServerCapabilities> {
        val envelope = call("ping").getOrElse { return Result.failure(it) }
        val openSubsonic = envelope.optBoolean("openSubsonic", false)
        val extensions = if (openSubsonic) {
            getOpenSubsonicExtensions().getOrElse { error ->
                if (!isExtensionListUnavailable(error)) return Result.failure(error)
                emptyMap()
            }
        } else {
            emptyMap()
        }
        return Result.success(capabilitiesFromEnvelope(envelope, extensions))
    }

    /**
     * Reads a server's capabilities without credentials, for the login screen (e.g. to offer
     * API-key auth). The `ping` envelope carries `openSubsonic`/`type`/`serverVersion` even when
     * it reports the missing credentials, and `getOpenSubsonicExtensions` needs no auth.
     * Doesn't change this client's state.
     */
    suspend fun probeServer(serverUrl: String): Result<ServerCapabilities> = try {
        val baseUrl = NavidromeCredentials(serverUrl, "", "").normalizedServerUrl
        val envelope = readEnvelope(execute(unauthenticatedRequest(baseUrl, "ping")))
        val openSubsonic = envelope.optBoolean("openSubsonic", false)
        val extensions = if (openSubsonic) {
            try {
                val response = readEnvelope(execute(unauthenticatedRequest(baseUrl, "getOpenSubsonicExtensions")))
                parseOpenSubsonicExtensions(response.optJSONArray("openSubsonicExtensions"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isExtensionListUnavailable(e)) throw e
                emptyMap()
            }
        } else {
            emptyMap()
        }
        Result.success(capabilitiesFromEnvelope(envelope, extensions))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun unauthenticatedRequest(baseUrl: String, endpoint: String): Request {
        val url = "$baseUrl/rest/$endpoint.view".toHttpUrl().newBuilder()
            .addQueryParameter("v", API_VERSION)
            .addQueryParameter("c", CLIENT_NAME)
            .addQueryParameter("f", RESPONSE_FORMAT)
            .build()
        return Request.Builder().url(url).header("Accept", "application/json").get().build()
    }

    /** Servers that flag openSubsonic but lack `getOpenSubsonicExtensions` support no extensions. */
    private fun isExtensionListUnavailable(error: Throwable): Boolean =
        error is SubsonicException || isUnsupportedEndpointError(error)

    private fun capabilitiesFromEnvelope(envelope: JSONObject, extensions: Map<String, List<Int>>) =
        ServerCapabilities(
            openSubsonic = envelope.optBoolean("openSubsonic", false),
            type = envelope.optString("type").ifEmpty { null },
            serverVersion = envelope.optString("serverVersion").ifEmpty { null },
            apiVersion = envelope.optString("version").ifEmpty { null },
            extensions = extensions
        )

    /** Cached capabilities, fetching them once if unknown; null when the server can't be reached. */
    private suspend fun capabilitiesOrNull(): ServerCapabilities? = serverCapabilities().getOrNull()

    // ---------------------------------------------------------------------------------------
    // Transport
    // ---------------------------------------------------------------------------------------

    private fun requireCredentials(): NavidromeCredentials =
        credentials ?: throw IllegalStateException("No credentials configured")

    /** `u` (not with an API key), auth, `v`, `c` — sent with every request and media URL. */
    private fun baseParams(cred: NavidromeCredentials, method: NavidromeAuthMethod): SubsonicParams =
        buildList {
            if (method != NavidromeAuthMethod.API_KEY) add("u" to cred.username)
            subsonicAuthParams(cred.password, method).forEach { (key, value) -> add(key to value) }
            add("v" to API_VERSION)
            add("c" to CLIENT_NAME)
        }

    /** A GET URL for [endpoint] with credentials, for media endpoints handed to players/loaders. */
    private fun buildMediaUrl(endpoint: String, params: SubsonicParams): String {
        val cred = requireCredentials()
        val builder = "${cred.normalizedServerUrl}/rest/$endpoint.view".toHttpUrl().newBuilder()
        (baseParams(cred, authMethod) + params).forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    internal fun buildRequest(
        endpoint: String,
        params: SubsonicParams,
        method: NavidromeAuthMethod = authMethod,
        formPost: Boolean = supports(OpenSubsonicExtension.FORM_POST)
    ): Request {
        val cred = requireCredentials()
        val url = "${cred.normalizedServerUrl}/rest/$endpoint.view".toHttpUrl()
        val allParams = baseParams(cred, method) + ("f" to RESPONSE_FORMAT) + params
        val builder = Request.Builder().header("Accept", "application/json")
        if (!formPost) {
            val getUrl = url.newBuilder().apply {
                allParams.forEach { (key, value) -> addQueryParameter(key, value) }
            }.build()
            if (getUrl.toString().length <= MAX_GET_URL_LENGTH || endpoint in formPostRefusals) {
                return builder.url(getUrl).get().build()
            }
        }
        val body = FormBody.Builder().apply {
            allParams.forEach { (key, value) -> add(key, value) }
        }.build()
        return builder.url(url).post(body).build()
    }

    /** Sends one request; a long one the server won't take as a form POST is sent again as a GET. */
    private suspend fun exchange(endpoint: String, params: SubsonicParams, method: NavidromeAuthMethod): JSONObject {
        val request = buildRequest(endpoint, params, method)
        try {
            return parseEnvelope(execute(request))
        } catch (e: Exception) {
            val isUnannouncedPost = request.method == "POST" && !supports(OpenSubsonicExtension.FORM_POST)
            if (!isUnannouncedPost || !isFormPostRefusal(e)) throw e
            Timber.w("$TAG: $endpoint refused a form POST (${e.message}), sending a GET")
        }
        formPostRefusals += endpoint
        return parseEnvelope(execute(buildRequest(endpoint, params, method)))
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { continuation ->
            val call = okHttpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use {
                            if (!it.isSuccessful) {
                                throw HttpStatusException(
                                    status = it.code,
                                    retryAfterSeconds = parseRetryAfterSeconds(it.header("Retry-After"))
                                )
                            }
                            val body = it.body.string()
                            if (continuation.isActive) continuation.resume(body)
                        }
                    } catch (e: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    /**
     * Parse and validate a Subsonic API JSON response, returning the `subsonic-response` object.
     */
    private fun parseEnvelope(raw: String): JSONObject {
        val envelope = readEnvelope(raw)

        val serverVersion = envelope.optString("serverVersion")
        val cached = capabilities
        if (cached != null && serverVersion.isNotEmpty() && serverVersion != cached.serverVersion) {
            capabilitiesStale = true
        }

        if (envelope.optString("status", "failed") != "ok") {
            val error = envelope.optJSONObject("error")
            throw SubsonicException(
                code = error?.optInt("code", -1) ?: -1,
                serverMessage = error?.optString("message", "Unknown error") ?: "Unknown error"
            )
        }
        return envelope
    }

    private fun readEnvelope(raw: String): JSONObject {
        val response = try {
            JSONObject(raw)
        } catch (e: JSONException) {
            throw xmlFailure(raw) ?: e
        }
        return response.optJSONObject("subsonic-response")
            ?: throw SubsonicInvalidResponseException("Invalid response: missing subsonic-response")
    }

    /** One logical request, retrying only HTTP 429 with a short `Retry-After`. */
    private suspend fun send(endpoint: String, params: SubsonicParams, method: NavidromeAuthMethod): JSONObject {
        var rateLimitRetries = 0
        while (true) {
            try {
                return exchange(endpoint, params, method)
            } catch (e: HttpStatusException) {
                val waitMs = rateLimitRetryDelayMs(e, rateLimitRetries) ?: throw e
                rateLimitRetries++
                delay(waitMs)
            }
        }
    }

    private suspend fun attempt(
        endpoint: String,
        params: SubsonicParams,
        method: NavidromeAuthMethod
    ): Result<JSONObject> = try {
        Result.success(send(endpoint, params, method))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is HttpStatusException && isUnsupportedEndpointError(e)) missingEndpoints += endpoint
        Result.failure(e)
    }

    /** Whether [endpoint] answered 404/405/410/501 earlier in this session. */
    fun isEndpointMissing(endpoint: String): Boolean = endpoint in missingEndpoints

    /**
     * Make a request and parse the response.
     *
     * Servers that store only password hashes (Nextcloud/ownCloud Music) reject the
     * token/salt parameters instead of checking them, so a single rejection switches
     * this client to password auth for the rest of the session and retries once.
     */
    private suspend fun call(endpoint: String, params: SubsonicParams = emptyList()): Result<JSONObject> {
        val method = authMethod
        val result = attempt(endpoint, params, method)

        val error = result.exceptionOrNull()
        if (error is SubsonicException && shouldFallBackToPasswordAuth(error, method)) {
            Timber.w("$TAG: Server rejected token auth (${error.serverMessage}), retrying with password auth")
            authMethod = NavidromeAuthMethod.PASSWORD
            onAuthMethodChanged?.invoke(NavidromeAuthMethod.PASSWORD)
            return attempt(endpoint, params, NavidromeAuthMethod.PASSWORD)
        }

        return result
    }

    private suspend fun callUnit(endpoint: String, params: SubsonicParams = emptyList()): Result<Unit> =
        call(endpoint, params).map { }

    // ---------------------------------------------------------------------------------------
    // System
    // ---------------------------------------------------------------------------------------

    /**
     * Ping the server to test connectivity and authentication.
     */
    suspend fun ping(): Result<Boolean> = call("ping").map { true }

    /**
     * Get server license information.
     */
    suspend fun getLicense(): Result<JSONObject> = call("getLicense")

    /**
     * OpenSubsonic `tokenInfo` (part of `apiKeyAuthentication`): the user an API key belongs to,
     * or null when the server didn't say.
     */
    suspend fun getTokenInfoUsername(): Result<String?> =
        call("tokenInfo").map { it.optJSONObject("tokenInfo")?.optString("username")?.ifEmpty { null } }

    /** `getOpenSubsonicExtensions`: extension name to supported versions. */
    suspend fun getOpenSubsonicExtensions(): Result<Map<String, List<Int>>> =
        call("getOpenSubsonicExtensions").map { parseOpenSubsonicExtensions(it.optJSONArray("openSubsonicExtensions")) }

    /** `getScanStatus`; Navidrome adds `lastScan`, `count`, `folderCount` and `scanType`. */
    suspend fun getScanStatus(): Result<SubsonicScanStatus> =
        call("getScanStatus").map(NavidromeResponseParser::parseScanStatus)

    // ---------------------------------------------------------------------------------------
    // Browsing
    // ---------------------------------------------------------------------------------------

    /**
     * Get all music folders (libraries) configured on the server.
     */
    suspend fun getMusicFolders(): Result<List<JSONObject>> =
        call("getMusicFolders").map { response ->
            response.optJSONObject("musicFolders")?.optJSONArray("musicFolder").jsonObjects()
        }

    /**
     * `getArtists` (ID3) with the index's `lastModified`. Navidrome answers error 70 for a
     * library without artists; that is returned as an empty index.
     */
    suspend fun getArtists(musicFolderId: String? = null): Result<SubsonicArtistIndex> {
        val params = buildList { musicFolderId?.let { add("musicFolderId" to it) } }
        return call("getArtists", params)
            .map { NavidromeResponseParser.parseArtistIndex(it, "artists") }
            .recoverCatching { error ->
                if (error is SubsonicException && error.isNotFound) SubsonicArtistIndex() else throw error
            }
    }

    /**
     * `getIndexes` (folder-based). With [ifModifiedSince] (epoch ms) the server returns no
     * artists when the library hasn't changed since, but still reports `lastModified`.
     */
    suspend fun getIndexes(
        musicFolderId: String? = null,
        ifModifiedSince: Long? = null
    ): Result<SubsonicArtistIndex> {
        val params = buildList {
            musicFolderId?.let { add("musicFolderId" to it) }
            ifModifiedSince?.let { add("ifModifiedSince" to it.toString()) }
        }
        return call("getIndexes", params).map { NavidromeResponseParser.parseArtistIndex(it, "indexes") }
    }

    /**
     * Get albums by an artist.
     */
    suspend fun getArtist(id: String): Result<JSONObject> = call("getArtist", listOf("id" to id))

    /**
     * `getAlbumList2` (ID3 tags).
     *
     * @param size Albums per page (max 500)
     * @param genre Required for [SubsonicAlbumListType.BY_GENRE]
     * @param fromYear Required for [SubsonicAlbumListType.BY_YEAR]
     * @param toYear Required for [SubsonicAlbumListType.BY_YEAR]
     */
    suspend fun getAlbumList2(
        type: SubsonicAlbumListType,
        size: Int = 50,
        offset: Int = 0,
        musicFolderId: String? = null,
        genre: String? = null,
        fromYear: Int? = null,
        toYear: Int? = null
    ): Result<List<NavidromeAlbum>> {
        val params = buildList {
            add("type" to type.value)
            add("size" to size.toString())
            add("offset" to offset.toString())
            musicFolderId?.let { add("musicFolderId" to it) }
            genre?.let { add("genre" to it) }
            fromYear?.let { add("fromYear" to it.toString()) }
            toYear?.let { add("toYear" to it.toString()) }
        }
        return call("getAlbumList2", params).map { response ->
            NavidromeResponseParser.parseAlbums(response.optJSONObject("albumList2")?.optJSONArray("album").jsonObjects())
        }
    }

    /**
     * Get songs in an album.
     */
    suspend fun getAlbum(id: String): Result<List<JSONObject>> =
        call("getAlbum", listOf("id" to id)).map { response ->
            response.optJSONObject("album")?.optJSONArray("song").jsonObjects()
        }

    /**
     * Get song details.
     */
    suspend fun getSong(id: String): Result<JSONObject> = call("getSong", listOf("id" to id))

    // ---------------------------------------------------------------------------------------
    // Playlists
    // ---------------------------------------------------------------------------------------

    /**
     * Get all playlists.
     */
    suspend fun getPlaylists(): Result<List<JSONObject>> =
        call("getPlaylists").map { response ->
            val playlists = response.optJSONObject("playlists")?.optJSONArray("playlist")
                ?: response.optJSONArray("playlist")
            playlists.jsonObjects()
        }

    /**
     * Get playlist details with songs. An answer without a playlist is a failure, not an empty playlist.
     */
    suspend fun getPlaylist(id: String): Result<Pair<JSONObject, List<JSONObject>>> =
        call("getPlaylist", listOf("id" to id)).mapCatching { response ->
            val playlist = response.optJSONObject("playlist")
                ?: throw SubsonicInvalidResponseException("Invalid response: missing playlist")
            val songs = playlist.optJSONArray("entry") ?: playlist.optJSONArray("song")
            Pair(playlist, songs.jsonObjects())
        }

    /** `createPlaylist`; returns the new playlist when the server reports it (API 1.14+). */
    suspend fun createPlaylist(name: String, songIds: List<String> = emptyList()): Result<NavidromePlaylist?> =
        call("createPlaylist", listOf("name" to name) + songIds.map { "songId" to it })
            .map(::parsePlaylistResponse)

    /** Replaces every song of [playlistId] (`createPlaylist?playlistId=`). */
    suspend fun replacePlaylistSongs(playlistId: String, songIds: List<String>): Result<NavidromePlaylist?> =
        call("createPlaylist", listOf("playlistId" to playlistId) + songIds.map { "songId" to it })
            .map(::parsePlaylistResponse)

    /**
     * `updatePlaylist`.
     *
     * @param songIndexesToRemove 0-based positions in the playlist as it was before this call.
     */
    suspend fun updatePlaylist(
        playlistId: String,
        name: String? = null,
        comment: String? = null,
        public: Boolean? = null,
        songIdsToAdd: List<String> = emptyList(),
        songIndexesToRemove: List<Int> = emptyList()
    ): Result<Unit> {
        val params = buildList {
            add("playlistId" to playlistId)
            name?.let { add("name" to it) }
            comment?.let { add("comment" to it) }
            public?.let { add("public" to it.toString()) }
            songIdsToAdd.forEach { add("songIdToAdd" to it) }
            songIndexesToRemove.forEach { add("songIndexToRemove" to it.toString()) }
        }
        return callUnit("updatePlaylist", params)
    }

    suspend fun deletePlaylist(playlistId: String): Result<Unit> =
        callUnit("deletePlaylist", listOf("id" to playlistId))

    private fun parsePlaylistResponse(response: JSONObject): NavidromePlaylist? =
        response.optJSONObject("playlist")?.let(NavidromeResponseParser::parsePlaylist)

    // ---------------------------------------------------------------------------------------
    // Searching and lists
    // ---------------------------------------------------------------------------------------

    /**
     * Search for songs, albums, and artists.
     * Uses search3 (ID3 tags) for better metadata.
     *
     * @param query Search query
     * @param artistCount Max artists to return
     * @param albumCount Max albums to return
     * @param songCount Max songs to return
     */
    suspend fun search3(
        query: String,
        artistCount: Int = 10,
        albumCount: Int = 20,
        songCount: Int = 30
    ): Result<JSONObject> = call(
        "search3",
        listOf(
            "query" to query,
            "artistCount" to artistCount.toString(),
            "albumCount" to albumCount.toString(),
            "songCount" to songCount.toString()
        )
    )

    /**
     * One page of `search3` songs, with artists and albums suppressed. For a full-library
     * listing pass [SubsonicSearchAllQuery.value] as [query] and page with [songOffset].
     */
    suspend fun search3Songs(
        query: String,
        songCount: Int,
        songOffset: Int = 0,
        musicFolderId: String? = null
    ): Result<List<NavidromeSong>> {
        val params = buildList {
            add("query" to query)
            add("artistCount" to "0")
            add("albumCount" to "0")
            add("songCount" to songCount.toString())
            add("songOffset" to songOffset.toString())
            musicFolderId?.let { add("musicFolderId" to it) }
        }
        return call("search3", params).map { NavidromeResponseParser.parseSongContainer(it, "searchResult3") }
    }

    /**
     * Search for songs only.
     */
    suspend fun searchSongs(query: String, count: Int = 30): Result<List<JSONObject>> =
        search3(query, artistCount = 0, albumCount = 0, songCount = count).map { response ->
            response.optJSONObject("searchResult3")?.optJSONArray("song").jsonObjects()
        }

    /**
     * Search for albums only.
     */
    suspend fun searchAlbums(query: String, count: Int = 20): Result<List<JSONObject>> =
        search3(query, artistCount = 0, albumCount = count, songCount = 0).map { response ->
            response.optJSONObject("searchResult3")?.optJSONArray("album").jsonObjects()
        }

    /**
     * Search for artists only.
     */
    suspend fun searchArtists(query: String, count: Int = 10): Result<List<JSONObject>> =
        search3(query, artistCount = count, albumCount = 0, songCount = 0).map { response ->
            response.optJSONObject("searchResult3")?.optJSONArray("artist").jsonObjects()
        }

    /** `getStarred2`: starred artists, albums and songs, each with its `starred` time. */
    suspend fun getStarred2(musicFolderId: String? = null): Result<SubsonicStarred> {
        val params = buildList { musicFolderId?.let { add("musicFolderId" to it) } }
        return call("getStarred2", params).map(NavidromeResponseParser::parseStarred2)
    }

    /** `getRandomSongs` (Navidrome caps [size] at 500). */
    suspend fun getRandomSongs(
        size: Int = 50,
        genre: String? = null,
        fromYear: Int? = null,
        toYear: Int? = null,
        musicFolderId: String? = null
    ): Result<List<NavidromeSong>> {
        val params = buildList {
            add("size" to size.toString())
            genre?.let { add("genre" to it) }
            fromYear?.let { add("fromYear" to it.toString()) }
            toYear?.let { add("toYear" to it.toString()) }
            musicFolderId?.let { add("musicFolderId" to it) }
        }
        return call("getRandomSongs", params).map { NavidromeResponseParser.parseSongContainer(it, "randomSongs") }
    }

    /** `getSimilarSongs2` (ID3). Navidrome accepts artist, album, song and playlist ids. */
    suspend fun getSimilarSongs2(id: String, count: Int = 50): Result<List<NavidromeSong>> =
        call("getSimilarSongs2", listOf("id" to id, "count" to count.toString()))
            .map { NavidromeResponseParser.parseSongContainer(it, "similarSongs2") }

    /** `getSimilarSongs` (folder-based). */
    suspend fun getSimilarSongs(id: String, count: Int = 50): Result<List<NavidromeSong>> =
        call("getSimilarSongs", listOf("id" to id, "count" to count.toString()))
            .map { NavidromeResponseParser.parseSongContainer(it, "similarSongs") }

    /**
     * `getTopSongs` by artist name, or by [artistId] when the server lists `topSongsByArtistId`.
     */
    suspend fun getTopSongs(
        artistName: String? = null,
        artistId: String? = null,
        count: Int = 50
    ): Result<List<NavidromeSong>> {
        require(artistName != null || artistId != null) { "artistName or artistId is required" }
        val params = buildList {
            artistName?.let { add("artist" to it) }
            artistId?.let { add("id" to it) }
            add("count" to count.toString())
        }
        return call("getTopSongs", params).map { NavidromeResponseParser.parseSongContainer(it, "topSongs") }
    }

    // ---------------------------------------------------------------------------------------
    // Media URLs
    // ---------------------------------------------------------------------------------------

    /**
     * Build a streaming URL for a song.
     * This returns a URL that can be passed directly to ExoPlayer.
     *
     * @param songId The song ID
     * @param maxBitRate Maximum bitrate in kbps (0 = no limit)
     * @param format Target format (e.g., "mp3"; "raw" disables transcoding)
     * @param timeOffsetSeconds Start offset; sent only when the server lists `transcodeOffset`,
     *   otherwise callers seek with Range requests
     */
    fun getStreamUrl(
        songId: String,
        maxBitRate: Int = 0,
        format: String? = null,
        timeOffsetSeconds: Int? = null
    ): String = buildMediaUrl(
        "stream",
        buildList {
            add("id" to songId)
            if (maxBitRate > 0) add("maxBitRate" to maxBitRate.toString())
            format?.let { add("format" to it) }
            if (timeOffsetSeconds != null && supports(OpenSubsonicExtension.TRANSCODE_OFFSET)) {
                add("timeOffset" to timeOffsetSeconds.toString())
            }
        }
    )

    /**
     * Build a cover art URL.
     *
     * @param coverArtId The cover art ID (usually same as song/album ID)
     * @param size Desired size in pixels, or 0 to leave the artwork at its original size
     */
    fun getCoverArtUrl(coverArtId: String, size: Int = 500): String = buildMediaUrl(
        "getCoverArt",
        buildList {
            add("id" to coverArtId)
            if (size > 0) add("size" to size.toString())
        }
    )

    /**
     * An artist's top songs: by [artistId] when the server lists `topSongsByArtistId`,
     * otherwise by [artistName] (the only form legacy servers know).
     */
    suspend fun getArtistTopSongs(artistId: String?, artistName: String?, count: Int = 50): Result<List<NavidromeSong>> {
        val byId = artistId != null && capabilitiesOrNull()?.topSongsByArtistId == true
        return when {
            byId -> getTopSongs(artistId = artistId, count = count)
            artistName != null -> getTopSongs(artistName = artistName, count = count)
            else -> Result.success(emptyList())
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lyrics
    // ---------------------------------------------------------------------------------------

    /**
     * Lyrics for a song from whatever the server offers: every `getLyricsBySongId` entry when
     * `songLyrics` is listed (enhanced for v2), otherwise — or when that yields nothing or the
     * endpoint is missing — legacy `getLyrics(artist, title)` as one unsynced entry.
     * Empty when the server has no lyrics.
     */
    suspend fun getSongLyrics(songId: String, artist: String?, title: String?): Result<List<SubsonicStructuredLyrics>> {
        val source = capabilitiesOrNull()?.lyricsSource ?: SubsonicLyricsSource.LEGACY
        if (source != SubsonicLyricsSource.LEGACY && !isEndpointMissing("getLyricsBySongId")) {
            val structured = getLyricsBySongId(songId, enhanced = source == SubsonicLyricsSource.STRUCTURED_ENHANCED)
            val error = structured.exceptionOrNull()
            when {
                error == null && structured.getOrThrow().any { it.lines.isNotEmpty() } -> return structured
                error != null && !isUnsupportedOrNotFoundError(error) -> return structured
            }
        }
        if (artist.isNullOrBlank() && title.isNullOrBlank()) return Result.success(emptyList())
        return getLyrics(artist, title).map { text -> listOfNotNull(legacyLyricsEntry(text)) }
            .recoverCatching { error -> if (isUnsupportedOrNotFoundError(error)) emptyList() else throw error }
    }

    /**
     * Legacy `getLyrics` by artist and title; returns the plain text, empty when none.
     */
    suspend fun getLyrics(artist: String? = null, title: String? = null): Result<String> {
        val params = buildList {
            artist?.let { add("artist" to it) }
            title?.let { add("title" to it) }
        }
        return call("getLyrics", params).map { response ->
            response.optJSONObject("lyrics")?.optString("value", "") ?: ""
        }
    }

    /**
     * Every structured lyrics entry for a song (OpenSubsonic `songLyrics`). Pass [enhanced]
     * only when the server lists `songLyrics` version 2; it adds `kind`, `line.end` and cue timing.
     */
    suspend fun getLyricsBySongId(songId: String, enhanced: Boolean = false): Result<List<SubsonicStructuredLyrics>> {
        val params = buildList {
            add("id" to songId)
            if (enhanced) add("enhanced" to "true")
        }
        return call("getLyricsBySongId", params).map(NavidromeResponseParser::parseLyricsList)
    }

    // ---------------------------------------------------------------------------------------
    // Annotation and playback
    // ---------------------------------------------------------------------------------------

    /**
     * Reports playback timeline state for a song.
     * OpenSubsonic extension: playbackReport. Pass [ignoreScrobble] = true when plays are
     * counted with a separate [scrobble] call, or Navidrome counts them twice.
     */
    suspend fun reportPlayback(
        mediaId: String,
        mediaType: String = "song",
        positionMs: Long,
        state: String,
        playbackRate: Float = 1.0f,
        ignoreScrobble: Boolean = false
    ): Result<Unit> = callUnit(
        "reportPlayback",
        listOf(
            "mediaId" to mediaId,
            "mediaType" to mediaType,
            "positionMs" to positionMs.toString(),
            "state" to state,
            "playbackRate" to playbackRate.toString(),
            "ignoreScrobble" to ignoreScrobble.toString()
        )
    )

    /**
     * Reports playback state with `reportPlayback` when the server supports it; otherwise, or when
     * the endpoint is missing, sends `scrobble(submission=false)` for the `starting`/`playing` states
     * (legacy servers have no paused/stopped report, so those succeed without a request).
     */
    suspend fun reportNowPlaying(
        mediaId: String,
        positionMs: Long,
        state: String,
        playbackRate: Float = 1.0f,
        ignoreScrobble: Boolean = false
    ): Result<Unit> {
        val caps = capabilitiesOrNull()
        val tryReport = caps?.nowPlayingSource != SubsonicNowPlayingSource.SCROBBLE &&
            !isEndpointMissing("reportPlayback")
        if (tryReport) {
            val result = reportPlayback(
                mediaId = mediaId,
                positionMs = positionMs,
                state = state,
                playbackRate = playbackRate,
                ignoreScrobble = ignoreScrobble
            )
            val error = result.exceptionOrNull()
            if (error == null || !isUnsupportedEndpointError(error)) return result
        }
        return if (state == "starting" || state == "playing") {
            scrobble(id = mediaId, submission = false)
        } else {
            Result.success(Unit)
        }
    }

    /**
     * `scrobble`: `submission=false` marks "now playing", `true` counts a play.
     *
     * @param timeMs When the song was played, in epoch ms; needed for delayed (offline) scrobbles.
     */
    suspend fun scrobble(id: String, submission: Boolean = true, timeMs: Long? = null): Result<Unit> {
        val params = buildList {
            add("id" to id)
            add("submission" to submission.toString())
            timeMs?.let { add("time" to it.toString()) }
        }
        return callUnit("scrobble", params)
    }

    /**
     * Star songs ([ids]), albums and artists in one call. Navidrome also accepts album,
     * artist and playlist ids in [ids] and ignores unknown ones.
     */
    suspend fun star(
        ids: List<String> = emptyList(),
        albumIds: List<String> = emptyList(),
        artistIds: List<String> = emptyList()
    ): Result<Unit> = annotate("star", ids, albumIds, artistIds)

    /** Unstar songs ([ids]), albums and artists in one call. */
    suspend fun unstar(
        ids: List<String> = emptyList(),
        albumIds: List<String> = emptyList(),
        artistIds: List<String> = emptyList()
    ): Result<Unit> = annotate("unstar", ids, albumIds, artistIds)

    private suspend fun annotate(
        endpoint: String,
        ids: List<String>,
        albumIds: List<String>,
        artistIds: List<String>
    ): Result<Unit> {
        if (ids.isEmpty() && albumIds.isEmpty() && artistIds.isEmpty()) return Result.success(Unit)
        val params = ids.map { "id" to it } + albumIds.map { "albumId" to it } + artistIds.map { "artistId" to it }
        return callUnit(endpoint, params)
    }

    /** `setRating`: [rating] 1-5, or 0 to clear. */
    suspend fun setRating(id: String, rating: Int): Result<Unit> {
        require(rating in 0..5) { "rating must be 0-5" }
        return callUnit("setRating", listOf("id" to id, "rating" to rating.toString()))
    }

    // ---------------------------------------------------------------------------------------
    // Play queue
    // ---------------------------------------------------------------------------------------

    /** `getPlayQueue`; null when the server has no queue element. */
    suspend fun getPlayQueue(): Result<SubsonicPlayQueue?> =
        call("getPlayQueue").map { NavidromeResponseParser.parsePlayQueue(it, "playQueue") }

    /** `getPlayQueueByIndex` (extension `indexBasedQueue`). */
    suspend fun getPlayQueueByIndex(): Result<SubsonicPlayQueue?> =
        call("getPlayQueueByIndex").map { NavidromeResponseParser.parsePlayQueue(it, "playQueueByIndex") }

    /** `savePlayQueue`; an empty [songIds] clears the server queue. */
    suspend fun savePlayQueue(songIds: List<String>, currentId: String? = null, positionMs: Long? = null): Result<Unit> {
        val params = buildList {
            songIds.forEach { add("id" to it) }
            currentId?.let { add("current" to it) }
            positionMs?.let { add("position" to it.toString()) }
        }
        return callUnit("savePlayQueue", params)
    }

    /**
     * Saves the queue with `savePlayQueueByIndex` when `indexBasedQueue` is listed, otherwise — or
     * when the server rejects the endpoint as unsupported — with id-based `savePlayQueue` (where a
     * repeated song makes the current position ambiguous).
     */
    suspend fun savePlayQueueState(songIds: List<String>, currentIndex: Int?, positionMs: Long?): Result<Unit> {
        if (capabilitiesOrNull()?.playQueueMode == SubsonicPlayQueueMode.BY_INDEX &&
            !isEndpointMissing("savePlayQueueByIndex")
        ) {
            val result = savePlayQueueByIndex(songIds, currentIndex, positionMs)
            val error = result.exceptionOrNull()
            if (error == null || !isUnsupportedEndpointError(error)) return result
        }
        val currentId = currentIndex?.let(songIds::getOrNull)
        return savePlayQueue(songIds, currentId, positionMs.takeIf { currentId != null })
    }

    /**
     * Loads the server queue in the same mode as [savePlayQueueState], degrading to id-based
     * `getPlayQueue` if `getPlayQueueByIndex` turns out to be unsupported. For id-based queues
     * [SubsonicPlayQueue.currentIndex] is derived from the first occurrence of `current`.
     */
    suspend fun loadPlayQueueState(): Result<SubsonicPlayQueue?> {
        if (capabilitiesOrNull()?.playQueueMode == SubsonicPlayQueueMode.BY_INDEX &&
            !isEndpointMissing("getPlayQueueByIndex")
        ) {
            val result = getPlayQueueByIndex()
            val error = result.exceptionOrNull()
            if (error == null || !isUnsupportedEndpointError(error)) return result
        }
        return getPlayQueue().map { queue ->
            queue?.copy(currentIndex = queue.currentId?.let { id -> queue.songs.indexOfFirst { it.id == id } }?.takeIf { it >= 0 })
        }
    }

    /** `savePlayQueueByIndex` (extension `indexBasedQueue`); allows the same song more than once. */
    suspend fun savePlayQueueByIndex(
        songIds: List<String>,
        currentIndex: Int? = null,
        positionMs: Long? = null
    ): Result<Unit> {
        val params = buildList {
            songIds.forEach { add("id" to it) }
            currentIndex?.let { add("currentIndex" to it.toString()) }
            positionMs?.let { add("position" to it.toString()) }
        }
        return callUnit("savePlayQueueByIndex", params)
    }
}

/**
 * Whether a failed call should be retried with password auth.
 *
 * Only error 41 qualifies: wrong credentials (40) would fail the same way again, and
 * a server that already answered a token request has nothing to gain from the switch.
 */
internal fun shouldFallBackToPasswordAuth(
    error: SubsonicException,
    currentMethod: NavidromeAuthMethod
): Boolean = currentMethod == NavidromeAuthMethod.TOKEN &&
    (error.code == SubsonicErrorCode.TOKEN_AUTH_UNSUPPORTED ||
        error.code == SubsonicErrorCode.AUTH_MECHANISM_UNSUPPORTED)

/**
 * Whether [error] means the server doesn't implement the endpoint: HTTP 404/405/410/501,
 * or Subsonic error 0 (generic, which several servers use for unknown methods).
 */
fun isUnsupportedEndpointError(error: Throwable): Boolean = when (error) {
    is HttpStatusException -> error.status == 404 || error.status == 405 || error.status == 410 || error.status == 501
    is SubsonicException -> error.code == SubsonicErrorCode.GENERIC
    else -> false
}

/**
 * Whether [error] is the server's refusal of a form POST, or of a request whose form body it
 * ignored, which then lacks its parameters and sign-in. Only an answer that rules out that the
 * request was carried out counts: it is sent again, and could add songs or a playlist twice.
 */
internal fun isFormPostRefusal(error: Throwable): Boolean = when (error) {
    is HttpStatusException -> error.status in FORM_POST_REFUSAL_STATUSES
    is SubsonicException -> error.code == SubsonicErrorCode.MISSING_PARAMETER || error.isAuthenticationFailure
    else -> false
}

private val FORM_POST_REFUSAL_STATUSES = setOf(400, 401, 403, 404, 405, 410, 411, 415, 501)

private val XML_FAILURE = Regex("""<subsonic-response\b[^>]*\bstatus\s*=\s*["']failed["']""")
private val XML_ERROR = Regex("""<error\b[^>]*>""")
private val XML_ERROR_CODE = Regex("""\bcode\s*=\s*["'](\d+)["']""")

/** The error in an XML answer, which a server gives that missed `f=json` along with the form body. */
private fun xmlFailure(raw: String): SubsonicException? {
    if (!XML_FAILURE.containsMatchIn(raw)) return null
    val code = XML_ERROR.find(raw)?.let { XML_ERROR_CODE.find(it.value) }?.groupValues?.get(1)?.toIntOrNull() ?: -1
    return SubsonicException(code, "The server answered in XML")
}

/** [isUnsupportedEndpointError], or Subsonic error 70 (not found). */
fun isUnsupportedOrNotFoundError(error: Throwable): Boolean =
    isUnsupportedEndpointError(error) || (error is SubsonicException && error.isNotFound)

/** Legacy `getLyrics` text as one unsynced entry, or null when blank. */
internal fun legacyLyricsEntry(text: String): SubsonicStructuredLyrics? {
    if (text.isBlank()) return null
    return SubsonicStructuredLyrics(
        lang = null,
        synced = false,
        lines = text.lines().map { SubsonicLyricLine(value = it.trimEnd('\r')) }
    )
}

/**
 * The wait before retrying [error], or null when it must not be retried: only HTTP 429,
 * at most [NavidromeApiService.MAX_RATE_LIMIT_RETRIES] times, and only for short waits.
 */
internal fun rateLimitRetryDelayMs(error: HttpStatusException, retriesSoFar: Int): Long? {
    if (error.status != 429 || retriesSoFar >= NavidromeApiService.MAX_RATE_LIMIT_RETRIES) return null
    val seconds = error.retryAfterSeconds ?: NavidromeApiService.DEFAULT_RETRY_AFTER_SECONDS
    if (seconds > NavidromeApiService.MAX_RETRY_AFTER_SECONDS) return null
    return seconds * 1000L
}

/**
 * Build the credential query parameters for [method].
 *
 * TOKEN sends `t=md5(password + salt)` with the salt; PASSWORD sends the hex-encoded
 * `p=enc:...` form, which every Subsonic server accepts and is the only form servers
 * like Nextcloud Music can verify.
 */
internal fun subsonicAuthParams(
    password: String,
    method: NavidromeAuthMethod,
    salt: String = randomSubsonicSalt()
): Map<String, String> = when (method) {
    NavidromeAuthMethod.TOKEN -> mapOf(
        "t" to md5Hex(password + salt),
        "s" to salt
    )
    NavidromeAuthMethod.PASSWORD -> mapOf(
        "p" to "enc:" + password.toByteArray(Charsets.UTF_8).toHexString()
    )
    NavidromeAuthMethod.API_KEY -> mapOf("apiKey" to password)
}

private fun randomSubsonicSalt(): String = UUID.randomUUID().toString().take(6)

private fun md5Hex(input: String): String =
    MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)).toHexString()

private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
