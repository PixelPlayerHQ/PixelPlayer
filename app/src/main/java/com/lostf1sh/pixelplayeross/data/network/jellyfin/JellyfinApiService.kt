package com.lostf1sh.pixelplayeross.data.network.jellyfin

import com.lostf1sh.pixelplayeross.data.jellyfin.model.JellyfinCredentials
import com.lostf1sh.pixelplayeross.data.jellyfin.model.JellyfinLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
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
    baseOkHttpClient: OkHttpClient
) {

    companion object {
        private const val TAG = "JellyfinApi"
        private const val CLIENT_NAME = "PixelPlayer"
        private const val CLIENT_VERSION = "1.0"
        private const val DEVICE_NAME = "Android"
        private const val DEVICE_ID = "PixelPlayer-Android"

        /** Ids per request, keeping query strings well inside server URL limits. */
        private const val ID_CHUNK = 100

        /** What a server answers for an endpoint it doesn't have. */
        private val LEGACY_ENDPOINT_STATUSES = setOf(404, 405)
    }

    @Volatile
    private var credentials: JellyfinCredentials? = null

    private val okHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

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

    fun getAuthorizationHeader(): String? = credentials?.let { buildAuthorizationHeader() }

    private fun buildAuthorizationHeader(): String {
        val cred = credentials
        val tokenPart = if (cred?.accessToken != null) ", Token=\"${cred.accessToken}\"" else ""
        return "MediaBrowser Client=\"$CLIENT_NAME\", Device=\"$DEVICE_NAME\", DeviceId=\"$DEVICE_ID\", Version=\"$CLIENT_VERSION\"$tokenPart"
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

                val authHeader = "MediaBrowser Client=\"$CLIENT_NAME\", Device=\"$DEVICE_NAME\", DeviceId=\"$DEVICE_ID\", Version=\"$CLIENT_VERSION\""

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", authHeader)
                    .header("Content-Type", "application/json")
                    .post(body)
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(Exception("HTTP ${response.code}: ${response.message}"))
                    }

                    val responseBody = response.body.string()
                    val json = JSONObject(responseBody)
                    val accessToken = json.optString("AccessToken", "")
                    val userId = json.optJSONObject("User")?.optString("Id", "") ?: ""

                    if (accessToken.isBlank() || userId.isBlank()) {
                        return@withContext Result.failure(Exception("Invalid authentication response"))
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
                    .header("Authorization", buildAuthorizationHeader())
                    .header("Accept", "application/json")
                    .get()
                    .build()

                Timber.d("$TAG: >>> GET $path")

                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val body = response.body.string()

                    if (!response.isSuccessful) {
                        Timber.w("$TAG: <<< HTTP $code for $path")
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

    private suspend fun requestJson(path: String, params: Map<String, String> = emptyMap()): Result<JSONObject> {
        return request(path, params).map { JSONObject(it) }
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
                    .header("Authorization", buildAuthorizationHeader())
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
        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val totalCount = response.optInt("TotalRecordCount", 0)
            val items = response.optJSONArray("Items")
            val ids = (0 until (items?.length() ?: 0)).mapNotNull { idx ->
                items?.optJSONObject(idx)?.optString("Id")?.takeIf { it.isNotBlank() }
            }
            Pair(totalCount, ids)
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

    suspend fun ping(): Result<Boolean> {
        return request("/System/Ping").map { true }
    }

    /**
     * Get the user's media libraries (views), e.g. Music, Movies, Shows.
     */
    suspend fun getUserViews(): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        return requestJson("/Users/${cred.userId}/Views").map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
        }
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

        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val totalCount = response.optInt("TotalRecordCount", 0)
            val items = response.optJSONArray("Items")
            val list = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
            Pair(totalCount, list)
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

        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val totalCount = response.optInt("TotalRecordCount", 0)
            val items = response.optJSONArray("Items")
            val list = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
            Pair(totalCount, list)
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

        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
        }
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

        return requestJson("/Artists", params).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
        }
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

        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0))
                .mapNotNull { items?.optJSONObject(it) }
                .filter { JellyfinResponseParser.isAudioPlaylist(it) }
        }
    }

    /**
     * Get the tracks of a playlist. Non-audio children of a mixed-content playlist are skipped.
     */
    suspend fun getPlaylistItems(playlistId: String): Result<List<JSONObject>> {
        val cred = credentials ?: return Result.failure(Exception("No credentials"))
        val params = mapOf(
            "Fields" to "MediaSources,Genres,Path",
            "UserId" to cred.userId!!
        )

        return requestJson("/Playlists/$playlistId/Items", params).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0))
                .mapNotNull { items?.optJSONObject(it) }
                .filter { JellyfinResponseParser.isAudioItem(it) }
        }
    }

    /**
     * Every entry of a playlist in server order, whatever its media type, since entry positions
     * count them all. Each entry has its own id, so a song listed twice has two.
     */
    suspend fun getPlaylistEntries(playlistId: String): Result<List<JellyfinPlaylistEntry>> {
        val userId = requireUserId().getOrElse { return Result.failure(it) }
        return requestJson("/Playlists/$playlistId/Items", mapOf("UserId" to userId)).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0)).mapNotNull { index ->
                val item = items?.optJSONObject(index) ?: return@mapNotNull null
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

    /** Moves playlist entry [entryId] so it ends up at position [newIndex]. */
    suspend fun movePlaylistItem(playlistId: String, entryId: String, newIndex: Int): Result<Unit> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        return sendMethod("POST", "/Playlists/$playlistId/Items/$entryId/Move/$newIndex").map { }
    }

    /** Deletes an item, such as a playlist, from the server. */
    suspend fun deleteItem(itemId: String): Result<Unit> {
        if (credentials == null) return Result.failure(Exception("No credentials"))
        return sendMethod("DELETE", "/Items/$itemId").map { }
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

        return requestJson("/Users/${cred.userId}/Items", params).map { response ->
            val items = response.optJSONArray("Items")
            (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
        }
    }

    /**
     * Build a streaming URL for a song.
     */
    fun getStreamUrl(itemId: String, maxBitRate: Int = 0): String {
        val cred = credentials ?: throw IllegalStateException("No credentials configured")

        val urlBuilder = "${cred.normalizedServerUrl}/Audio/$itemId/universal".toHttpUrl().newBuilder()
            .addQueryParameter("UserId", cred.userId)
            .addQueryParameter("DeviceId", DEVICE_ID)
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

/** One entry of a playlist: [entryId] is the entry's own id (`PlaylistItemId`), [itemId] the song's. */
data class JellyfinPlaylistEntry(val entryId: String, val itemId: String)

/** A non-2xx Jellyfin response; the message keeps the `HTTP <code>: <reason>` form. */
class JellyfinHttpException(val statusCode: Int, reason: String) : Exception("HTTP $statusCode: $reason")
