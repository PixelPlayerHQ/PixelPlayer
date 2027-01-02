package com.pixel.player.data.youtube.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.SafeHttpDataSource
import com.pixel.player.data.service.player.isServerUnreachable
import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.innertube.InnerTubeClient
import com.pixel.player.data.youtube.innertube.InnerTubeClientInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Plays through the proxy as ExoPlayer does, with YouTube's two servers replaced. */
class YouTubeStreamProxyTest {

    /** The files of the song by itag. */
    private val files = mutableMapOf(
        251 to ByteArray(300_000) { (it % 251).toByte() },
        250 to ByteArray(150_000) { (it % 241).toByte() },
        140 to ByteArray(280_000) { (it % 239).toByte() },
    )
    private val formatsOf = mapOf("VISIONOS" to listOf(251, 250, 140), "IOS_PRODUCER" to listOf(140))

    private val nowMs = AtomicLong(1_000_000L)
    private var networkId = 1L
    private var isMetered = false
    private val isEnabled = MutableStateFlow(true)
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** What the player endpoint answers to the client of that name. */
    private var playerAnswer: (client: String) -> JsonObject = ::streamsAnswer

    /** Whether the audio server takes an address, by the client that got it and its number. */
    private var isRefused: (client: String, number: Int) -> Boolean = { _, _ -> false }

    private val askedClients = CopyOnWriteArrayList<String>()
    private val ranges = CopyOnWriteArrayList<String?>()
    private val wifiBytes = AtomicLong()
    private val mobileBytes = AtomicLong()

    private val innerTube = mockk<InnerTubeClient> {
        coEvery { post("player", any(), any()) } coAnswers {
            val client = secondArg<InnerTubeClientInfo>().name
            askedClients += client
            playerAnswer(client)
        }
        coEvery { refreshVisitorData() } returns "visitor"
    }
    private val preferences = mockk<YouTubeMusicPreferences> {
        every { enabled } returns isEnabled
        every { wifiQuality } returns flowOf(YouTubeAudioQuality.HIGH)
        every { mobileQuality } returns flowOf(YouTubeAudioQuality.MEDIUM)
    }
    private val resolver = YouTubeStreamResolver(
        innerTube = { innerTube },
        preferences = preferences,
        decoders = mockk { every { canPlay(any()) } returns true },
    ).apply { elapsedRealtimeMs = nowMs::get }

    private var audioServer: (Request) -> Response = ::serveAudio
    private val proxy = YouTubeStreamProxy(
        resolver = resolver,
        preferences = preferences,
        network = mockk {
            every { id() } answers { networkId }
            every { isMetered() } answers { this@YouTubeStreamProxyTest.isMetered }
        },
        usageMeter = mockk {
            every { add(any(), any()) } answers {
                (if (secondArg()) mobileBytes else wifiBytes).addAndGet(firstArg<Int>().toLong())
            }
        },
        scope = scope,
        okHttpClient = OkHttpClient.Builder().addInterceptor { chain -> audioServer(chain.request()) }.build(),
    ).apply { elapsedRealtimeMs = nowMs::get }

    @AfterEach
    fun stopProxy() {
        scope.cancel()
        proxy.stop()
    }

