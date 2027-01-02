package com.pixel.player.desktop.library

import androidx.compose.ui.graphics.asSkiaBitmap
import com.pixel.player.desktop.engine.NativeMediaProbe
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeBytes
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import kotlin.time.toKotlinDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * Measures the library with real music, which it only reads. The index and covers go to a temporary
 * folder that is deleted at the end.
 *
 *     ./gradlew libraryTool -Pmusic=/path/to/music [-Psamples=/folder/for/scaled/covers]
 */
@OptIn(ExperimentalPathApi::class)
fun main(args: Array<String>) {
    val music = Path.of(args[0]).toRealPath()
    val temp = Files.createTempDirectory("library-tool")
    try {
        runBlocking(Dispatchers.Default) { measure(music, temp, args.getOrNull(1)?.let(Path::of)) }
    } finally {
        temp.deleteRecursively()
    }
}

private suspend fun measure(music: Path, temp: Path, samples: Path?) {
    val index = LibraryIndex(temp.resolve("library.db"))
    index.addFolder(music.toString())
    val scanner = LibraryScanner(index, NativeMediaProbe, onProgress = {}, onChange = {})
    report("footprint at the start", footprint())
    report("full scan", measureTime { scanner.scan() })
    report("second scan", measureTime { scanner.scan() })
    repeat(5) { scanner.scan() }
    report("second scan, warmed up", measureTime { scanner.scan() })

    val tracks = index.tracks("", TrackSort(), TrackFilter.All)
    println("songs: ${tracks.size}, albums: ${index.albums("").size}, artists: ${index.artists("").size}")
    println("index: ${temp.listDirectoryEntries("library.db*").sumOf { it.fileSize() } / 1024} KB")
    repeat(200) { index.tracks("lov", TrackSort(), TrackFilter.All) }
    for (query in listOf("", "lov", "the", "isi")) {
        val times = List(50) { measureTimedValue { index.tracks(query, TrackSort(), TrackFilter.All) } }
        report("search \"$query\", ${times[0].value.size} songs", times.map { it.duration }.sorted()[25])
    }

    report("footprint after the scans", footprint())
    val directory = temp.resolve("covers")
    fun openCovers() = CoversImpl(index, NativeMediaProbe, directory)
    suspend fun CoversImpl.loadAll(ids: List<Long>, size: Int) = coroutineScope {
        ids.map { async { load(it, size)?.let(::release) } }.awaitAll()
    }

    val hundred = tracks.filter { it.hasCover }.distinctBy { it.albumId }.shuffled(java.util.Random(1)).take(100).map { it.id }
    val all = tracks.filter { it.hasCover }.map { it.id }
    suspend fun timed(what: String, ids: List<Long>, size: Int) {
        val covers = openCovers()
        report(what, measureTime { covers.loadAll(ids, size) })
        if (size == 80) report("$what, again", measureTime { ids.forEach { covers.cached(it, size)?.let(covers::release) } })
        covers.clearMemory()
    }
    timed("100 covers at 80 px, cold", hundred, 80)
    timed("100 covers at 80 px, from disk", hundred, 80)
    timed("100 covers at 410 px, cold", hundred, 410)
    timed("100 covers at 410 px, from disk", hundred, 410)
    timed("10 covers at 1400 px", hundred.take(10), 1400)

    val covers = openCovers()
    report("footprint before the covers", footprint())
    report("all ${all.size} covers at 80 px", measureTime { covers.loadAll(all, 80) })
    println("in the cache: ${covers.memoryBytes / 1024} KB, on disk: ${directory.listDirectoryEntries().sumOf { it.fileSize() } / 1024} KB")
    report("footprint with them", footprint())
    covers.loadAll(all, 410)
    println("in the cache after all at 410 px: ${covers.memoryBytes / 1024} KB")
    report("footprint with a full cache", footprint())
    covers.clearMemory()
    report("footprint after closing", footprint())

    val round = tracks.distinctBy { it.albumId }.filter { it.hasCover && covers.isRoundCover(it.id) }
    println("round: ${round.map { "${it.artist} - ${it.album}" }}")
    report("a seed color, known", measureTime { covers.seedColor(hundred[0]) })
    val noColor = tracks.distinctBy { it.albumId }.filter { it.hasCover && covers.seedColor(it.id) == null }
    println("grey: ${noColor.map { "${it.artist} - ${it.album}" }}")
    if (samples != null) writeSamples(samples, covers, hundred.take(10) + round.map { it.id })
    index.close()
    measureWatching(temp)
}

/** An open library with nothing to do, and how soon it shows a new song. */
private suspend fun measureWatching(temp: Path) {
    val song = temp.resolve("music").createDirectories().resolve("song.wav")
    LibraryImpl(temp.resolve("watching"), NativeMediaProbe).use { library ->
        library.addFolder(song.parent.toString())
        library.state.first { it.folders.isNotEmpty() && it.isReady }
        delay(3.seconds)
        val before = cpuTime()
        delay(10.seconds)
        report("CPU time in 10 s of watching", cpuTime() - before)
        song.writeBytes(SILENCE)
        report("a new song shows after", measureTime { library.state.first { it.trackCount == 1 } })
    }
}

private fun cpuTime(): Duration = ProcessHandle.current().info().totalCpuDuration().get().toKotlinDuration()

/** A WAV file with a tenth of a second of silence. */
private val SILENCE: ByteArray = ByteBuffer.allocate(44 + 8820).order(ByteOrder.LITTLE_ENDIAN).apply {
    put("RIFF".toByteArray()).putInt(36 + 8820).put("WAVEfmt ".toByteArray()).putInt(16)
    putShort(1).putShort(1).putInt(44_100).putInt(88_200).putShort(2).putShort(16)
    put("data".toByteArray()).putInt(8820)
}.array()

private suspend fun writeSamples(folder: Path, covers: CoversImpl, ids: List<Long>) {
    folder.createDirectories()
    ids.forEachIndexed { i, id ->
        for (size in listOf(80, 410, 1400)) {
            val cover = covers.load(id, size) ?: continue
            val png = Image.makeFromBitmap(cover.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!
            folder.resolve("$i-$size-${covers.seedColor(id)?.toHexString()}.png").writeBytes(png.bytes)
        }
    }
}

private fun report(what: String, time: Duration) = println("$what: $time")

private fun report(what: String, footprint: String) = println("$what: $footprint")

/** The number Activity Monitor shows and its native heap, after the garbage collector had its turn. */
private suspend fun footprint(): String {
    repeat(2) {
        System.gc()
        delay(1.seconds)
    }
    val process = ProcessBuilder("/usr/bin/vmmap", "-summary", "${ProcessHandle.current().pid()}").start()
    val lines = process.inputStream.bufferedReader().readLines()
    val total = lines.first { it.startsWith("Physical footprint:") }.substringAfter(':').trim()
    val heap = lines.first { it.startsWith("TOTAL") && it.contains('%') }.split(Regex(" +"))
    return "$total, malloc uses ${heap[6]} and keeps ${heap[7]} free"
}
