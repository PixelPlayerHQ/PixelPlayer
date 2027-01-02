package com.pixel.player.desktop.engine

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.server.FakeFileServer
import com.pixel.player.desktop.server.HttpRequest
import com.sun.net.httpserver.HttpExchange
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.io.path.readBytes
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir

/** Songs from a web server, played by the engine without a device. */
@Timeout(180)
class SongStreamTest {
    @TempDir
    lateinit var folder: Path

    private val server = FakeFileServer()
    private val streams = ArrayList<SongStream>()

    @AfterEach
    fun close() {
        streams.forEach(SongStream::close)
        server.close()
    }

    private fun make(name: String, signal: String, seconds: Int, vararg options: String): Path {
        val file = folder.resolve(name)
        TestAudio.ffmpeg("-f", "lavfi", "-i", "aevalsrc=$signal|$signal:d=$seconds:s=44100", *options, file.toString())
        server.files[name] = file.readBytes()
        return file
    }

    private fun stream(name: String) =
        SongStream(folder.resolve("loading-${streams.size}-$name"), HttpRequest("${server.url}/$name")).also { streams += it }

    private fun source(token: Long, name: String) = EngineSource(token, "", stream = stream(name))

    private fun NativeAudioEngine.take(frames: Int) = FloatArray(frames * 2).also { render(it) }
    private fun NativeAudioEngine.events() = generateSequence { pollEvent() }.toList()

    private fun cutNoise(): FloatArray {
        val whole = make("whole.flac", NOISE, 6)
        for ((name, filter) in listOf("first" to "atrim=end_sample=$CUT", "second" to "atrim=start_sample=$CUT,asetpts=PTS-STARTPTS")) {
            val file = folder.resolve("$name.flac")
            TestAudio.ffmpeg("-i", whole.toString(), "-af", filter, file.toString())
            server.files["$name.flac"] = file.readBytes()
        }
        return TestAudio.decode(whole, 44_100)
    }

    private fun assertGapless(expected: FloatArray) = NativeAudioEngine.offline(44_100).use { engine ->
        engine.play(source(1, "first.flac"))
        engine.setNext(source(2, "second.flac"))
        val played = engine.take(expected.size / 2 + 1_000)
        assertThat(played.copyOf(expected.size).contentEquals(expected)).isTrue()
        assertThat(played.drop(expected.size).all { it == 0f }).isTrue()
        assertThat(engine.events().filterIsInstance<EngineEvent.Started>().map { it.token }).containsExactly(1L, 2L).inOrder()
    }

    @Test
    fun `two FLAC files from a server join to the very sample`() = assertGapless(cutNoise())

    @Test
    fun `a slow server that drops its connections changes no sample`() {
        val expected = cutNoise()
        server.bytesPerSecond = 2_000_000
        server.dropAfter = 90_000
        server.drops.set(5)
        assertGapless(expected)
        assertThat(server.ranges.size).isAtLeast(7)
    }

    @Test
    fun `a server without ranges works too`() {
        val expected = cutNoise()
        server.hasRanges = false
        server.dropAfter = 50_000
        server.drops.set(1)
        assertGapless(expected)
    }

    @Test
    fun `an Ogg song plays to its end when nobody knows how long it is`() {
        for ((name, options) in listOf("song.opus" to arrayOf("-c:a", "libopus"), "song.ogg" to arrayOf("-c:a", "vorbis", "-strict", "-2"))) {
            val expected = TestAudio.decode(make(name, NOISE, 5, *options), 48_000)
            server.hasRanges = false
            server.hasLength = false
            NativeAudioEngine.offline(48_000).use { engine ->
                engine.play(source(1, name))
                val played = engine.take(expected.size / 2 + 4_800)
                val length = (played.indexOfLast { it != 0f } + 1) / 2
                assertWithMessage(name).that(length).isIn(expected.size / 2 - 480..expected.size / 2 + 480)
            }
        }
    }

