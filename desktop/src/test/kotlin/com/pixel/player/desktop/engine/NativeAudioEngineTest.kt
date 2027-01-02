package com.pixel.player.desktop.engine

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.equalizer.AudioEffectsSettings
import com.pixel.player.data.equalizer.EqualizerDsp
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.data.equalizer.ParametricEq
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** Everything here runs offline: the engine without a device. */
class NativeAudioEngineTest {
    @TempDir
    lateinit var folder: Path

    private fun make(name: String, signal: String, seconds: Int, rate: Int = 44_100, vararg options: String): Path {
        val file = folder.resolve(name)
        TestAudio.ffmpeg("-f", "lavfi", "-i", "aevalsrc=$signal|$signal:d=$seconds:s=$rate", *options, file.toString())
        return file
    }

    /** A sine in one file, and the same one cut in two at a place where it is not silent. */
    private fun cutSine(extension: String, vararg options: String): Triple<Path, Path, Path> {
        val whole = make("whole.flac", "0.5*sin(2*PI*300*t)", 4)
        val first = folder.resolve("first.$extension")
        val second = folder.resolve("second.$extension")
        TestAudio.ffmpeg("-i", whole.toString(), "-af", "atrim=end_sample=$CUT", *options, first.toString())
        TestAudio.ffmpeg("-i", whole.toString(), "-af", "atrim=start_sample=$CUT,asetpts=PTS-STARTPTS", *options, second.toString())
        return Triple(whole, first, second)
    }

    private fun source(token: Long, file: Path, gainDb: Float = 0f) = EngineSource(token, file.toString(), gainDb)

    private fun NativeAudioEngine.take(frames: Int) = FloatArray(frames * 2).also { render(it) }

    private fun NativeAudioEngine.events() = generateSequence { pollEvent() }.toList()

    private fun left(samples: FloatArray) = FloatArray(samples.size / 2) { samples[it * 2] }

    /** The largest jump of the slope, which is what a click is. A 300 Hz sine at half level has 0.0009. */
    private fun roughness(samples: FloatArray): Float {
        val left = left(samples)
        return (2 until left.size).maxOf { abs(left[it] - 2 * left[it - 1] + left[it - 2]) }
    }

    private fun level(samples: FloatArray, from: Int, count: Int): Double {
        var sum = 0.0
        for (i in from until from + count) sum += samples[i * 2].toDouble() * samples[i * 2]
        return sqrt(sum / count)
    }

    private fun largestDifference(a: FloatArray, b: FloatArray, from: Int = 0, count: Int = minOf(a.size, b.size)): Float {
        var largest = 0f
        for (i in from until from + count) largest = maxOf(largest, abs(a[i] - b[i]))
        return largest
    }

