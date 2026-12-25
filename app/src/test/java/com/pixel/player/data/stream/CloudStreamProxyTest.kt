package com.pixel.player.data.stream

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.SafeHttpDataSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicReference

class CloudStreamProxyTest {

    private class SongProxy(client: OkHttpClient) : CloudStreamProxy<String>(client) {
        var upstreamUrl = "https://music.example/stream"

        override val allowedHostSuffixes = setOf("music.example")
        override val cacheExpirationMs = 0L
        override val proxyTag = "SongProxy"
        override val routePath = "/songs/{id}"
        override val routeParamName = "id"
        override val uriScheme = "songs"
        override val routePrefix = "/songs"
        override fun parseRouteParam(value: String): String = value
        override fun validateId(id: String): Boolean = id.isNotBlank()
        override fun formatIdForUrl(id: String): String = id
        override suspend fun planStream(id: String, range: CloudStreamSecurity.RangeHeaderValidation): StreamPlan =
            StreamPlan.Upstream(upstreamUrl, range.normalizedHeader)
    }

    private val song = ByteArray(200_000) { (it % 251).toByte() }

    private var answer: (Request, Call) -> Response = { request, _ -> request.answered(200, song.toResponseBody()) }

    private val proxy = SongProxy(
        OkHttpClient.Builder().addInterceptor { chain -> answer(chain.request(), chain.call()) }.build()
    )
    private val player = OkHttpClient()

    @AfterEach
    fun stopProxy() = proxy.stop()

    @Test
    fun `the player learns how long a file is and reads it from any position`() = runBlocking {
        answer = { request, _ ->
            when (val from = request.header("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()) {
                null -> request.answered(200, song.toResponseBody()) { header("Accept-Ranges", "bytes") }
                else -> request.answered(206, song.copyOfRange(from, song.size).toResponseBody()) {
                    header("Content-Range", "bytes $from-${song.size - 1}/${song.size}")
                }
            }
        }
        val url = startedUrl()

        val whole = readAsPlayer(url)
        assertThat(whole.length).isEqualTo(song.size.toLong())
        assertThat(whole.data).isEqualTo(song)

        val rest = readAsPlayer(url, position = 150_001)
        assertThat(rest.length).isEqualTo(song.size - 150_001L)
        assertThat(rest.data).isEqualTo(song.copyOfRange(150_001, song.size))
    }

    @Test
    fun `a range answered with the whole file still plays from the requested position`() = runBlocking {
        val rest = readAsPlayer(startedUrl(), position = 120_000)

        assertThat(rest.length).isEqualTo(80_000)
        assertThat(rest.data).isEqualTo(song.copyOfRange(120_000, song.size))
    }

    @Test
    fun `a stream of unknown length is not given one`() = runBlocking {
        answer = { request, _ -> request.answered(200, Buffer().write(song).asResponseBody(null, -1L)) }

        val stream = readAsPlayer(startedUrl())

        assertThat(stream.length).isEqualTo(C.LENGTH_UNSET.toLong())
        assertThat(stream.data).isEqualTo(song)
    }

    @Test
    fun `an address from before a restart is no longer taken for the proxy's own`() = runBlocking {
        val oldUrl = startedUrl()
        assertThat(proxy.isProxyUri(uri(oldUrl))).isTrue()

        proxy.stop()
        assertThat(proxy.isReady()).isFalse()
        assertThat(proxy.getProxyUrl("song")).isNull()
        assertThat(proxy.isProxyUri(uri(oldUrl))).isFalse()

        val newUrl = startedUrl()
        assertThat(newUrl).isNotEqualTo(oldUrl)
        assertThat(proxy.isProxyUri(uri(oldUrl))).isFalse()
        assertThat(proxy.isProxyUri(uri(newUrl))).isTrue()
        assertThat(readAsPlayer(newUrl).data).isEqualTo(song)
    }

    @Test
    fun `a server that comes up after the proxy was stopped is not used`() = runBlocking {
        repeat(25) { round ->
            val starting = launch(Dispatchers.IO) { proxy.ensureReady(timeoutMs = 50) }
            delay(round % 5L)
            proxy.stop()
            starting.join()
        }
        proxy.stop()
        delay(200)
        assertThat(proxy.isReady()).isFalse()

        assertThat(readAsPlayer(startedUrl()).data).isEqualTo(song)
    }

    @Test
    fun `failures tell a server that is down from an answer that will not get better`() = runBlocking {
        // What the player gets, by what the server said: 502 to 504 mean waiting, the rest skipping.
        mapOf(502 to 502, 503 to 503, 504 to 504, 522 to 502, 500 to 500, 400 to 400, 410 to 410).forEach { (upstream, expected) ->
            answer = { request, _ -> request.answered(upstream, "".toResponseBody()) }
            assertThat(statusOf(startedUrl())).isEqualTo(expected)
        }

        // Subsonic reports a missing song as a document with status 200.
        answer = { request, _ -> request.answered(200, "<error/>".toResponseBody(), type = "text/xml") }
        assertThat(statusOf(startedUrl())).isEqualTo(415)

        proxy.upstreamUrl = "https://elsewhere.example/stream"
        assertThat(statusOf(startedUrl())).isEqualTo(403)
    }

    @Test
    fun `a player that leaves ends the upstream request`() = runBlocking {
        val upstreamCall = AtomicReference<Call>()
        answer = { request, call ->
            upstreamCall.set(call)
            request.answered(200, EndlessWait(call).buffer().asResponseBody(null, -1L))
        }
        val request = Request.Builder().url(startedUrl()).build()
        val playerCall = player.newCall(request)
        val reading = launch(Dispatchers.IO) { runCatching { playerCall.execute().use { it.body.bytes() } } }
        waitUntil { upstreamCall.get() != null }
        delay(100)

        playerCall.cancel()

        waitUntil { upstreamCall.get().isCanceled() }
        reading.join()
    }

    /** Sends nothing until the call it belongs to is cancelled. */
    private class EndlessWait(private val call: Call) : Source {
        override fun read(sink: Buffer, byteCount: Long): Long {
            while (!call.isCanceled()) Thread.sleep(10)
            throw java.io.IOException("Canceled")
        }

        override fun timeout(): Timeout = Timeout.NONE
        override fun close() = Unit
    }

    private class PlayerRead(val length: Long, val data: ByteArray)

    private suspend fun startedUrl(): String {
        check(proxy.ensureReady())
        return checkNotNull(proxy.getProxyUrl("song"))
    }

    private fun readAsPlayer(url: String, position: Long = 0L): PlayerRead {
        val dataSource = SafeHttpDataSource.Factory(player, isAllowedLoopbackUri = proxy::isProxyUri).createDataSource()
        try {
            val length = dataSource.open(DataSpec.Builder().setUri(uri(url)).setPosition(position).build())
            val data = Buffer()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val read = dataSource.read(chunk, 0, chunk.size)
                if (read == C.RESULT_END_OF_INPUT) break
                data.write(chunk, 0, read)
            }
            return PlayerRead(length, data.readByteArray())
        } finally {
            dataSource.close()
        }
    }

    private fun statusOf(url: String): Int = player.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    private suspend fun waitUntil(condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Condition not met within 5 s")
    }

    private fun uri(raw: String): Uri = mockk {
        every { this@mockk.toString() } returns raw
    }

    private fun Request.answered(
        code: Int,
        body: ResponseBody,
        type: String = "audio/flac",
        more: Response.Builder.() -> Unit = {}
    ): Response = Response.Builder()
        .request(this)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .header("Content-Type", type)
        .body(body)
        .apply(more)
        .build()
}