    @Test
    fun `a jump loads the new place first and lands on the very sample`() {
        for ((name, options) in listOf(
            "song.flac" to emptyArray(),
            "song.mp3" to arrayOf("-c:a", "libmp3lame", "-b:a", "320k"),
            "song.m4a" to arrayOf("-c:a", "aac", "-b:a", "256k"),
            "song.opus" to arrayOf("-c:a", "libopus", "-b:a", "256k"),
        )) {
            val file = make(name, NOISE, 60, *options)
            val whole = NativeAudioEngine.offline(44_100).use { engine ->
                engine.play(EngineSource(1, file.toString()))
                engine.take(44_100 * 60)
            }
            server.bytesPerSecond = 1_000_000
            server.ranges.clear()
            NativeAudioEngine.offline(44_100).use { engine ->
                engine.play(source(1, name))
                engine.take(1_000)
                for (ms in listOf(50_000L, 20_000L, 100L)) {
                    engine.seekTo(ms)
                    assertThat(engine.positionMs()).isEqualTo(ms)
                    val played = engine.take(8_192)
                    val target = (ms * 44_100 / 1_000).toInt()
                    // The jump takes the engine a block or two, and then it fades in.
                    val difference = (0..4).minOf { blocks ->
                        (6_000 until 16_000).maxOf { abs(played[it] - whole[(target - blocks * 512) * 2 + it]) }
                    }
                    assertWithMessage("$name at $ms ms").that(difference).isLessThan(2e-3f)
                }
            }
            if (name.endsWith("flac")) assertWithMessage(name).that(server.ranges.any { !it.startsWith("0-") }).isTrue()
            server.bytesPerSecond = 0
        }
    }

