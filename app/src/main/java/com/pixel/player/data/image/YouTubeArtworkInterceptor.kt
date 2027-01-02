package com.pixel.player.data.image

import android.net.Uri
import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ImageResult
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.innertube.InnerTubeParser
import com.pixel.player.di.AppScope
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Keeps covers of YouTube Music from being downloaded while it is switched off: saved songs, the
 * history and the queue still name them. Covers that are in the cache are shown.
 */
class YouTubeArtworkInterceptor @Inject constructor(
    private val preferences: dagger.Lazy<YouTubeMusicPreferences>,
    @AppScope private val scope: CoroutineScope
) : Interceptor {

    /** Null until it is read. Kept, so that covers in memory appear at once. Starts with the first cover. */
    private val isEnabled: StateFlow<Boolean?> by lazy {
        val enabled: Flow<Boolean?> = preferences.get().enabled
        enabled.stateIn(scope, SharingStarted.Eagerly, initialValue = null)
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val address = when (val data = request.data) {
            is String -> data
            is Uri, is HttpUrl -> data.toString()
            else -> return chain.proceed(request)
        }
        if (!isYouTubeArtwork(address) || isEnabled.value ?: isEnabled.filterNotNull().first()) {
            return chain.proceed(request)
        }
        return chain.proceed(request.newBuilder().networkCachePolicy(CachePolicy.DISABLED).build())
    }

    companion object {
        /** The pictures of albums and channels, in the one size that the catalog asks for. */
        private val CATALOG_SIZE =
            Regex("=(?:w${InnerTubeParser.THUMBNAIL_PX}-h${InnerTubeParser.THUMBNAIL_PX}|s${InnerTubeParser.THUMBNAIL_PX})(?=-|$)")

        /** Google's picture servers also have the logos of radio stations, so the host alone isn't enough there. */
        internal fun isYouTubeArtwork(address: String): Boolean {
            if (!address.startsWith("http", ignoreCase = true)) return false
            val host = address.toHttpUrlOrNull()?.host ?: return false
            return when {
                host == "ytimg.com" || host.endsWith(".ytimg.com") -> true
                host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com") -> CATALOG_SIZE.containsMatchIn(address)
                else -> false
            }
        }
    }
}