    @Test
    fun `two FLAC files join to the very sample and a flat equalizer changes no bit`() {
        val (whole, first, second) = cutSine("flac")
        val expected = TestAudio.decode(whole, 44_100)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.update(EngineSettings(equalizer = EqualizerSettings(isEnabled = true)))
            engine.play(source(1, first))
            engine.setNext(source(2, second))
            val played = engine.take(expected.size / 2 + 1_000)

            assertThat(played.copyOf(expected.size)).isEqualTo(expected)
            assertThat(played.drop(expected.size).all { it == 0f }).isTrue()
            assertThat(engine.events()).containsExactly(
                EngineEvent.PlayingChanged(true),
                EngineEvent.Started(1, 2_001),
                EngineEvent.Started(2, 1_999),
                EngineEvent.Ended,
                EngineEvent.PlayingChanged(false),
            )
        }
    }

    @Test
    fun `a join at another rate sounds like one file`() {
        val (whole, first, second) = cutSine("flac")
        for (rate in listOf(48_000, 96_000)) {
            val frames = (176_400L * rate / 44_100).toInt()
            val expected = NativeAudioEngine.offline(rate).use { engine ->
                engine.play(source(1, whole))
                engine.take(frames)
            }
            NativeAudioEngine.offline(rate).use { engine ->
                engine.play(source(1, first))
                engine.setNext(source(2, second))
                val played = engine.take(frames)
                assertThat(largestDifference(played, expected)).isLessThan(1e-6f)
            }
        }
    }

    @Test
    fun `MP3 files join without their padding`() {
        val (whole, first, second) = cutSine("mp3", "-c:a", "libmp3lame", "-b:a", "320k")
        val expected = TestAudio.decode(whole, 44_100)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, first))
            engine.setNext(source(2, second))
            val played = engine.take(expected.size / 2 + 1_000)
            assertThat(largestDifference(played, TestAudio.decode(first, 44_100) + TestAudio.decode(second, 44_100))).isLessThan(1e-5f)
            // The encoder heard silence around each half, so that the last samples before the cut are not exact.
            assertThat(largestDifference(played, expected, count = CUT * 2 - 2_000)).isLessThan(0.01f)
            assertThat(largestDifference(played, expected, from = CUT * 2 + 2_000, count = 80_000)).isLessThan(0.01f)
            assertThat(played.drop(expected.size).all { it == 0f }).isTrue()
        }
    }

    @Test
    fun `different ReplayGain does not click at the join`() {
        val (_, first, second) = cutSine("flac")
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, first, gainDb = -3f))
            engine.setNext(source(2, second, gainDb = -9f))
            val played = engine.take(CUT + 20_000)
            assertThat(roughness(played)).isLessThan(0.002f)
            assertThat(level(played, 20_000, 20_000)).isWithin(0.001).of(0.5 / sqrt(2.0) * 0.7079)
            assertThat(level(played, CUT + 5_000, 14_700)).isWithin(0.001).of(0.5 / sqrt(2.0) * 0.3548)
        }
    }

    @Test
    fun `a crossfade overlaps with constant power`() = assertConstantPower(rate = 44_100, seconds = 4, crossfadeSeconds = 1)

    @Test
    fun `a crossfade longer than what is decoded ahead keeps its power`() = assertConstantPower(rate = 48_000, seconds = 30, crossfadeSeconds = 12)

    /** Each song once with a silent partner, so that the two levels can be told apart. */
    private fun assertConstantPower(rate: Int, seconds: Int, crossfadeSeconds: Int) {
        val sound = make("sound.flac", "0.5*sin(2*PI*1000*t)", seconds)
        val silence = make("silence.flac", "0", seconds)
        fun play(from: Path, to: Path) = NativeAudioEngine.offline(rate).use { engine ->
            engine.update(EngineSettings(crossfadeMs = crossfadeSeconds * 1_000))
            engine.play(source(1, from))
            engine.setNext(source(2, to))
            engine.take(rate * seconds * 2) to engine.events()
        }

        val (fadingOut, events) = play(sound, silence)
        val (fadingIn) = play(silence, sound)
        val window = rate / 100
        val start = rate * (seconds - crossfadeSeconds)
        for (at in start - rate / 10..start + rate * crossfadeSeconds + rate / 10 step window / 2) {
            val power = level(fadingOut, at, window) to level(fadingIn, at, window)
            val sum = power.first * power.first + power.second * power.second
            assertWithMessage("${(at - start) * 1_000L / rate} ms into the crossfade").that(sum).isWithin(0.0005).of(0.125)
        }
        val end = rate * (seconds * 2 - crossfadeSeconds)
        assertThat(level(fadingIn, end - 1_000, 1_000)).isGreaterThan(0.3)
        assertThat(level(fadingIn, end, 1_000)).isEqualTo(0.0)
        assertThat(events.filterIsInstance<EngineEvent.Started>().map { it.token }).containsExactly(1L, 2L).inOrder()
    }

    @Test
    fun `a file without a length takes the one of the library and is not read to its end for it`() {
        // Starts silent and with a low bitrate, from which a guess is far too long.
        val bare = make("bare.mp3", "gt(t\\,2)*(2*random(0)-1)", 4, 44_100, "-c:a", "libmp3lame", "-q:a", "0", "-write_xing", "0")
        val second = make("sine.flac", "0.5*sin(2*PI*300*t)", 4)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.update(EngineSettings(crossfadeMs = 1_000))
            // The measured length would be some more.
            engine.play(EngineSource(1, bare.toString(), durationMs = 4_000))
            engine.setNext(source(2, second))
            engine.take((44_100 * 2.9).toInt())
            assertThat(engine.events()).contains(EngineEvent.Started(1, 4_000))
            engine.take((44_100 * 0.2).toInt())
            assertThat(engine.events()).contains(EngineEvent.Started(2, 4_000))
        }
    }

    @Test
    fun `the equalizer sounds like the one of the Android app, also while it changes`() {
        val noise = make("noise.flac", "0.9*(2*random(0)-1)*min(n\\,1)", 3, 48_000, "-c:a", "flac", "-sample_fmt", "s32")
        val input = TestAudio.decode(noise, 48_000)
        val stages = listOf(
            EqualizerPreset.ROCK.bandLevels to 0f,
            EqualizerPreset.BASS_BOOST.bandLevels to -4f,
            EqualizerPreset.VOCAL.bandLevels to 3f,
            List(10) { -15 } to 12f,
            List(10) { 0 } to 0f,
        )
        val stageFrames = 512 * 40
        val reference = EqualizerDsp()
        reference.update(AudioEffectsSettings(equalizerEnabled = true))
        reference.configure(48_000, 2)
        NativeAudioEngine.offline(48_000).use { engine ->
            engine.play(source(1, noise))
            var error = 0.0
            var total = 0.0
            stages.forEachIndexed { index, (bands, preampDb) ->
                reference.update(
                    AudioEffectsSettings(
                        equalizerEnabled = true,
                        bandLevelsDb = bands,
                        parametricEq = ParametricEq(enabled = true, preampDb = preampDb.toDouble()),
                    ),
                )
                // The first settings come before the first sample, where the engine does not glide.
                if (index == 0) reference.reset()
                engine.update(EngineSettings(equalizer = EqualizerSettings(true, preampDb, bands.map { it.toFloat() })))
                val played = engine.take(stageFrames)
                val expected = DoubleArray(stageFrames * 2) { input[index * stageFrames * 2 + it].toDouble() }
                for (block in 0 until stageFrames / 512) {
                    val samples = expected.copyOfRange(block * 1024, (block + 1) * 1024)
                    reference.process(samples, 512)
                    samples.copyInto(expected, block * 1024)
                }
                for (i in expected.indices) {
                    error = maxOf(error, abs(played[i] - expected[i]))
                    total = maxOf(total, abs(expected[i]))
                }
            }
            assertThat(20 * log10(error / total)).isLessThan(-120.0)
        }
    }

    @Test
    fun `samples that are no numbers are silent and harm nothing after them`() {
        val broken = FloatArray(44_100 * 2) { 0.25f }
        for ((index, value) in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE).withIndex()) {
            broken[20_000 + index * 101] = value
        }
        val first = folder.resolve("broken.wav").apply { writeBytes(floatWav(44_100, broken)) }
        val second = make("sine.flac", "0.5*sin(2*PI*300*t)", 2)
        for (rate in listOf(44_100, 48_000)) {
            NativeAudioEngine.offline(rate).use { engine ->
                engine.update(EngineSettings(equalizer = EqualizerSettings(true, 0f, List(10) { -3f })))
                engine.play(source(1, first))
                engine.setNext(source(2, second))
                val played = engine.take(rate * 2)
                assertWithMessage("$rate Hz").that(played.all { abs(it) <= 1f }).isTrue()
                engine.play(source(3, second))
                engine.take(rate)
                assertWithMessage("$rate Hz").that(level(engine.take(rate / 2), 0, rate / 2)).isWithin(0.03).of(0.5 / sqrt(2.0) * 0.67)
            }
        }
    }

    @Test
    fun `a ReplayGain that can not be one is left out`() {
        val sine = make("sine.flac", "0.5*sin(2*PI*300*t)", 1)
        fun play(gainDb: Float) = NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, sine, gainDb))
            engine.take(44_100)
        }

        val plain = play(0f)
        for (gainDb in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1e6f, -1e6f, 61f)) {
            assertWithMessage("$gainDb dB").that(play(gainDb).contentEquals(plain)).isTrue()
        }
        assertThat(level(play(-60f), 0, 44_100)).isWithin(1e-5).of(0.5 / sqrt(2.0) / 1_000)
    }

    @Test
    fun `a song at a rate that nobody can hear fails and the next one plays`() {
        val sine = make("sine.flac", "0.5*sin(2*PI*300*t)", 1)
        for (rate in listOf(1, 2_000_000_000)) {
            val odd = folder.resolve("odd.wav").apply { writeBytes(floatWav(rate, FloatArray(20_000) { 0.25f })) }
            NativeAudioEngine.offline(48_000).use { engine ->
                engine.play(source(1, odd))
                engine.take(4_096)
                assertWithMessage("$rate Hz").that(engine.events().filterIsInstance<EngineEvent.Failed>().map { it.token }).containsExactly(1L)
                engine.play(source(2, sine))
                engine.take(20_000)
                assertThat(level(engine.take(10_000), 0, 10_000)).isWithin(0.01).of(0.5 / sqrt(2.0))
            }
        }
    }

    /** One channel of [samples], which ffmpeg would not write as they are. */
    private fun floatWav(rate: Int, samples: FloatArray): ByteArray {
        val bytes = ByteBuffer.allocate(44 + samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + samples.size * 4).put("WAVEfmt ".toByteArray()).putInt(16)
        bytes.putShort(3).putShort(1).putInt(rate).putInt(rate * 4).putShort(4).putShort(32)
        bytes.put("data".toByteArray()).putInt(samples.size * 4)
        samples.forEach(bytes::putFloat)
        return bytes.array()
    }

    @Test
    fun `a seek lands on the very sample`() {
        // A sweep, so that every place sounds different.
        val signal = "0.5*sin(2*PI*(200+150*t)*t)"
        val files = listOf(
            make("sweep.flac", signal, 20),
            make("sweep.mp3", signal, 20, 44_100, "-c:a", "libmp3lame", "-q:a", "2"),
            make("cbr.mp3", signal, 20, 44_100, "-c:a", "libmp3lame", "-b:a", "128k"),
            make("bare.mp3", signal, 20, 44_100, "-c:a", "libmp3lame", "-q:a", "2", "-write_xing", "0"),
            make("sweep.m4a", signal, 20, 44_100, "-c:a", "aac", "-b:a", "192k"),
            make("sweep.ogg", signal, 20, 44_100, "-c:a", "vorbis", "-strict", "-2"),
        )
        for (file in files) {
            fun song(token: Long) = EngineSource(token, file.toString(), durationMs = 20_000)
            NativeAudioEngine.offline(44_100).use { engine ->
                engine.play(song(1))
                val whole = engine.take(44_100 * 20)
                for (ms in listOf(15_000L, 2_000L, 7_770L, 10L, 0L, 19_500L)) {
                    engine.play(song(2))
                    engine.take(4_096)
                    engine.seekTo(ms)
                    assertThat(engine.positionMs()).isEqualTo(ms)
                    val played = engine.take(8_192)
                    assertThat(engine.positionMs()).isEqualTo((ms * 44_100 / 1_000 + 8_192) * 1_000 / 44_100)
                    // Past the fade, the samples are those of the whole song at this place.
                    val target = (ms * 44_100 / 1_000).toInt()
                    val expected = whole.copyOfRange(target * 2, (target + 8_192) * 2)
                    assertWithMessage("$file at $ms ms").that(largestDifference(played, expected, 4_096, 12_000)).isLessThan(2e-3f)
                }
            }
        }
    }

    @Test
    fun `pausing fades, loses nothing and keeps the position`() {
        val sine = make("sine.flac", "0.5*sin(2*PI*300*t)", 5)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, sine))
            val before = engine.take(10_000)
            engine.pause()
            val fading = engine.take(20_000)
            val position = engine.positionMs()
            assertThat(position).isIn(226L..260L)
            assertThat(fading.drop(6_000).all { it == 0f }).isTrue()
            assertThat(roughness(before + fading)).isLessThan(0.002f)
            engine.take(44_100)
            assertThat(engine.positionMs()).isEqualTo(position)

            engine.resume()
            val after = engine.take(20_000)
            assertThat(roughness(after)).isLessThan(0.002f)
            val consumed = (before + fading).let { all -> all.size / 2 - all.toList().asReversed().indexOfFirst { it != 0f } / 2 }
            val whole = TestAudio.decode(sine, 44_100)
            // The song goes on right behind the last sample of the fade.
            val offsets = (consumed - 2..consumed + 2).map { start ->
                largestDifference(after.copyOfRange(4_000, 20_000), whole.copyOfRange(start * 2 + 4_000, start * 2 + 20_000))
            }
            assertThat(offsets.min()).isLessThan(1e-6f)
            assertThat(engine.events().filterIsInstance<EngineEvent.PlayingChanged>().map { it.isPlaying })
                .containsExactly(true, false, true).inOrder()
        }
    }

    @Test
    fun `starting another song in the middle of one does not click`() {
        val low = make("low.flac", "0.5*sin(2*PI*300*t+1)", 5)
        val high = make("high.flac", "0.5*sin(2*PI*350*t+2)", 5)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, low))
            val played = mutableListOf(engine.take(5_001))
            engine.play(source(2, high))
            played += engine.take(300)
            // Again while the last fade still runs.
            engine.play(source(3, low), startMs = 1_234)
            played += engine.take(300)
            engine.seekTo(3_000)
            played += engine.take(5_000)
            engine.stop()
            played += engine.take(5_000)
            assertThat(roughness(played.reduce(FloatArray::plus))).isLessThan(0.004f)
        }
    }

    @Test
    fun `a broken next song is reported and another one can take its place without a gap`() {
        val (whole, first, second) = cutSine("flac")
        val broken = folder.resolve("broken.flac").apply { writeText("nothing to hear") }
        val expected = TestAudio.decode(whole, 44_100)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, first))
            engine.setNext(source(2, broken))
            val start = engine.take(CUT - 20_000)
            assertThat(engine.events().filterIsInstance<EngineEvent.Failed>().map { it.token }).containsExactly(2L)
            engine.setNext(source(3, second))
            val end = engine.take(expected.size / 2 - CUT + 20_000)
            assertThat(start + end).isEqualTo(expected)

            engine.play(source(4, broken))
            engine.take(1_000)
            assertThat(engine.events().map { it::class }).containsAtLeast(EngineEvent.Failed::class, EngineEvent.PlayingChanged::class)
        }
    }

    @Test
    fun `volume follows a cubic curve without steps`() {
        val sine = make("sine.flac", "0.5*sin(2*PI*300*t)", 3)
        NativeAudioEngine.offline(44_100).use { engine ->
            engine.play(source(1, sine))
            engine.take(5_000)
            engine.update(EngineSettings(volume = 0.5f))
            val played = engine.take(30_000)
            assertThat(roughness(played)).isLessThan(0.002f)
            assertThat(level(played, 10_000, 14_700)).isWithin(1e-4).of(0.5 / sqrt(2.0) / 8)
        }
    }

    @Test
    fun `closing ends a waiting reader, and calls afterwards do nothing`() {
        val sine = make("sine.flac", "0.5*sin(2*PI*300*t)", 3)
        assertTimeoutPreemptively(Duration.ofSeconds(20)) {
            val engine = NativeAudioEngine()
            val events = mutableListOf<EngineEvent>()
            val reader = thread { while (true) events += engine.awaitEvent() ?: break }
            engine.play(source(1, sine))
            val deadline = System.nanoTime() + 5_000_000_000
            while (engine.positionMs() < 300 && System.nanoTime() < deadline) Thread.sleep(10)
            assertThat(engine.positionMs()).isAtLeast(300)
            engine.close()
            reader.join()
            engine.pause()
            engine.close()
            assertThat(engine.positionMs()).isEqualTo(0)
            assertThat(events).contains(EngineEvent.Started(1, 3_000))
        }
    }

    private companion object {
        /** In the middle of a wave, 2 s into the file. */
        const val CUT = 88_233
    }
}
