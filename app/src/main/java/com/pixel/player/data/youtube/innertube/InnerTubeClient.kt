package com.pixel.player.data.youtube.innertube

import android.content.Context
import android.os.SystemClock
import com.pixel.player.data.network.executeCancellable
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.playback.YOUTUBE_TURNED_OFF
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import timber.log.Timber

/**
 * Sends requests to InnerTube, the interface YouTube's own apps use, and keeps the anonymous
 * visitor id every one of them carries.
 */
@Singleton
class InnerTubeClient internal constructor(
    callFactory: () -> OkHttpClient,
    visitorFile: () -> File,
    private val elapsedMs: () -> Long,
    private val isEnabled: suspend () -> Boolean,
) {
    @Inject
    constructor(
        baseClient: Lazy<OkHttpClient>,
        @ApplicationContext context: Context,
        preferences: YouTubeMusicPreferences,
    ) : this(
        callFactory = {
            // Without the interceptors, one of which replaces the User-Agent: YouTube expects the
            // one of the client a request claims to come from.
            baseClient.get().newBuilder()
                .apply { interceptors().clear() }
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        },
        // Not backed up: a second phone must not appear as the same visitor.
        visitorFile = { File(context.noBackupFilesDir, VISITOR_FILE) },
        elapsedMs = SystemClock::elapsedRealtime,
        isEnabled = { preferences.enabled.first() },
    )

    private val calls by lazy(callFactory)

    /** OkHttp would send the cookies along to wherever an answer redirects. */
    private val accountCalls by lazy {
        calls.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }
    private val visitorFile by lazy(visitorFile)

    private val visitorMutex = Mutex()

    @Volatile
    private var visitor: String? = null

    /** When the visitor id was replaced lately. Guarded by [visitorMutex]. */
    private val replacements = ArrayDeque<Long>()

    /** The anonymous id YouTube knows this installation by. Without one it plays nothing. */
    suspend fun visitorData(): String = visitor ?: visitorMutex.withLock {
        knownVisitor() ?: fetchVisitor()
    }

    /**
     * Gets a new [visitorData], for when YouTube takes the current one for a bot. At most
     * [MAX_REPLACEMENTS] times in [REPLACEMENT_WINDOW_MS]; after that the current one stays.
     */
    suspend fun refreshVisitorData(): String = visitorMutex.withLock {
        val now = elapsedMs()
        while (replacements.isNotEmpty() && now - replacements.first() >= REPLACEMENT_WINDOW_MS) {
            replacements.removeFirst()
        }
        val current = knownVisitor()
        if (current != null && replacements.size >= MAX_REPLACEMENTS) {
            current
        } else {
            fetchVisitor().also { replacements.addLast(now) }
        }
    }

    /**
     * Posts [body] with the context of [client] added.
     *
     * @throws YouTubeException [YouTubeProblem.OFFLINE] without an answer or with a server error,
     * [YouTubeProblem.BLOCKED] for HTTP 403 and 429, [YouTubeProblem.CHANGED] for anything else
     * that is not a JSON object, and [YouTubeProblem.UNAVAILABLE] while the beta is off.
     */
    suspend fun post(endpoint: String, client: InnerTubeClientInfo, body: JsonObject): JsonObject =
        send(endpoint, client, body, visitorData())

    /** Like [post], for the account of [login]. HTTP 401 is an answer here, not an error. */
    internal suspend fun postSigned(
        endpoint: InnerTubeAccountEndpoint,
        body: JsonObject,
        login: InnerTubeLogin,
    ): InnerTubeAccountAnswer =
        execute(endpoint.path, InnerTubeClientInfo.WEB_REMIX, body, login.visitorData, login) { response ->
            InnerTubeAccountAnswer(
                body = if (response.code == 401) null else parse(endpoint.path, response),
                setCookies = response.headers("Set-Cookie"),
            )
        }

    private suspend fun knownVisitor(): String? = visitor ?: withContext(Dispatchers.IO) {
        try {
            visitorFile.takeIf(File::exists)?.readText()?.takeIf(String::isNotBlank)
        } catch (e: IOException) {
            Timber.w(e, "Could not read the YouTube visitor id")
            null
        }
    }?.also { visitor = it }

    private suspend fun fetchVisitor(): String {
        val answer = send("visitor_id", InnerTubeClientInfo.WEB_REMIX, JsonObject(emptyMap()), null)
        val fresh = answer["responseContext"]["visitorData"].string
            ?: throw YouTubeException(YouTubeProblem.CHANGED, "No visitor id in YouTube's answer")
        visitor = fresh
        withContext(Dispatchers.IO) {
            try {
                visitorFile.writeText(fresh)
            } catch (e: IOException) {
                Timber.w(e, "Could not keep the YouTube visitor id")
            }
        }
        return fresh
    }

    private suspend fun send(
        endpoint: String,
        client: InnerTubeClientInfo,
        body: JsonObject,
        visitorData: String?,
    ): JsonObject = execute(endpoint, client, body, visitorData, login = null) { parse(endpoint, it) }

    private suspend fun <T> execute(
        endpoint: String,
        client: InnerTubeClientInfo,
        body: JsonObject,
        visitorData: String?,
        login: InnerTubeLogin?,
        read: (Response) -> T,
    ): T {
        // The one place every request passes, whoever still waits for an answer.
        if (!isEnabled()) throw YouTubeException(YouTubeProblem.UNAVAILABLE, YOUTUBE_TURNED_OFF)
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", client.name)
                    put("clientVersion", client.version)
                    // No "gl": YouTube goes by the address of the device anyway, and answers with
                    // empty pages for a region YouTube Music is not sold in.
                    put("hl", innerTubeLanguage(Locale.getDefault()))
                    visitorData?.let { put("visitorData", it) }
                    client.context.forEach { (key, value) -> put(key, value) }
                }
                login?.onBehalfOfUser?.let { channel ->
                    putJsonObject("user") { put("onBehalfOfUser", channel) }
                }
            }
            body.forEach { (key, value) -> put(key, value) }
        }
        val request = Request.Builder()
            .url("https://${client.host}/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", client.userAgent)
            .header("Origin", "https://${client.host}")
            .header("X-YouTube-Client-Name", client.id.toString())
            .header("X-YouTube-Client-Version", client.version)
            .apply {
                visitorData?.let { header("X-Goog-Visitor-Id", it) }
                login?.headers?.forEach { (name, value) -> header(name, value) }
            }
            .post(payload.toString().toRequestBody(JSON_TYPE))
            .build()
        return try {
            (if (login == null) calls else accountCalls).newCall(request).executeCancellable { read(it) }
        } catch (e: YouTubeException) {
            Timber.w("YouTube request failed: %s", e.message)
            throw e
        } catch (e: IOException) {
            throw YouTubeException(YouTubeProblem.OFFLINE, "$endpoint: no answer", e)
        }
    }

    private fun parse(endpoint: String, response: Response): JsonObject {
        if (!response.isSuccessful) {
            val problem = when (response.code) {
                // Google redirects to a captcha.
                in 300..399, 403, 429 -> YouTubeProblem.BLOCKED
                in 500..599 -> YouTubeProblem.OFFLINE
                else -> YouTubeProblem.CHANGED
            }
            throw YouTubeException(problem, "$endpoint: HTTP ${response.code}")
        }
        val answer = try {
            Json.parseToJsonElement(response.body.string())
        } catch (e: SerializationException) {
            throw YouTubeException(YouTubeProblem.CHANGED, "$endpoint: not JSON", e)
        }
        return answer as? JsonObject
            ?: throw YouTubeException(YouTubeProblem.CHANGED, "$endpoint: not a JSON object")
    }

    companion object {
        internal const val MAX_REPLACEMENTS = 4
        internal const val REPLACEMENT_WINDOW_MS = 10 * 60_000L
        private const val READ_TIMEOUT_SECONDS = 15L
        private const val VISITOR_FILE = "youtube_visitor"
        private val JSON_TYPE = "application/json".toMediaType()
    }
}

/** The languages YouTube Music is translated into, except for Chinese and Portuguese. */
private val LANGUAGES = (
    "af am ar as az be bg bn bs ca cs da de el en es et eu fa fi fil fr gl gu he hi hr hu hy id in is it iw " +
        "ja ka kk km kn ko ky lo lt lv mk ml mn mr ms my nb ne nl no or pa pl ro ru si sk sl sq sr sv sw " +
        "ta te th tl tr uk ur uz vi zu"
    ).split(' ').toHashSet()

/**
 * The `hl` of a request. YouTube refuses requests in a language it does not know with HTTP 400,
 * and that includes most combinations with a region, such as "de-AT".
 */
internal fun innerTubeLanguage(locale: Locale): String = when (val language = locale.language) {
    "zh" -> when {
        locale.country == "HK" || locale.country == "MO" -> "zh-HK"
        locale.country == "TW" || locale.script == "Hant" -> "zh-TW"
        else -> "zh-CN"
    }
    "pt" -> if (locale.country == "PT") "pt-PT" else "pt-BR"
    "nn" -> "no"
    in LANGUAGES -> language
    else -> "en"
}
