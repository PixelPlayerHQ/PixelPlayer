package com.pixel.player.data.loudness

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LoudnessStoreTest {

    @TempDir
    lateinit var dir: File

    private fun entry(id: String, albumId: Long, lufs: Double, blocks: Int = 100) = LoudnessEntry(
        songId = id,
        path = "/music/$id.flac",
        sizeBytes = 1_000L + id.hashCode(),
        lastModified = 42L,
        albumId = albumId,
        integratedLufs = lufs,
        gatedBlocks = blocks,
    )

    @Test
    fun `measurements survive a save and reload`() {
        val file = File(dir, "loudness/cache.json")
        val store = LoudnessStore(file)
        store.load()
        store.put(entry("1", albumId = 7, lufs = -12.0))
        store.put(entry("2", albumId = 7, lufs = -16.0))
        store.markSkipped(SkippedSong("3", sizeBytes = 5, lastModified = 6))
        store.replaceAlbumLoudness(mapOf(7L to -13.5))
        store.save()

        val reloaded = LoudnessStore(file)
        reloaded.load()

        assertThat(reloaded.measuredCount.value).isEqualTo(2)
        assertThat(reloaded.entryForSong("1")).isEqualTo(entry("1", albumId = 7, lufs = -12.0))
        assertThat(reloaded.skippedSong("3")).isEqualTo(SkippedSong("3", 5, 6))
        val gain = reloaded.gainFor("/music/2.flac")!!
        assertThat(gain.trackGainDb).isWithin(1e-6f).of(-2f)
        assertThat(gain.albumGainDb!!).isWithin(1e-6f).of(-4.5f)
        assertThat(reloaded.gainFor("/music/unknown.flac")).isNull()
    }

    @Test
    fun `the first cache version keeps its measurements and forgets what it skipped`() {
        // Version 1 could not measure 16-bit FLAC and WAV files, and did not write its version.
        val file = File(dir, "cache.json").apply {
            writeText(
                """{"tracks":[{"songId":"1","path":"/music/1.mp3","sizeBytes":5,"lastModified":6,"albumId":7,""" +
                    """"integratedLufs":-12.0,"gatedBlocks":9}],"skipped":[{"songId":"2","sizeBytes":5,"lastModified":6}]}"""
            )
        }
        val store = LoudnessStore(file)
        store.load()

        assertThat(store.entryForSong("1")).isNotNull()
        assertThat(store.skippedSong("2")).isNull()

        store.markSkipped(SkippedSong("2", sizeBytes = 5, lastModified = 6))
        store.save()
        val reloaded = LoudnessStore(file)
        reloaded.load()
        assertThat(reloaded.skippedSong("2")).isNotNull()
    }

    @Test
    fun `an unreadable cache starts empty instead of failing`() {
        val file = File(dir, "cache.json").apply { writeText("{not json") }
        val store = LoudnessStore(file)
        store.load()
        assertThat(store.measuredCount.value).isEqualTo(0)
    }

    @Test
    fun `songs that left the library are dropped`() {
        val store = LoudnessStore(File(dir, "cache.json"))
        store.load()
        store.put(entry("1", albumId = 1, lufs = -10.0))
        store.put(entry("2", albumId = 1, lufs = -10.0))
        store.updateSongs(mapOf("2" to 1L))
        assertThat(store.entryForSong("1")).isNull()
        assertThat(store.gainFor("/music/1.flac")).isNull()
        assertThat(store.measuredCount.value).isEqualTo(1)
    }

    @Test
    fun `songs keep their album gain when their album gets another id`() {
        val store = LoudnessStore(File(dir, "cache.json"))
        store.load()
        store.put(entry("1", albumId = 1, lufs = -10.0))
        store.updateSongs(mapOf("1" to 9L))
        store.replaceAlbumLoudness(computeAlbumLoudness(listOf(song("1", 9)), store::entryForSong))
        assertThat(store.gainFor("/music/1.flac")?.albumGainDb).isNotNull()
    }

    @Test
    fun `album loudness needs every song of the album measured`() {
        val complete = listOf(song("1", 1), song("2", 1))
        val incomplete = listOf(song("3", 2), song("4", 2))
        val entries = mapOf(
            "1" to entry("1", 1, -10.0),
            "2" to entry("2", 1, -10.0),
            "3" to entry("3", 2, -10.0),
        )
        val albums = computeAlbumLoudness(complete + incomplete) { entries[it] }
        assertThat(albums.keys).containsExactly(1L)
        assertThat(albums[1L]!!).isWithin(1e-9).of(-10.0)
    }

    @Test
    fun `tracks of one album image keep their own gain`() {
        val image = "/music/album.flac"
        fun track(id: String, startMs: Long, lufs: Double) =
            entry(id, albumId = 1, lufs = lufs).copy(path = image, windowStartMs = startMs, windowEndMs = startMs + 1_000)
        val file = File(dir, "cache.json")
        LoudnessStore(file).apply {
            load()
            put(track("a", startMs = 0, lufs = -10.0))
            put(track("b", startMs = 1_000, lufs = -20.0))
            markSkipped(SkippedSong("c", sizeBytes = 5, lastModified = 6))
            save()
        }

        val store = LoudnessStore(file).apply { load() }

        assertThat(store.gainFor(image, cueSongId = "a")!!.trackGainDb).isWithin(1e-6f).of(-8f)
        assertThat(store.gainFor(image, cueSongId = "b")!!.trackGainDb).isWithin(1e-6f).of(2f)
        assertThat(store.gainFor(image, cueSongId = "c")).isNull()
        // The image itself, opened from a file manager, was never measured as a whole.
        assertThat(store.gainFor(image)).isNull()
    }

    @Test
    fun `a track is measured again when its sheet gives it another part of the image`() {
        val track = song("a", 1).copy(path = "/music/album.flac", cueStartMs = 0, cueEndMs = 1_000)
        val measured = entry("a", albumId = 1, lufs = -10.0)
            .copy(path = "/music/album.flac", windowStartMs = 0, windowEndMs = 1_000)

        assertThat(measured.isOf(track)).isTrue()
        assertThat(measured.isOf(track.copy(cueEndMs = 2_000))).isFalse()
        assertThat(measured.isOf(track.copy(cueStartMs = null, cueEndMs = null))).isFalse()
    }

    @Test
    fun `an album image is decoded once for all its tracks`() {
        val image = "/music/album.flac"
        val tracks = List(3) { song("t$it", 1).copy(path = image, cueStartMs = it * 1_000L, cueEndMs = it * 1_000L + 1_000) }
        val songs = listOf(song("x", 2), tracks[0], song("y", 2), tracks[1], tracks[2])

        assertThat(groupByDecodedFile(songs).map { group -> group.map { it.id } })
            .containsExactly(listOf("x"), listOf("t0", "t1", "t2"), listOf("y")).inOrder()
    }

    @Test
    fun `concurrent saves serialize cleanly without corrupting the cache file`() {
        val file = File(dir, "concurrent_cache.json")
        val store = LoudnessStore(file)
        store.load()

        val threads = (1..6).map { worker ->
            Thread {
                repeat(15) { i ->
                    store.put(entry("$worker-$i", albumId = worker.toLong(), lufs = -14.0))
                    store.save()
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }

        val reloaded = LoudnessStore(file)
        reloaded.load()
        assertThat(reloaded.entries()).hasSize(90)
        assertThat(dir.listFiles()?.none { it.name.endsWith(".tmp") }).isTrue()
    }

    @Test
    fun `LoudnessAnalyzer accepts only 16-bit and float PCM encodings`() {
        assertThat(LoudnessAnalyzer.isSupportedPcmEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)).isTrue()
        assertThat(LoudnessAnalyzer.isSupportedPcmEncoding(android.media.AudioFormat.ENCODING_PCM_FLOAT)).isTrue()
        assertThat(LoudnessAnalyzer.isSupportedPcmEncoding(android.media.AudioFormat.ENCODING_PCM_8BIT)).isFalse()
        assertThat(LoudnessAnalyzer.isSupportedPcmEncoding(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)).isFalse()
        assertThat(LoudnessAnalyzer.isSupportedPcmEncoding(android.media.AudioFormat.ENCODING_PCM_32BIT)).isFalse()
    }

    private fun song(id: String, albumId: Long) = Song(
        id = id,
        title = id,
        artist = "Artist",
        artistId = 1,
        album = "Album",
        albumId = albumId,
        path = "/music/$id.flac",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 1_000,
        mimeType = "audio/flac",
        bitrate = null,
        sampleRate = null,
    )

    @Test
    fun `a skipped track is tried again when its sheet gives it another part of the image`() {
        val track = song("a", 1).copy(path = "/music/album.flac", cueStartMs = 0, cueEndMs = 1_000)
        val file = File(dir, "cache.json")
        LoudnessStore(file).apply {
            load()
            markSkipped(skipOf(track, sizeBytes = 5, lastModified = 6))
            save()
        }

        val skipped = LoudnessStore(file).apply { load() }.skippedSong("a")!!

        assertThat(skipped.isOf(track)).isTrue()
        assertThat(skipped.isOf(track.copy(cueEndMs = 2_000))).isFalse()
    }
}
