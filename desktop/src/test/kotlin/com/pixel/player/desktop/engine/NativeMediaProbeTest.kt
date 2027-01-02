package com.pixel.player.desktop.engine

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class NativeMediaProbeTest {
    @TempDir
    lateinit var folder: Path

    private fun make(name: String, vararg options: String): String {
        val file = folder.resolve(name)
        TestAudio.ffmpeg(
            "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2",
            "-metadata", "title=Şarkı 🎵 é", *options, file.toString(),
        )
        return file.toString()
    }

    @Test
    fun `every format tells its codec, duration and tags`() {
        val files = mapOf(
            "FLAC" to make("ş é 🎵.flac", "-ac", "2"),
            "ALAC" to make("alac.m4a", "-c:a", "alac"),
            "AAC" to make("aac.m4a", "-c:a", "aac", "-ac", "2"),
            "MP3" to make("a.mp3", "-c:a", "libmp3lame", "-b:a", "192k"),
            "Opus" to make("a.opus", "-c:a", "libopus"),
            "Vorbis" to make("a.ogg", "-c:a", "vorbis", "-strict", "-2", "-ac", "2"),
            "WAV" to make("a.wav"),
            "AIFF" to make("a.aiff", "-write_id3v2", "1"),
            "WavPack" to make("a.wv"),
        )
        for ((codec, path) in files) {
            val result = NativeMediaProbe.probe(path)
            assertWithMessage(codec).that(result?.format?.codec).isEqualTo(codec)
            assertWithMessage(codec).that(result!!.durationMs).isIn(1990L..2060L)
            assertWithMessage(codec).that(result.format.sampleRate).isEqualTo(48_000)
            assertWithMessage(codec).that(result.tags["title"]).isEqualTo("Şarkı 🎵 é")
            assertWithMessage(codec).that(result.hasCover).isFalse()
        }
    }

    @Test
    fun `cover comes out as it went in and its title stays away from the song`() {
        val cover = folder.resolve("cover.png")
        TestAudio.ffmpeg("-f", "lavfi", "-i", "color=red:size=16x16", "-frames:v", "1", cover.toString())
        val song = folder.resolve("song.flac")
        TestAudio.ffmpeg(
            "-f", "lavfi", "-i", "sine=duration=1", "-i", cover.toString(), "-map", "0", "-map", "1", "-c:v", "copy",
            "-disposition:v", "attached_pic", "-metadata", "title=Song", "-metadata:s:v", "title=cover",
            "-metadata:s:v", "comment=Cover (front)", song.toString(),
        )
        assertThat(NativeMediaProbe.probe(song.toString())!!.tags["title"]).isEqualTo("Song")
        assertThat(NativeMediaProbe.probe(song.toString())!!.hasCover).isTrue()
        assertThat(NativeMediaProbe.cover(song.toString())).isEqualTo(cover.toFile().readBytes())
    }

    @Test
    fun `a file without audio gives nothing`() {
        val text = folder.resolve("fake.mp3").apply { writeText("not music") }
        assertThat(NativeMediaProbe.probe(text.toString())).isNull()
        assertThat(NativeMediaProbe.cover(text.toString())).isNull()
        assertThat(NativeMediaProbe.probe(folder.resolve("missing.flac").toString())).isNull()
    }
}