    @Test
    fun `the whole song ends up in its file`() = runBlocking<Unit> {
        make("song.flac", NOISE, 20)
        server.bytesPerSecond = 3_000_000
        val stream = stream("song.flac")
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(EngineSource(1, "", stream = stream), startMs = 15_000)
            engine.take(1_000)
            stream.load()
        }
        var state = stream.await(0, 1)
        while (!state.isFinal) state = stream.await(state.loaded, 200_000)
        assertThat(state.status).isEqualTo(StreamState.Status.Complete)
        assertThat(stream.file.readBytes().contentEquals(server.files["song.flac"])).isTrue()
    }

    @Test
    fun `what the server says instead of a song comes out`() = runBlocking<Unit> {
        server.files["missing.flac"] = ByteArray(0)
        for ((status, answer) in listOf(404 to "nothing", 401 to "")) {
            server.status = status.takeIf { it == 401 }
            val stream = stream("other.flac")
            NativeAudioEngine.offline(44_100).use { engine ->
                engine.play(EngineSource(7, "", stream = stream))
                engine.take(1_000)
                val failed = engine.events().filterIsInstance<EngineEvent.Failed>().single()
                assertThat(failed.token).isEqualTo(7)
                assertThat(failed.message).doesNotContain("127.0.0.1")
            }
            val state = stream.state()
            assertThat(state.failure).isEqualTo(StreamFailure.Refused)
            assertThat(state.httpStatus).isEqualTo(status)
            assertThat(state.answer).isEqualTo(answer)
        }
    }

    @Test
    fun `a server that is gone is given up soon, and found again`() {
        val expected = TestAudio.decode(make("song.flac", NOISE, 2), 44_100)
        val closed = FakeFileServer().apply { close() }
        val lost = SongStream(folder.resolve("lost"), HttpRequest("${closed.url}/song.flac")).also { streams += it }
        val start = TimeSource.Monotonic.markNow()
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(EngineSource(1, "", stream = lost))
            engine.setNext(source(2, "song.flac"))
            engine.take(1_000)
            assertThat(engine.events().filterIsInstance<EngineEvent.Failed>().map { it.token }).containsExactly(1L)
            engine.play(source(3, "song.flac"))
            val played = engine.take(expected.size / 2 + 1_024)
            // The music of before is faded out first, in a block or two of its own.
            assertThat((0..2).any { played.copyOfRange(it * 1_024, it * 1_024 + expected.size).contentEquals(expected) }).isTrue()
        }
        assertThat(start.elapsedNow()).isLessThan(15.seconds)
    }

    @Test
    fun `calls are answered while the engine waits for a server`() {
        make("song.flac", NOISE, 30)
        server.bytesPerSecond = 20_000
        NativeAudioEngine().use { engine ->
            engine.play(source(1, "song.flac"), startMs = 20_000)
            Thread.sleep(300)
            assertThat(engine.positionMs()).isEqualTo(20_000)
            assertThat(engine.events()).contains(EngineEvent.LoadingChanged(true))
            engine.pause()
            Thread.sleep(100)
            assertThat(engine.events()).contains(EngineEvent.PlayingChanged(false))
            engine.seekTo(5_000)
            assertThat(engine.positionMs()).isEqualTo(5_000)
            engine.stop()
            server.bytesPerSecond = 0
            engine.play(source(2, "song.flac"), startMs = 10_000)
            val end = System.nanoTime() + 5_000_000_000
            while (engine.positionMs() < 10_200 && System.nanoTime() < end) Thread.sleep(10)
            assertThat(engine.positionMs()).isAtLeast(10_200)
        }
    }

    private suspend fun SongStream.end(): StreamState = withTimeout(10.seconds) {
        load()
        var state = await(0, 1)
        while (!state.isFinal) state = await(state.loaded, 100_000)
        state
    }

    @Test
    fun `a song that never ends does not fill the disk`() = runBlocking<Unit> {
        val endless = object : FakeFileServer() {
            override fun handle(exchange: HttpExchange) {
                exchange.responseHeaders["Content-Type"] = "audio/flac"
                // Without a length.
                exchange.sendResponseHeaders(200, 0)
                while (true) exchange.responseBody.write(ByteArray(64 * 1024))
            }
        }
        endless.use {
            val stream = SongStream(folder.resolve("endless"), HttpRequest(endless.url), limits = StreamLimits(maxUnknownBytes = 4_000_000)).also { streams += it }
            assertThat(stream.end().failure).isEqualTo(StreamFailure.Disk)
            assertThat(stream.file.fileSize()).isAtMost(4_000_000)
        }
        server.files["song.flac"] = ByteArray(100_000)
        val stream = SongStream(folder.resolve("full"), HttpRequest("${server.url}/song.flac"), limits = StreamLimits(reservedBytes = Long.MAX_VALUE)).also { streams += it }
        assertThat(stream.end().failure).isEqualTo(StreamFailure.Disk)
        assertThat(stream.file.fileSize()).isEqualTo(0)
    }

    @Test
    fun `a server that always breaks off at the same place is given up`() = runBlocking<Unit> {
        server.files["song.flac"] = ByteArray(200_000)
        server.hasRanges = false
        server.dropAfter = 50_000
        server.drops.set(Int.MAX_VALUE)
        val stream = SongStream(folder.resolve("song"), HttpRequest("${server.url}/song.flac"), limits = StreamLimits(patience = 1.seconds)).also { streams += it }
        assertThat(stream.end().failure).isEqualTo(StreamFailure.Network)
        assertThat(stream.state().loaded).isEqualTo(50_000)
    }

    /** Sends at most 40,000 bytes at a time, and says about them what [rangeOf] makes of their start, end and total. */
    private fun loadInParts(rangeOf: (Long, Long, Int) -> String?): StreamState {
        val song = ByteArray(100_000) { it.toByte() }
        val parts = object : FakeFileServer() {
            override fun handle(exchange: HttpExchange) {
                val from = exchange.requestHeaders.getFirst("Range").removePrefix("bytes=").substringBefore('-').toInt()
                if (from >= song.size) return exchange.send(416, "audio/flac", ByteArray(0))
                val to = minOf(from + 40_000, song.size) - 1
                rangeOf(from.toLong(), to.toLong(), song.size)?.let { exchange.responseHeaders["Content-Range"] = it }
                exchange.send(206, "audio/flac", song.copyOfRange(from, to + 1))
            }
        }
        return parts.use {
            val stream = SongStream(folder.resolve("parts-${streams.size}"), HttpRequest(parts.url)).also { streams += it }
            val state = runBlocking { stream.end() }
            if (state.status == StreamState.Status.Complete) assertThat(stream.file.readBytes()).isEqualTo(song)
            state
        }
    }

    @Test
    fun `a part of a song is never taken for all of it`() {
        // A server may send less than it was asked for, also without telling how much there is.
        assertThat(loadInParts { from, to, total -> "bytes $from-$to/$total" }.status).isEqualTo(StreamState.Status.Complete)
        assertThat(loadInParts { from, to, _ -> "bytes $from-$to/*" }.status).isEqualTo(StreamState.Status.Complete)
        for (wrong in listOf<(Long, Long, Int) -> String?>(
            { _, _, _ -> null },
            { _, _, _ -> "bytes" },
            { from, to, total -> "bytes ${from + 1}-$to/$total" },
            { from, to, total -> "bytes $from-${to - 1}/$total" },
            { from, to, _ -> "bytes $from-$to/$to" },
        )) {
            assertThat(loadInParts(wrong).failure).isEqualTo(StreamFailure.Refused)
        }
    }

    private companion object {
        const val CUT = 123_457
        /** Every place sounds different, and nothing of it compresses. The engine fades in what does not start with silence. */
        const val NOISE = "0.4*(2*random(0)-1)*min(n\\,1)"
    }
}
