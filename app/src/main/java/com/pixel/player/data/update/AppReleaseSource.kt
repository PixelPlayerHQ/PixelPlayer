package com.pixel.player.data.update

import android.os.Build
import com.pixel.player.BuildConfig
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Looks up the newest published build of each channel. */
@Singleton
class AppReleaseSource @Inject constructor(
    baseClient: Lazy<OkHttpClient>,
) {
    private val client by lazy {
        baseClient.get().newBuilder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "PixelPlayer/${BuildConfig.VERSION_NAME} ($PROJECT_URL)")
                        .build()
                )
            }
            .build()
    }

    /** Newest release of [channel], or null when the channel has nothing installable for this device. */
    suspend fun latest(channel: UpdateChannel): AppRelease? = withContext(Dispatchers.IO) {
        val abis = Build.SUPPORTED_ABIS.toList()
        val url = when (channel) {
            UpdateChannel.STABLE -> "$GITHUB_RELEASES_API/latest"
            UpdateChannel.ALPHA -> "$GITHUB_RELEASES_API?per_page=30"
        }
        val request = Request.Builder().url(url).header("Accept", "application/json").get().build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} from $url")
            val body = response.body.string()
            when (channel) {
                UpdateChannel.STABLE -> parseStable(JSONObject(body), abis)
                UpdateChannel.ALPHA -> parseLatestAlpha(JSONArray(body), abis)?.takeIf { it.versionCode != null }
            }
        }
    }

    companion object {
        private const val PROJECT_URL = "https://github.com/Breiner1412/PixelPlayer"

        internal const val RELEASES_URL = "$PROJECT_URL/releases"

        internal fun releasePageUrl(versionName: String) = "$RELEASES_URL/tag/v$versionName"

        /** Release applicationId; debug builds add a suffix but should still see real releases. */
        internal const val PUBLISHED_PACKAGE = "com.breiner1412.pista"
        private const val FDROID_REPO = "https://f-droid.org/repo"
        private const val GITHUB_RELEASES_API =
            "https://api.github.com/repos/Breiner1412/PixelPlayer/releases"

        fun fdroidPageUrl(packageName: String) = "https://f-droid.org/packages/$packageName/"

        /** F-Droid's suggested build; F-Droid publishes one universal APK per version code. */
        internal fun parseFdroidPackage(json: JSONObject, packageName: String): AppRelease? {
            val packages = json.optJSONArray("packages") ?: return null
            val versions = (0 until packages.length()).mapNotNull { packages.optJSONObject(it) }
            val suggestedCode = json.optLong("suggestedVersionCode", -1L)
            val chosen = versions.firstOrNull { it.optLong("versionCode", -1L) == suggestedCode }
                ?: versions.maxByOrNull { it.optLong("versionCode", -1L) }
                ?: return null
            val versionCode = chosen.optLong("versionCode", -1L).takeIf { it > 0 } ?: return null
            val versionName = chosen.optString("versionName").takeIf { it.isNotBlank() } ?: return null
            return AppRelease(
                channel = UpdateChannel.STABLE,
                versionName = versionName,
                versionCode = versionCode,
                apkUrl = "$FDROID_REPO/${packageName}_$versionCode.apk",
                apkSizeBytes = null,
                pageUrl = fdroidPageUrl(packageName),
            )
        }

        internal fun parseStable(release: JSONObject, supportedAbis: List<String>): AppRelease? {
            if (release.optBoolean("prerelease") || release.optBoolean("draft")) return null
            if (!release.optString("tag_name").matches(Regex("""v\d+\.\d+\.\d+"""))) return null
            return parseAsset(release, UpdateChannel.STABLE, supportedAbis)
        }

        internal fun parseLatestAlpha(
            releases: JSONArray,
            supportedAbis: List<String>,
        ): AppRelease? =
            (0 until releases.length())
                .mapNotNull { releases.optJSONObject(it) }
                .filter { it.optBoolean("prerelease") && !it.optBoolean("draft") }
                .mapNotNull { release ->
                    val version = AlphaVersion.parse(release.optString("tag_name")) ?: return@mapNotNull null
                    val apk = parseAsset(release, UpdateChannel.ALPHA, supportedAbis) ?: return@mapNotNull null
                    version to apk
                }
                .maxByOrNull { (version, _) -> version }
                ?.second

        private fun parseAsset(
            release: JSONObject,
            channel: UpdateChannel,
            supportedAbis: List<String>,
        ): AppRelease? {
            val tag = release.optString("tag_name")
            val version = tag.removePrefix("v")
            val assets = release.optJSONArray("assets") ?: return null
            for (abi in supportedAbis) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url").takeIf { it.isNotBlank() } ?: continue
                    val code = if (channel == UpdateChannel.ALPHA && name == "PixelPlayerOSS-$version-$abi.apk" &&
                        url == "${PROJECT_URL}OSS/releases/download/$tag/$name" &&
                        release.optString("html_url") == "${PROJECT_URL}OSS/releases/tag/$tag"
                    ) {
                        null
                    } else {
                        val prefix = "PixelPlayer-$version-"
                        val suffix = "-$abi.apk"
                        if (!name.startsWith(prefix) || !name.endsWith(suffix)) continue
                        if (url != "$PROJECT_URL/releases/download/$tag/$name") continue
                        name.removePrefix(prefix).removeSuffix(suffix).toLongOrNull()?.takeIf { it in 1L..2100000000L } ?: continue
                    }
                    return AppRelease(
                        channel = channel,
                        versionName = version,
                        versionCode = code,
                        apkUrl = url,
                        apkSizeBytes = asset.optLong("size", -1L).takeIf { it > 0 },
                        pageUrl = if (code == null) release.getString("html_url") else releasePageUrl(version),
                    )
                }
            }
            return null
        }
    }
}
