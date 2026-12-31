package com.pixel.player.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.playback.NavidromeStreamFormat
import com.pixel.player.data.navidrome.playback.NavidromeStreamProfileSelector
import com.pixel.player.data.navidrome.playback.NavidromeTranscodeProfile
import com.pixel.player.data.navidrome.playback.SubsonicStreamParams
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.stream.OggGranuleOffsetInputStream
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java.util.concurrent.CopyOnWriteArrayList

class NavidromeStreamProxyTest {

    private var authMethod = NavidromeAuthMethod.TOKEN
    private var serverHost = "https://server-a.example"
    private var offsetSupported = true

    private val api = mockk<NavidromeApiService> {
        every { activeAuthMethod } answers { authMethod }
        every { supports(any(), any()) } answers { offsetSupported }
    }
    private val repository = mockk<NavidromeRepository> {
        every { isLoggedIn } returns true
        every { this@mockk.api } returns this@NavidromeStreamProxyTest.api
        every { getStreamUrl(any(), any()) } answers {
            val id = firstArg<String>()
            val params = secondArg<SubsonicStreamParams>()
            "$serverHost/rest/stream.view?id=$id&auth=${authMethod.name}&format=${params.format}" +
                params.timeOffsetSeconds?.let { "&timeOffset=$it" }.orEmpty()
        }
        every { serverUrl } answers { serverHost }
        coEvery { cachedSong(any()) } returns null
    }
    private val accounts = mockk<NavidromeAccounts>().also {
        every { it.get(ACCOUNT) } returns repository
    }
    private val profileSelector = mockk<NavidromeStreamProfileSelector> {
        coEvery { streamProfile(api) } returns NavidromeTranscodeProfile.ORIGINAL
    }

    private val proxy = NavidromeStreamProxy(
        accounts = Lazy { accounts },
        profileSelector = profileSelector,
        okHttpClient = OkHttpClient()
    )

    @Test
    fun `songs of a public server play over http`() = runBlocking {
        serverHost = "http://server-a.example"
        assertThat(play(NavidromeTranscodeProfile.ORIGINAL).code).isEqualTo(200)
    }

    @Test
    fun `invalidateAccount clears cached stream URLs for the same song id`() = runTest {
        val key = NavidromeStreamKey(ACCOUNT, "42")
        val urlA = proxy.resolveStreamUrlForTest(key)
        assertThat(urlA).contains("server-a.example")
        assertThat(proxy.urlCacheSize()).isEqualTo(1)

        // Credential/server change: invalidateAccount must purge cache so the same song resolves fresh.
        serverHost = "https://server-b.example"
        proxy.invalidateAccount(ACCOUNT)
        assertThat(proxy.urlCacheSize()).isEqualTo(0)

        val urlB = proxy.resolveStreamUrlForTest(key)

        assertThat(urlB).contains("server-b.example")
        assertThat(urlB).isNotEqualTo(urlA)
        assertThat(proxy.urlCacheSize()).isEqualTo(1)
    }

    @Test
    fun `auth method fallback misses stale cached stream URLs`() = runTest {
        val key = NavidromeStreamKey(ACCOUNT, "42")
        val tokenUrl = proxy.resolveStreamUrlForTest(key)
        assertThat(tokenUrl).contains("auth=TOKEN")

        authMethod = NavidromeAuthMethod.PASSWORD
        val passwordUrl = proxy.resolveStreamUrlForTest(key)

        assertThat(passwordUrl).contains("auth=PASSWORD")
        assertThat(passwordUrl).isNotEqualTo(tokenUrl)
    }

    @Test
    fun `urlCache is bounded and evicts oldest entries when over capacity`() = runTest {
        repeat(300) { i ->
            proxy.resolveStreamUrlForTest(NavidromeStreamKey(ACCOUNT, "song-$i"))
        }

        assertThat(proxy.urlCacheSize()).isAtMost(256)
    }

