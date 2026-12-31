package com.pixel.player.data.service.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MusicSilenceSkippingTest {

    @Test
    fun `short gaps between beats are played unchanged`() {
        val song = List(5) { sound(200) + silence(300) }.flatten() + sound(200)
        assertThat(play(song)).isEqualTo(song)
    }

    @Test
    fun `a quiet passage is played unchanged`() {
        val song = sound(200) + sound(3_000, level = 300) + sound(200)
        assertThat(play(song)).isEqualTo(song)
    }

    @Test
    fun `a pause just under a second is played unchanged`() {
        val song = sound(200) + silence(990) + sound(200)
        assertThat(play(song)).isEqualTo(song)
    }

    @Test
    fun `long silence in the middle is cut to a second and the sound around it is kept`() {
        val played = play(sound(200) + silence(5_000) + sound(200))
        assertThat(played.size).isWithin(ms(10)).of(ms(1_400))
        assertThat(played.count { it == LOUD }).isEqualTo(ms(400))
    }

    @Test
    fun `long silence at the start and the end is cut`() {
        val played = play(silence(5_000) + sound(200) + silence(5_000))
        assertThat(played.size).isAtMost(ms(2_210))
        assertThat(played.count { it == LOUD }).isEqualTo(ms(200))
    }

    /** Runs stereo [frames] through the processor in decoder-sized chunks, and returns the left channel. */
    private fun play(frames: List<Short>): List<Short> {
        val processor = musicSilenceSkippingProcessor().apply {
            setEnabled(true)
            configure(AudioFormat(SAMPLE_RATE, 2, C.ENCODING_PCM_16BIT))
            flush(StreamMetadata.DEFAULT)
        }
        val played = ArrayList<Short>(frames.size)
        fun drain() {
            val output = processor.output.order(ByteOrder.nativeOrder())
            while (output.hasRemaining()) {
                played += output.short
                output.short
            }
        }
        frames.chunked(1_024).forEach { chunk ->
            val input = ByteBuffer.allocateDirect(chunk.size * 4).order(ByteOrder.nativeOrder())
            chunk.forEach { input.putShort(it).putShort(it) }
            input.flip()
            while (input.hasRemaining()) {
                processor.queueInput(input)
                drain()
            }
        }
        processor.queueEndOfStream()
        while (!processor.isEnded) drain()
        return played
    }

    private fun sound(durationMs: Int, level: Short = LOUD) = List(ms(durationMs)) { level }

    private fun silence(durationMs: Int) = sound(durationMs, level = 0)

    private fun ms(durationMs: Int) = SAMPLE_RATE * durationMs / 1_000

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val LOUD: Short = 10_000
    }
}
