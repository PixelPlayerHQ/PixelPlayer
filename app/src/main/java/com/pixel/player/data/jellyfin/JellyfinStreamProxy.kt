package com.pixel.player.data.jellyfin

import android.net.Uri
import com.pixel.player.data.stream.CloudStreamProxy
import com.pixel.player.data.stream.CloudStreamSecurity
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JellyfinStreamProxy @Inject constructor(
    private val repository: dagger.Lazy<JellyfinRepository>,
    okHttpClient: OkHttpClient
) : CloudStreamProxy<String>(okHttpClient) {

    override val allowedHostSuffixes: Set<String>
        get() = repository.get().serverUrl?.toHttpUrlOrNull()?.host?.let { setOf(it) } ?: emptySet()

    /** Nothing is cached, see [planStream]. */
    override val cacheExpirationMs = 0L

    override val proxyTag = "JellyfinStreamProxy"
    override val routePath = "/jellyfin/{itemId}"
    override val routeParamName = "itemId"
    override val uriScheme = "jellyfin"
    override val routePrefix = "/jellyfin"

    override fun parseRouteParam(value: String): String? =
        value.takeIf { it.isNotBlank() }

    override fun validateId(id: String): Boolean =
        CloudStreamSecurity.validateJellyfinItemId(id)

    override fun formatIdForUrl(id: String): String = id

    override suspend fun resolveStreamUrl(id: String): String? {
        return try {
            repository.get().getStreamUrl(id)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.w(e, "JellyfinStreamProxy: Failed to resolve stream URL for item $id")
            null
        }
    }

    /**
     * Builds the URL for every request: that takes no server call, and a cached one would still
     * point to the old address after signing in at another one.
     */
    override suspend fun planStream(id: String, range: CloudStreamSecurity.RangeHeaderValidation): StreamPlan? =
        resolveStreamUrl(id)?.let { StreamPlan(it, range.normalizedHeader) }

    override fun extractIdFromUri(uri: Uri): String? =
        uri.host ?: uri.path?.removePrefix("/")

    override fun upstreamHeaders(): Map<String, String> =
        repository.get().getAuthorizationHeader()?.let { mapOf("Authorization" to it) } ?: emptyMap()

    fun resolveJellyfinUri(uriString: String): String? = resolveUri(uriString)
}
