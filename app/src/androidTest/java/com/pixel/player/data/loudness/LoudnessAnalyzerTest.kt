package com.pixel.player.data.loudness

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Decodes real files, because the platform decides how the samples of a WAV file arrive. */
@RunWith(AndroidJUnit4::class)
class LoudnessAnalyzerTest {

    private val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "loudness_test.wav")

    @After
    fun tearDown() {
        file.delete()
    }

    @Test
    fun sixteenBitWav_isMeasured() = runBlocking<Unit> {
        // BS.1770: a 997 Hz sine at full scale in both channels of a stereo file reads 0 LUFS.
        writeWav { frame -> 0.1 * sin(2 * PI * 997 * frame / SAMPLE_RATE) }

        val analysis = LoudnessAnalyzer().analyze(file.path)

        assertThat(analysis).isInstanceOf(LoudnessAnalysis.Measured::class.java)
        assertThat((analysis as LoudnessAnalysis.Measured).loudness.integratedLufs).isWithin(0.2).of(-20.0)
    }

    @Test
    fun silence_isNotWorthAnotherTry_andAnUnreadableFileIs() = runBlocking<Unit> {
        writeWav { 0.0 }
        assertThat(LoudnessAnalyzer().analyze(file.path)).isEqualTo(LoudnessAnalysis.Unmeasurable)

        file.writeText("not a sound file")
        assertThat(LoudnessAnalyzer().analyze(file.path)).isEqualTo(LoudnessAnalysis.Failed)
    }

    /** Three seconds of 16-bit stereo with the same [sample] in both channels. */
    private fun writeWav(sample: (frame: Int) -> Double) {
        val frames = SAMPLE_RATE * 3
        val dataBytes = frames * 4
        val wav = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        wav.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
        wav.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 4).putShort(4).putShort(16)
        wav.put("data".toByteArray()).putInt(dataBytes)
        for (frame in 0 until frames) {
            val value = (sample(frame) * Short.MAX_VALUE).roundToInt().toShort()
            wav.putShort(value).putShort(value)
        }
        file.writeBytes(wav.array())
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