    @Test
    fun `a range of a transcode is answered from one restarted at that time`() = runBlocking {
        play(MP3_128) {
            transcoder.requests.clear()
            val rest = read(it, "bytes=${16_000 * 30 + 4_000}-")

            assertThat(rest.code).isEqualTo(206)
            assertThat(transcoder.requests.single().queryParameter("timeOffset")).isEqualTo("30")
            // The quarter second between the restart and the requested byte is left out.
            assertThat(rest.data.count { byte -> byte == 1.toByte() }).isEqualTo(TRANSCODE_BYTES - 4_000)
        }
        Unit
    }

    @Test
    fun `without transcode offsets a range is served by leaving out what comes before it`() = runBlocking {
        offsetSupported = false
        transcoder.audio = { ByteArray(960_000) { index -> if (index < 480_000) 1 else 2 } }

        play(MP3_128) {
            val rest = read(it, "bytes=480000-")
            assertThat(rest.code).isEqualTo(206)
            assertThat(rest.data.first()).isEqualTo(2)
            assertThat(rest.data.count { byte -> byte == 2.toByte() }).isEqualTo(480_000)
        }
        Unit
    }

    @Test
    fun `a broken connection is picked up without the player noticing`() = runBlocking {
        val whole = ByteArray(960_000) { 1 }
        transcoder.audio = { offset -> whole.copyOfRange(offset * 16_000, whole.size) }
        transcoder.breakOnceAfter = 500_000

        val stream = play(MP3_128)

        assertThat(stream.data.size.toLong()).isEqualTo(stream.contentLength)
        assertThat(stream.data.count { it == 1.toByte() }).isEqualTo(960_000)
        assertThat(transcoder.requests.map { it.queryParameter("timeOffset") }).containsExactly(null, "31").inOrder()
    }

    @Test
    fun `a server that promises more than it has ends the song instead of failing it`() = runBlocking {
        // Stops 1 s short of the length it declared, and again when asked for the rest.
        transcoder.audio = { offset -> ByteArray((59 - offset).coerceAtLeast(0) * 16_000) { 1 } }
        transcoder.breaksAtEnd = true

        val stream = play(MP3_128)

        assertThat(stream.data.size.toLong()).isEqualTo(stream.contentLength)
        assertThat(stream.data.count { it == 1.toByte() }).isEqualTo(59 * 16_000)
    }

    @Test
    fun `the end of an opus stream tells the song's length without another transcode`() = runBlocking {
        play(NavidromeTranscodeProfile(NavidromeStreamFormat.OPUS, 128)) {
            transcoder.requests.clear()
            val length = read(it, null).contentLength
            transcoder.requests.clear()

            val end = read(it, "bytes=${length - 65_307}-")

            assertThat(end.code).isEqualTo(206)
            assertThat(end.data.size).isEqualTo(65_307)
            // A page that is only a header; filling follows it.
            val page = end.data.copyOf(27)
            assertThat(String(page, 0, 4, Charsets.US_ASCII)).isEqualTo("OggS")
            assertThat(Buffer().write(page, 6, 8).readLongLe()).isEqualTo(60L * 48_000)
            assertThat(page.copyOf().also { OggGranuleOffsetInputStream.writeCrc(it) }).isEqualTo(page)
            assertThat(transcoder.requests).isEmpty()
        }
        Unit
    }

    @Test
    fun `an opus stream given up during an outage goes on inside the page the player had reached`() = runBlocking {
        val song = opusSong(fromSecond = 0)
        transcoder.audio = { offset -> opusSong(offset) }
        val opus = NavidromeTranscodeProfile(NavidromeStreamFormat.OPUS, 128)
        // The proxy got 30 s, and the player only a part of it.
        val servedUntil = opusHeaders().size + 30 * opusPage(0, 0).size
        val reached = servedUntil - 123_456

        play(opus, reconnectDelaysMs = longArrayOf(0, 0)) { url ->
            transcoder.breakOnceAfter = servedUntil
            transcoder.isDownAfterBreak = true
            assertThrows<IOException> { read(url, range = null) }

            // Still out of reach: what the proxy has is kept for the next try.
            assertThrows<IOException> { read(url, "bytes=$reached-") }

            transcoder.isDown = false
            transcoder.requests.clear()
            val rest = read(url, "bytes=$reached-")

            assertThat(rest.code).isEqualTo(206)
            assertThat(transcoder.requests.single().queryParameter("timeOffset")).isEqualTo("30")
            val expected = song.copyOfRange(reached, song.size)
            assertThat(rest.data.copyOf(expected.size).contentEquals(expected)).isTrue()
            assertThat(rest.data.drop(expected.size).all { it == 0.toByte() }).isTrue()
        }
        Unit
    }

