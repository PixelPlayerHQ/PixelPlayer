package com.pixel.player.data.network.jellyfin

import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.jellyfin.model.JellyfinLyrics
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Jellyfin API client.
 *
 * Implements the Jellyfin REST API with token-based authentication.
 * API Reference: https://api.jellyfin.org/
 */
@Singleton
class JellyfinApiService @Inject constructor(
    baseOkHttpClient: Lazy<OkHttpClient>,
    private val deviceId: JellyfinDeviceId
) {

    companion object {
        private const val TAG = "JellyfinApi"
        private const val CLIENT_NAME = "PixelPlayer"
        private const val CLIENT_VERSION = "1.0"
        private const val DEVICE_NAME = "Android"

        /** Ids per request, keeping query strings well inside server URL limits. */
        private const val ID_CHUNK = 100

        /** What a server answers for an endpoint it doesn't have. */
        private val LEGACY_ENDPOINT_STATUSES = setOf(404, 405)

        private const val FIRST_VERSION_ADDING_REPEATED_SONGS = 12

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
    }

    @Volatile
    private var credentials: JellyfinCredentials? = null

    /**
     * Told whether the server took the current access token (true) or refused it (false), after
     * every read. Writes don't count: a server also answers 401 to a change the user has no
     * right to make.
     */
    @Volatile
    var onSessionChecked: ((accepted: Boolean) -> Unit)? = null

    // Built with the first request: this class is part of every start, also without a server.
    private val okHttpClient: OkHttpClient by lazy {
        baseOkHttpClient.get().newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun setCredentials(credentials: JellyfinCredentials) {
        this.credentials = credentials
        Timber.d("$TAG: Credentials set for server: ${credentials.normalizedServerUrl}, user: ${credentials.username}")
    }

    fun clearCredentials() {
        this.credentials = null
        Timber.d("$TAG: Credentials cleared")
    }

    fun hasCredentials(): Boolean = credentials?.hasToken == true

    fun getServerUrl(): String? = credentials?.normalizedServerUrl

    fun getAuthorizationHeader(): String? = credentials?.let(::buildAuthorizationHeader)

    private fun buildAuthorizationHeader(cred: JellyfinCredentials): String {
        val tokenPart = if (cred.accessToken != null) ", Token=\"${cred.accessToken}\"" else ""
        return "MediaBrowser Client=\"$CLIENT_NAME\", Device=\"$DEVICE_NAME\", DeviceId=\"${deviceId.value}\", Version=\"$CLIENT_VERSION\"$tokenPart"
    }

    /**
     * Authenticate with username and password. Returns access token and user ID.
     */
    suspend fun authenticateByName(serverUrl: String, username: String, password: String): Result<Pair<String, String>> {
        return withContext(Dispatchers.IO) {
            try {
                val url = "${serverUrl.trimEnd('/')}/Users/AuthenticateByName"

                val body = JSONObject().apply {
                    put("Username", username)
                    put("Pw", password)
                }.toString().toRequestBody("application/json".toMediaType())

                val authHeader = "MediaBrowser Client=\"$CLIENT_NAME\", Device=\"$DEVICE_NAME\", DeviceId=\"${deviceId.value}\", Version=\"$CLIENT_VERSION\""

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", authHeader)
                    .header("Content-Type", "application/json")
                    .post(body)
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(JellyfinHttpException(response.code, response.message))
                    }

                    val responseBody = response.body.string()
                    val json = JSONObject(responseBody)
                    val accessToken = json.optString("AccessToken", "")
                    val userId = json.optJSONObject("User")?.optString("Id", "") ?: ""

                    if (accessToken.isBlank() || userId.isBlank()) {
                        return@withContext Result.failure(JSONException("Invalid authentication response"))
                    }

                    Timber.d("$TAG: Authentication successful for user $username")
                    Result.success(Pair(accessToken, userId))
                }
            } catch (e: Exception) {
                Timber.e(e, "$TAG: Authentication failed")
                Result.failure(e)
            }
        }
    }

    private suspend fun request(path: String, params: Map<String, String> = emptyMap()): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val cred = credentials ?: throw IllegalStateException("No credentials configured")
                val baseUrl = "${cred.normalizedServerUrl}$path"

                val urlBuilder = baseUrl.toHttpUrl().newBuilder()
                params.forEach { (key, value) ->
                    urlBuilder.addQueryParameter(key, value)
                }

                val request = Request.Builder()
                    .url(urlBuilder.build())
                    .header("Authorization", buildAuthorizationHeader(cred))
                    .header("Accept", "application/json")
                    .get()
                    .build()

                Timber.d("$TAG: >>> GET $path")

                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val body = response.body.string()

                    if (!response.isSuccessful) {
                        Timber.w("$TAG: <<< HTTP $code for $path")
                        if (code == HTTP_UNAUTHORIZED) reportSession(cred, accepted = false)
                        return@withContext Result.failure(JellyfinHttpException(code, response.message))
                    }

                    Timber.d("$TAG: <<< HTTP $code for $path, body length: ${body.length}")
                    Result.success(body)
                }
            } catch (e: Exception) {
                Timber.e(e, "$TAG: !!! FAILED GET $path")
                Result.failure(e)
            }
        }
    }

    /** Fails with a [JSONException] when something other than Jellyfin answers, e.g. a web page with status 200. */
    private suspend fun requestJson(path: String, params: Map<String, String> = emptyMap()): Result<JSONObject> {
        val cred = credentials
        return request(path, params)
            .mapCatching { JSONObject(it) }
            .onSuccess { reportSession(cred, accepted = true) }
    }

    /** Reports the outcome of a request sent with [usedCredentials], unless they were replaced meanwhile. */
    private fun reportSession(usedCredentials: JellyfinCredentials?, accepted: Boolean) {
        if (usedCredentials?.hasToken == true && usedCredentials === credentials) onSessionChecked?.invoke(accepted)
    }

    /** The items of a list response. A body without them is no Jellyfin list and must not read as an empty one. */
    private fun JSONObject.items(): List<JSONObject> {
        val items = getJSONArray("Items")
        return (0 until items.length()).mapNotNull { index -> items.optJSONObject(index) }
    }

    private suspend fun sendMethod(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        jsonBody: JSONObject? = null
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val cred = credentials ?: throw IllegalStateException("No credentials configured")
                val urlBuilder = "${cred.normalizedServerUrl}$path".toHttpUrl().newBuilder()
                params.forEach { (key, value) -> urlBuilder.addQueryParameter(key, value) }
                val requestBuilder = Request.Builder()
                    .url(urlBuilder.build())
                    .header("Authorization", buildAuthorizationHeader(cred))
                    .header("Accept", "application/json")

                when (method) {
                    "POST" -> requestBuilder.post(
                        jsonBody?.toString()?.toRequestBody("application/json".toMediaType())
                            ?: ByteArray(0).toRequestBody(null)
                    )
                    "DELETE" -> requestBuilder.delete()
                    else -> throw IllegalArgumentException("Unsupported method: $method")
                }

                Timber.d("$TAG: >>> $method $path")

                okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val code = response.code
                    val body = response.body.string()

                    if (!response.isSuccessful) {
                        Timber.w("$TAG: <<< HTTP $code for $method $path")
                        return@withContext Result.failure(JellyfinHttpException(code, response.message))
                    }

                    Timber.d("$TAG: <<< HTTP $code for $method $path")
                    Result.success(body)
                }
            } catch (e: Exception) {
                Timber.e(e, "$TAG: !!! FAILED $method $path")
                Result.failure(e)
            }
        }
    }

    suspend fun getFavoriteAudioIds(
        startIndex: Int = 0,
        limit: Int = 500
    ): Result<Pair<Int, List<String>>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "IncludeItemTypes" to "Audio",
            "Recursive" to "true",
            "Filters" to "IsFavorite",
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString()
        )
        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { response ->
            val ids = response.items().mapNotNull { item -> item.optString("Id").takeIf { it.isNotBlank() } }
            Pair(response.optInt("TotalRecordCount", 0), ids)
        }
    }

    suspend fun markFavorite(itemId: String): Result<Unit> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        return sendMethod("POST", "/Users/${cred.userId}/FavoriteItems/$itemId").map { }
    }

    suspend fun unmarkFavorite(itemId: String): Result<Unit> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        return sendMethod("DELETE", "/Users/${cred.userId}/FavoriteItems/$itemId").map { }
    }

    /**
     * Get the user's media libraries (views), e.g. Music, Movies, Shows.
     */
    suspend fun getUserViews(): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        return requestJson("/Users/${cred.userId}/Views").mapCatching { it.items() }
    }

    /**
     * Get all music items (songs) from the user's library.
     */
    suspend fun getMusicItems(
        startIndex: Int = 0,
        limit: Int = 500,
        parentId: String? = null
    ): Result<Pair<Int, List<JSONObject>>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mutableMapOf(
            "IncludeItemTypes" to "Audio",
            "Recursive" to "true",
            "Fields" to "MediaSources,Genres,Studios,Path,DateCreated",
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "SortBy" to "SortName",
            "SortOrder" to "Ascending"
        )
        parentId?.let { params["ParentId"] = it }

        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { response ->
            Pair(response.optInt("TotalRecordCount", 0), response.items())
        }
    }

    /**
     * Get all albums from the user's library.
     */
    suspend fun getAlbums(
        startIndex: Int = 0,
        limit: Int = 500
    ): Result<Pair<Int, List<JSONObject>>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "IncludeItemTypes" to "MusicAlbum",
            "Recursive" to "true",
            "Fields" to "PrimaryImageAspectRatio,Genres",
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "SortBy" to "SortName",
            "SortOrder" to "Ascending"
        )

        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { response ->
            Pair(response.optInt("TotalRecordCount", 0), response.items())
        }
    }

    /**
     * Get songs in a specific album.
     */
    suspend fun getAlbumItems(albumId: String): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "ParentId" to albumId,
            "IncludeItemTypes" to "Audio",
            "Fields" to "MediaSources,Genres,Path",
            "SortBy" to "ParentIndexNumber,IndexNumber,SortName",
            "SortOrder" to "Ascending"
        )

        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { it.items() }
    }

    /**
     * Get all artists from the user's library.
     */
    suspend fun getArtists(): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "Fields" to "PrimaryImageAspectRatio",
            "UserId" to cred.userId!!
        )

        return requestJson("/Artists", params).mapCatching { it.items() }
    }

    /**
     * Get the user's audio playlists.
     *
     * The request deliberately omits `MediaTypes=Audio`: since Jellyfin 10.10 playlists can hold
     * mixed content, so audio playlists are frequently reported with an empty or `Unknown`
     * MediaType and a server-side filter would drop them. Non-audio playlists are rejected
     * client-side instead.
     */
    suspend fun getPlaylists(): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "IncludeItemTypes" to "Playlist",
            "Recursive" to "true",
            "Fields" to "ChildCount"
        )

        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { response ->
            val items = response.items()
            if (items.isEmpty() && response.optInt("TotalRecordCount", 0) > 0) {
                throw JSONException("The server counts playlists but lists none")
            }
            items.filter { JellyfinResponseParser.isAudioPlaylist(it) }
        }
    }

    /**
     * Get the tracks of a playlist. Non-audio children of a mixed-content playlist are skipped.
     */
    suspend fun getPlaylistItems(playlistId: String): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "Fields" to "MediaSources,Genres,Path,DateCreated",
            "UserId" to cred.userId!!
        )

        return requestJson("/Playlists/$playlistId/Items", params).mapCatching { response ->
            response.items().filter { JellyfinResponseParser.isAudioItem(it) }
        }
    }

    /**
     * Every entry of a playlist in server order, whatever its media type, since entry positions
     * count them all. Up to Jellyfin 10.9 each entry has its own id; since 10.10 that is the song's
     * id, which the copies of a repeated song share.
     */
    suspend fun getPlaylistEntries(playlistId: String): Result<List<JellyfinPlaylistEntry>> {
        val userId = requireUserId().getOrElse { return Result.failure(it) }
        return requestJson("/Playlists/$playlistId/Items", mapOf("UserId" to userId)).mapCatching { response ->
            response.items().mapNotNull { item ->
                val entryId = item.optString("PlaylistItemId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                JellyfinPlaylistEntry(entryId = entryId, itemId = item.optString("Id"))
            }
        }
    }

    /** Creates an audio playlist of [itemIds] owned by this user; returns its id, or null if the server sent none. */
    suspend fun createPlaylist(name: String, itemIds: List<String>): Result<String?> {
        val userId = requireUserId().getOrElse { return Result.failure(it) }
        val body = JSONObject()
            .put("Name", name)
            .put("Ids", JSONArray(itemIds))
            .put("UserId", userId)
            .put("MediaType", "Audio")
        return sendMethod("POST", "/Playlists", jsonBody = body).map { response ->
            runCatching { JSONObject(response).optString("Id") }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * Renames a playlist through `POST /Playlists/{id}` (Jellyfin 10.9+). Older servers lack that
     * endpoint, so they get the whole item back with the new name through `POST /Items/{id}`.
     */
    suspend fun renamePlaylist(playlistId: String, name: String): Result<Unit> {
        val userId = requireUserId().getOrElse { return Result.failure(it) }
        val renamed = sendMethod("POST", "/Playlists/$playlistId", jsonBody = JSONObject().put("Name", name))
        val error = renamed.exceptionOrNull() ?: return Result.success(Unit)
        if (error !is JellyfinHttpException || error.statusCode !in LEGACY_ENDPOINT_STATUSES) {
            return Result.failure(error)
        }
        return requestJson("/Users/$userId/Items/$playlistId").fold(
            onSuccess = { item -> sendMethod("POST", "/Items/$playlistId", jsonBody = item.put("Name", name)).map { } },
            onFailure = { Result.failure(it) }
        )
    }

    /** Appends [itemIds] to a playlist, in order. */
    suspend fun addToPlaylist(playlistId: String, itemIds: List<String>): Result<Unit> {
        val userId = requireUserId().getOrElse { return Result.failure(it) }
        itemIds.chunked(ID_CHUNK).forEach { chunk ->
            sendMethod(
                "POST",
                "/Playlists/$playlistId/Items",
                params = mapOf("ids" to chunk.joinToString(","), "userId" to userId)
            ).onFailure { return Result.failure(it) }
        }
        return Result.success(Unit)
    }

    private fun requireUserId(): Result<String> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val userId = cred.userId?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Missing Jellyfin userId"))
        return Result.success(userId)
    }

    /** Removes the playlist entries [entryIds] (see [JellyfinPlaylistEntry.entryId]). */
    suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>): Result<Unit> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        entryIds.chunked(ID_CHUNK).forEach { chunk ->
            sendMethod(
                "DELETE",
                "/Playlists/$playlistId/Items",
                params = mapOf("entryIds" to chunk.joinToString(","))
            ).onFailure { return Result.failure(it) }
        }
        return Result.success(Unit)
    }

    /**
     * Makes [itemIds] the whole list of a playlist whose entries are [currentIds], for a change to
     * one copy of a repeated song, which entry ids can't name since Jellyfin 10.10.
     *
     * Fails with a [JellyfinPlaylistNotReplaceableException], without changing anything, when the
     * server would drop entries: it leaves out those this user can't see, and before Jellyfin 12
     * every further copy of a song.
     */
    suspend fun replacePlaylistItems(playlistId: String, currentIds: List<String>, itemIds: List<String>): Result<Unit> {
        val storedIds = requestJson("/Playlists/$playlistId").mapCatching { playlist ->
            val ids = playlist.getJSONArray("ItemIds")
            (0 until ids.length()).map { index -> ids.getString(index) }
        }.getOrElse { return Result.failure(it) }
        if (storedIds != currentIds) {
            return Result.failure(JellyfinPlaylistNotReplaceableException("The playlist has entries this user can't see"))
        }
        if (itemIds.distinct().size < itemIds.size) {
            val version = requestJson("/System/Info/Public").mapCatching { it.getString("Version") }
                .getOrElse { return Result.failure(it) }
            if ((version.substringBefore('.').toIntOrNull() ?: 0) < FIRST_VERSION_ADDING_REPEATED_SONGS) {
                return Result.failure(JellyfinPlaylistNotReplaceableException("Jellyfin $version adds each song only once"))
            }
        }
        return sendMethod("POST", "/Playlists/$playlistId", jsonBody = JSONObject().put("Ids", JSONArray(itemIds))).map { }
    }

    /** Moves playlist entry [entryId] so it ends up at position [newIndex]. */
    suspend fun movePlaylistItem(playlistId: String, entryId: String, newIndex: Int): Result<Unit> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        return sendMethod("POST", "/Playlists/$playlistId/Items/$entryId/Move/$newIndex").map { }
    }

    /** Deletes an item, such as a playlist, from the server. */
    suspend fun deleteItem(itemId: String): Result<Unit> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        val result = sendMethod("DELETE", "/Items/$itemId").map { }
        val error = result.exceptionOrNull() as? JellyfinHttpException ?: return result
        // Jellyfin refuses a user without delete rights with 401 too; while the token still
        // works, that is a refusal rather than an expired session.
        return if (error.statusCode == HTTP_UNAUTHORIZED && getUserViews().isSuccess) {
            Result.failure(JellyfinHttpException(HTTP_FORBIDDEN, "No right to delete this item"))
        } else {
            result
        }
    }

    suspend fun searchSongs(query: String, limit: Int = 30): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "SearchTerm" to query,
            "IncludeItemTypes" to "Audio",
            "Recursive" to "true",
            "Fields" to "MediaSources,Genres,Path",
            "Limit" to limit.toString()
        )

        return requestJson("/Users/${cred.userId}/Items", params).mapCatching { it.items() }
    }

    /**
     * Build a streaming URL for a song.
     */
    fun getStreamUrl(itemId: String, maxBitRate: Int = 0): String {
        val cred = credentials ?: throw IllegalStateException("No credentials configured")

        val urlBuilder = "${cred.normalizedServerUrl}/Audio/$itemId/universal".toHttpUrl().newBuilder()
            .addQueryParameter("UserId", cred.userId)
            .addQueryParameter("DeviceId", deviceId.value)
            .addQueryParameter("Container", "mp3,flac,m4a,ogg,wav,aac,opus,webm")
            .addQueryParameter("AudioCodec", "mp3,flac,aac,opus")

        if (maxBitRate > 0) {
            urlBuilder.addQueryParameter("MaxStreamingBitrate", (maxBitRate * 1000).toString())
        }

        return urlBuilder.build().toString()
    }

    /**
     * Build a cover art (primary image) URL for an item.
     */
    fun getImageUrl(itemId: String, imageType: String = "Primary", maxWidth: Int = 500): String {
        val cred = credentials ?: throw IllegalStateException("No credentials configured")
        val baseUrl = "${cred.normalizedServerUrl}/Items/$itemId/Images/$imageType"
        return if (maxWidth > 0) "$baseUrl?maxWidth=$maxWidth&quality=90" else baseUrl
    }

    /**
     * The item's lyrics (Jellyfin 10.9+), or null when it has none. Jellyfin answers 404 both for
     * an item without lyrics and, before 10.9, for the endpoint itself.
     */
    suspend fun getLyrics(itemId: String): Result<JellyfinLyrics?> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        val lyrics: Result<JellyfinLyrics?> =
            requestJson("/Audio/$itemId/Lyrics").map(JellyfinResponseParser::parseLyrics)
        return lyrics.recoverCatching { error ->
            if (error is JellyfinHttpException && error.statusCode == 404) null else throw error
        }
    }
}

/** One entry of a playlist: [entryId] is its `PlaylistItemId` (see [JellyfinApiService.getPlaylistEntries]), [itemId] the song's id. */
data class JellyfinPlaylistEntry(val entryId: String, val itemId: String)

/** The server can't take the new list of a playlist without losing some of its entries. */
class JellyfinPlaylistNotReplaceableException(message: String) : Exception(message)

/** A non-2xx Jellyfin response; the message keeps the `HTTP <code>: <reason>` form. */
class JellyfinHttpException(val statusCode: Int, reason: String) : Exception("HTTP $statusCode: $reason")
