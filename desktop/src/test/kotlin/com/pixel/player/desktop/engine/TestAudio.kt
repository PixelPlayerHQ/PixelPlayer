package com.pixel.player.desktop.engine

import java.nio.file.Path

/** Makes the test files with the installed ffmpeg. */
internal object TestAudio {
    fun ffmpeg(vararg arguments: String) {
        val process = ProcessBuilder(listOf("ffmpeg", "-v", "error", "-y") + arguments)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "ffmpeg ${arguments.joinToString(" ")}: $output" }
    }

    /** Raw samples of [file] as the installed ffmpeg decodes them, as stereo floats at [rate]. */
    fun decode(file: Path, rate: Int): FloatArray {
        val process = ProcessBuilder(
            "ffmpeg", "-v", "error", "-i", file.toString(), "-map", "0:a", "-f", "f32le", "-ac", "2", "-ar", "$rate", "-",
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = process.inputStream.readBytes()
        check(process.waitFor() == 0)
        val samples = FloatArray(bytes.size / 4)
        java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(samples)
        return samples
    }
}