    private fun streamsAnswer(client: String): JsonObject {
        val number = askedClients.size
        val formats = formatsOf.getValue(client).joinToString(",") { itag ->
            val type = if (itag == 140) "audio/mp4; codecs=\\\"mp4a.40.2\\\"" else "audio/webm; codecs=\\\"opus\\\""
            """{"itag":$itag,"url":"https://rr1.googlevideo.com/videoplayback?itag=$itag&client=$client&number=$number",
                "mimeType":"$type","averageBitrate":130000,"contentLength":"${files.getValue(itag).size}","loudnessDb":4.5}"""
        }
        return json(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"expiresInSeconds":"21540","adaptiveFormats":[$formats]}}"""
        )
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun serveAudio(request: Request): Response {
        val range = request.header("Range").also { ranges += it }
        val url = request.url
        if (isRefused(url.queryParameter("client")!!, url.queryParameter("number")!!.toInt())) return request.answered(403)
        val file = files.getValue(url.queryParameter("itag")!!.toInt())
        val start = range!!.removePrefix("bytes=").substringBefore('-').toInt()
        val end = range.substringAfter('-').toIntOrNull() ?: file.lastIndex
        return request.answered(206, file.copyOfRange(start, end + 1), "bytes $start-$end/${file.size}")
    }

    private fun Request.answered(code: Int, body: ByteArray = ByteArray(0), contentRange: String? = null): Response =
        Response.Builder()
            .request(this)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("")
            .header("Content-Type", if (code == 206) "audio/webm" else "text/plain")
            .apply { contentRange?.let { header("Content-Range", it) } }
            .body(body.toResponseBody())
            .build()

    @Test
    fun `a song is asked for as a range even when the player wants all of it`() = runBlocking<Unit> {
        val whole = play()

        assertThat(whole).isEqualTo(files[251])
        assertThat(ranges).containsExactly("bytes=0-299999")
        waitUntil { wifiBytes.get() == 300_000L }
        assertThat(mobileBytes.get()).isEqualTo(0L)
    }

    @Test
    fun `a long song is asked for in pieces and reaches the player as one`() = runBlocking<Unit> {
        val long = Random(1).nextBytes(20_000_000)
        files[251] = long

        assertThat(play().contentEquals(long)).isTrue()
        assertThat(ranges)
            .containsExactly("bytes=0-8388607", "bytes=8388608-16777215", "bytes=16777216-19999999").inOrder()

        ranges.clear()
        assertThat(play(position = 11_000_000).contentEquals(long.copyOfRange(11_000_000, long.size))).isTrue()
        assertThat(ranges).containsExactly("bytes=11000000-19388607", "bytes=19388608-19999999").inOrder()
    }

    @Test
    fun `a range of the player is passed on`() = runBlocking<Unit> {
        assertThat(play(position = 100_000, length = 5_000)).isEqualTo(files.getValue(251).copyOfRange(100_000, 105_000))
        assertThat(ranges).containsExactly("bytes=100000-104999")

        assertThat(play(position = 300_000)).isEmpty()
        assertThat(ranges).hasSize(1)
    }

    @Test
    fun `a seek stays in the file the song started with, and the next play follows the network`() = runBlocking<Unit> {
        play()
        isMetered = true
        networkId = 2L

        assertThat(play(position = 200_000)).isEqualTo(files.getValue(251).copyOfRange(200_000, 300_000))
        waitUntil { mobileBytes.get() == 100_000L }

        assertThat(play(playId = 2L)).isEqualTo(files[250])
    }

    @Test
    fun `two players that read the same song keep their own files`() = runBlocking<Unit> {
        play(playId = 1L)
        nowMs.addAndGet(60_000L)
        isMetered = true
        assertThat(play(playId = 2L)).isEqualTo(files[250])

        assertThat(play(position = 250_000, playId = 1L)).isEqualTo(files.getValue(251).copyOfRange(250_000, 300_000))
        assertThat(play(position = 100_000, playId = 2L)).isEqualTo(files.getValue(250).copyOfRange(100_000, 150_000))
    }

    @Test
    fun `an address is used again until shortly before it expires`() = runBlocking<Unit> {
        play()
        nowMs.addAndGet(5 * 3_600_000L)
        play(position = 1_000)
        assertThat(askedClients).hasSize(1)

        nowMs.addAndGet(3_400_000L)
        play(position = 1_000)
        assertThat(askedClients).hasSize(2)
    }

    @Test
    fun `an address is not used on another network`() = runBlocking<Unit> {
        play()
        networkId = 2L
        play(position = 1_000)

        assertThat(askedClients).hasSize(2)
    }

    @Test
    fun `a refused address is replaced without the player noticing`() = runBlocking<Unit> {
        play()
        isRefused = { _, number -> number == 1 }

        assertThat(play(position = 50_000)).isEqualTo(files.getValue(251).copyOfRange(50_000, 300_000))

        assertThat(askedClients).containsExactly("VISIONOS", "VISIONOS")
        assertThat(ranges).containsExactly("bytes=0-299999", "bytes=50000-299999", "bytes=50000-299999").inOrder()
    }

    @Test
    fun `a client whose addresses are all refused makes way for the next one`() = runBlocking<Unit> {
        isRefused = { client, _ -> client == "VISIONOS" }

        assertThat(play()).isEqualTo(files[140])
        assertThat(askedClients).containsExactly("VISIONOS", "VISIONOS", "VISIONOS", "IOS_PRODUCER").inOrder()
        coVerify(exactly = 1) { innerTube.refreshVisitorData() }
    }

    @Test
    fun `a song whose file nobody offers any more is opened again in another one`() = runBlocking<Unit> {
        play()
        isRefused = { client, _ -> client == "VISIONOS" }

        val error = assertThrows<HttpDataSource.InvalidResponseCodeException> { play(position = 100_000) }
        assertThat(asksForReload(error)).isTrue()

        assertThat(play(playId = 2L)).isEqualTo(files[140])
    }

    @Test
    fun `playback is blocked when every address is refused`() = runBlocking<Unit> {
        isRefused = { _, _ -> true }

        val error = assertThrows<HttpDataSource.InvalidResponseCodeException> { play() }

        assertThat(youTubeFailureOf(error)?.problem).isEqualTo(YouTubeProblem.BLOCKED)
        assertThat(isServerUnreachable(error)).isFalse()
        assertThat(ranges).hasSize(4)
    }

    @Test
    fun `a bot check is passed with a new visitor`() = runBlocking<Unit> {
        playerAnswer = { client ->
            if (askedClients.size == 1) json("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""") else streamsAnswer(client)
        }

        assertThat(play()).isEqualTo(files[251])
        coVerify(exactly = 1) { innerTube.refreshVisitorData() }
    }

    @Test
    fun `a song that is not available reaches the player with YouTube's reason`() = runBlocking<Unit> {
        playerAnswer = { json("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Ülkende kullanılamıyor"}}""") }

        val error = assertThrows<HttpDataSource.InvalidResponseCodeException> { play() }

        val failure = youTubeFailureOf(error)
        assertThat(failure?.problem).isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThat(failure?.message).isEqualTo("Ülkende kullanılamıyor")
        // The second client may have what the first one is not given.
        assertThat(askedClients).containsExactly("VISIONOS", "IOS_PRODUCER").inOrder()
        assertThat(ranges).isEmpty()
    }

    @Test
    fun `without a connection the player waits for the network`() = runBlocking<Unit> {
        playerAnswer = { throw YouTubeException(YouTubeProblem.OFFLINE, "offline") }
        assertThat(isServerUnreachable(assertThrows<HttpDataSource.InvalidResponseCodeException> { play() })).isTrue()

        playerAnswer = ::streamsAnswer
        audioServer = { throw ConnectException("no route to host") }
        assertThat(isServerUnreachable(assertThrows<HttpDataSource.InvalidResponseCodeException> { play() })).isTrue()

        audioServer = ::serveAudio
        assertThat(play()).isEqualTo(files[251])
    }

    @Test
    fun `a client that works again is found after both were refused`() = runBlocking<Unit> {
        isRefused = { _, _ -> true }
        assertThrows<HttpDataSource.InvalidResponseCodeException> { play() }
        nowMs.addAndGet(1_000L)
        askedClients.clear()

        // Both were refused lately, and only IOS_PRODUCER works again.
        isRefused = { client, _ -> client == "VISIONOS" }
        resolver.askLast("IOS_PRODUCER")
        nowMs.addAndGet(1_000L)

        assertThat(play(playId = 2L)).isEqualTo(files[140])
        assertThat(askedClients).containsExactly("VISIONOS", "VISIONOS", "VISIONOS", "IOS_PRODUCER").inOrder()
    }

    @Test
    fun `YouTube is not asked for anything while the beta is off`() = runBlocking<Unit> {
        isEnabled.value = false

        val error = assertThrows<HttpDataSource.InvalidResponseCodeException> { play() }

        assertThat(youTubeFailureOf(error)?.message).isEqualTo(YOUTUBE_TURNED_OFF)
        assertThat(askedClients).isEmpty()
    }

    @Test
    fun `turning the beta off ends the use of known addresses`() = runBlocking<Unit> {
        play()
        val address = proxy.getProxyUrl(YouTubePlayKey(VIDEO, 1L))
        isEnabled.value = false
        waitUntil { proxy.getProxyUrl(YouTubePlayKey(VIDEO, 1L)) != address }
        ranges.clear()

        val error = assertThrows<HttpDataSource.InvalidResponseCodeException> { play(playId = 2L) }

        assertThat(youTubeFailureOf(error)?.message).isEqualTo(YOUTUBE_TURNED_OFF)
        assertThat(ranges).isEmpty()
        assertThat(askedClients).hasSize(1)
    }

    @Test
    fun `turning the beta off ends a long stream before its next piece`() = runBlocking<Unit> {
        files[251] = Random(1).nextBytes(20_000_000)
        audioServer = { request ->
            serveAudio(request).also { isEnabled.value = false }
        }

        assertThrows<IOException> { play() }

        assertThat(ranges).containsExactly("bytes=0-8388607")
    }

    @Test
    fun `warming up a song and asking for its loudness leaves one request for all`() = runBlocking<Unit> {
        proxy.warmUp("youtube://$VIDEO")
        assertThat(proxy.trackGainDb("youtube://$VIDEO")).isEqualTo(-4.5f)
        play()

        assertThat(askedClients).hasSize(1)
    }

    /** Every [playId] is a data source of the player, which opens the song anew. */
    private fun play(position: Long = 0L, length: Long = C.LENGTH_UNSET.toLong(), playId: Long = 1L): ByteArray {
        check(runBlocking { proxy.ensureReady() })
        val dataSource = SafeHttpDataSource.Factory(OkHttpClient(), isAllowedLoopbackUri = proxy::isProxyUri).createDataSource()
        try {
            val url = checkNotNull(proxy.getProxyUrl(YouTubePlayKey(VIDEO, playId)))
            val uri = mockk<Uri> { every { this@mockk.toString() } returns url }
            dataSource.open(DataSpec.Builder().setUri(uri).setPosition(position).setLength(length).build())
            val data = Buffer()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val read = dataSource.read(chunk, 0, chunk.size)
                if (read == C.RESULT_END_OF_INPUT) break
                data.write(chunk, 0, read)
            }
            return data.readByteArray()
        } finally {
            dataSource.close()
        }
    }

    private suspend fun waitUntil(condition: suspend () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Condition not met within 5 s")
    }

    private companion object {
        const val VIDEO = "dQw4w9WgXcQ"
    }
}