    private fun opusHeaders(): ByteArray = oggPage(0L, "OpusHead".toByteArray()) + oggPage(0L, "OpusTags".toByteArray())

    /** Second [second] of the song, in a stream that was started at [offset]. */
    private fun opusPage(second: Int, offset: Int): ByteArray =
        oggPage((second + 1 - offset) * 48_000L, ByteArray(16_000) { (second + 1).toByte() })

    private fun opusSong(fromSecond: Int): ByteArray = Buffer().apply {
        write(opusHeaders())
        for (second in fromSecond until 60) write(opusPage(second, fromSecond))
    }.readByteArray()

    private fun oggPage(granule: Long, body: ByteArray): ByteArray {
        val lacing = ByteArray(body.size / 255 + 1) { index -> minOf(255, body.size - index * 255).toByte() }
        val page = Buffer().writeUtf8("OggS").writeShort(0).writeLongLe(granule).write(ByteArray(12))
            .writeByte(lacing.size).write(lacing).write(body).readByteArray()
        OggGranuleOffsetInputStream.writeCrc(page)
        return page
    }

    /** A server that transcodes 60 s songs into the bytes of [audio], given the offset in seconds. */
    private class FakeTranscoder : Interceptor {
        val requests = CopyOnWriteArrayList<HttpUrl>()
        var audio: (offsetSeconds: Int) -> ByteArray = { ByteArray(TRANSCODE_BYTES) { 1 } }
        var breakOnceAfter: Int? = null
        var breaksAtEnd = false
        var isDownAfterBreak = false
        @Volatile var isDown = false

        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url
            requests += url
            if (isDown) throw ConnectException("Network is unreachable")
            val data = audio(url.queryParameter("timeOffset")?.toInt() ?: 0)
            val breakAfter = breakOnceAfter ?: data.size.takeIf { breaksAtEnd }
            if (breakOnceAfter != null) isDown = isDownAfterBreak
            breakOnceAfter = null
            val source = Buffer().write(data, 0, breakAfter ?: data.size)
            val body = object : ForwardingSource(source) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val read = super.read(sink, byteCount)
                    if (read == -1L && breakAfter != null) throw ProtocolException("unexpected end of stream")
                    return read
                }
            }
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", if (url.queryParameter("format") == "opus") "audio/ogg" else "audio/mpeg")
                .header("Accept-Ranges", "none")
                .header("X-Content-Duration", "60")
                .body(body.buffer().asResponseBody(null, -1L))
                .build()
        }
    }

    private class Stream(val code: Int, val contentLength: Long, val data: ByteArray)

    private val transcoder = FakeTranscoder()

    /** Opens a song from its start like the player does, and lets [then] ask for more of it. */
    private suspend fun play(
        profile: NavidromeTranscodeProfile,
        reconnectDelaysMs: LongArray? = null,
        then: (url: String) -> Unit = {}
    ): Stream {
        coEvery { profileSelector.streamProfile(api) } returns profile
        val proxy = NavidromeStreamProxy(
            accounts = Lazy { accounts },
            profileSelector = profileSelector,
            okHttpClient = OkHttpClient.Builder().addInterceptor(transcoder).build()
        )
        reconnectDelaysMs?.let { proxy.reconnectDelaysMs = it }
        try {
            check(proxy.ensureReady())
            val url = checkNotNull(proxy.getProxyUrl(NavidromeStreamKey(ACCOUNT, "42")))
            return read(url, range = null).also { then(url) }
        } finally {
            proxy.stop()
        }
    }

    private fun read(url: String, range: String?): Stream {
        val request = Request.Builder().url(url).apply { range?.let { header("Range", it) } }.build()
        return OkHttpClient().newCall(request).execute().use { Stream(it.code, it.body.contentLength(), it.body.bytes()) }
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
        const val TRANSCODE_BYTES = 200_000
        val MP3_128 = NavidromeTranscodeProfile(NavidromeStreamFormat.MP3, 128)
    }
}
