package com.pixel.player.desktop.library

import androidx.compose.ui.graphics.asSkiaBitmap
import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import java.util.concurrent.locks.LockSupport
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.listDirectoryEntries
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CoversTest {
    @TempDir
    lateinit var temp: Path

    private val probe = FakeProbe()
    private lateinit var index: LibraryIndex
    private lateinit var covers: CoversImpl

    private val red = 0xFFD02020.toInt()

    @BeforeEach
    fun open() {
        index = LibraryIndex(temp.resolve("data/library.db"))
        covers = openCovers()
    }

    @AfterEach
    fun close() = index.close()

    private fun openCovers(maxBytes: Long = 48L shl 20) = CoversImpl(index, probe, temp.resolve("covers"), maxBytes)

    private fun picture(size: Int = 600, draw: Canvas.() -> Unit): ByteArray = Surface.makeRasterN32Premul(size, size).run {
        canvas.draw()
        makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    /** One song per cover name, whose picture is in [FakeProbe.covers]. Returns their ids. */
    private suspend fun songs(vararg names: String): List<Long> {
        val music = temp.resolve("music")
        names.forEachIndexed { i, name -> music.song("$i.flac", "title" to "$i", "cover" to name) }
        index.addFolder(music.invariantSeparatorsPathString)
        LibraryScanner(index, probe, {}, {}).scan()
        return index.tracks("", TrackSort(), TrackFilter.All).map { it.id }
    }

    @Test
    fun `songs with one picture share it and read it once each`() = runBlocking<Unit> {
        probe.covers["red"] = picture { clear(red) }
        val (first, second) = songs("red", "red")
        assertThat(covers.cached(first, 80)).isNull()

        val loaded = List(8) { async { covers.load(if (it % 2 == 0) first else second, 80) } }.awaitAll()
        assertThat(loaded.toSet()).hasSize(1)
        assertThat(loaded[0]!!.width).isEqualTo(80)
        assertThat(covers.cached(second, 80)).isSameInstanceAs(loaded[0])
        assertThat(probe.coversRead).hasSize(2)

        // After a restart the copy on disk is enough.
        probe.coversRead.clear()
        assertThat(openCovers().load(first, 88)!!.width).isEqualTo(88)
        assertThat(probe.coversRead).isEmpty()
        assertThat(temp.resolve("covers").listDirectoryEntries()).hasSize(1)
    }

    @Test
    fun `reads every song once, however many ask for it at the same time`() = runBlocking<Unit> {
        val names = List(60) { "gray $it" }
        names.forEachIndexed { i, name -> probe.covers[name] = picture(100) { clear(Color.makeRGB(i, i, i)) } }
        for (id in songs(*names.toTypedArray())) {
            coroutineScope {
                // Spread over the time that the first one takes.
                repeat(200) {
                    launch { covers.load(id, 80) }
                    LockSupport.parkNanos(10_000)
                }
            }
        }
        assertThat(probe.coversRead).containsNoDuplicates()
    }

    @Test
    fun `follows a song that gets another picture`() = runBlocking<Unit> {
        probe.covers["red"] = picture { clear(red) }
        probe.covers["blue"] = picture { clear(Color.BLUE) }
        val id = songs("red").single()
        covers.load(id, 80)

        songs("blue, longer")
        probe.covers["blue, longer"] = probe.covers.getValue("blue")
        covers.forget(listOf(id))
        val color = covers.load(id, 80)!!.asSkiaBitmap().getColor(40, 40)
        assertThat(Color.getB(color)).isGreaterThan(200)
        covers.deleteUnused()
        assertThat(temp.resolve("covers").listDirectoryEntries()).hasSize(1)
    }

    @Test
    fun `a broken picture is no cover`() = runBlocking<Unit> {
        probe.covers["broken"] = picture { clear(red) }.copyOf(60)
        val id = songs("broken").single()
        assertThat(covers.load(id, 80)).isNull()
        assertThat(covers.seedColor(id)).isNull()
        assertThat(covers.isRoundCover(id)).isFalse()
    }

    @Test
    fun `keeps to the limit and frees what was given back`() = runBlocking<Unit> {
        val names = List(4) { "gray $it" }
        names.forEachIndexed { i, name -> probe.covers[name] = picture { clear(Color.makeRGB(i, i, i)) } }
        val ids = songs(*names.toTypedArray())
        val imageBytes = 80 * 80 * 4L
        covers = openCovers(maxBytes = imageBytes * 2)

        val givenBack = covers.load(ids[0], 80)!!
        val kept = covers.load(ids[1], 80)!!
        covers.release(givenBack)
        assertThat(givenBack.asSkiaBitmap().isClosed).isFalse()
        covers.load(ids[2], 80)
        covers.load(ids[3], 80)

        assertThat(covers.memoryBytes).isEqualTo(imageBytes * 2)
        assertThat(covers.cached(ids[0], 80)).isNull()
        assertThat(givenBack.asSkiaBitmap().isClosed).isTrue()
        assertThat(kept.asSkiaBitmap().isClosed).isFalse()
        covers.release(kept)
        assertThat(kept.asSkiaBitmap().isClosed).isTrue()
    }

    @Test
    fun `frees what was loaded for somebody who no longer waits`() = runBlocking<Unit> {
        probe.covers["red"] = picture { clear(red) }
        val id = songs("red").single()

        val load = launch { covers.load(id, 80) }
        yield()
        // It can't go on while this thread is busy, so its cover is loaded before it is cancelled.
        while (covers.memoryBytes == 0L) Thread.sleep(1)
        load.cancelAndJoin()

        val image = covers.cached(id, 80)!!
        covers.release(image)
        covers.clearMemory()
        assertThat(image.asSkiaBitmap().isClosed).isTrue()
    }

    @Test
    fun `a picture that takes too much memory is no cover`() {
        assertThat(CoverImages.decode(picture(6000) { clear(red) })).isNull()
    }

    @Test
    fun `a photo from a turned camera is scaled while it is decoded`() {
        val photo = Surface.makeRasterN32Premul(1600, 800).run {
            canvas.clear(Color.BLUE)
            canvas.drawRect(org.jetbrains.skia.Rect.makeWH(800f, 800f), Paint().apply { color = red })
            makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes
        }
        // Says that its left edge is the top of the picture.
        val exif = "ffe1002245786966" + "00004d4d002a00000008" + "0001" + "011200030000000100060000" + "00000000"
        val turned = photo.copyOfRange(0, 2) + exif.hexToByteArray() + photo.copyOfRange(2, photo.size)

        val decoded = CoverImages.decode(turned, minSide = 200)!!
        assertThat(decoded.width to decoded.height).isEqualTo(200 to 400)
        assertThat(Color.getR(decoded.getColor(100, 50))).isGreaterThan(150)
        assertThat(Color.getB(decoded.getColor(100, 350))).isGreaterThan(200)
    }

    @Test
    fun `scaling averages fine patterns away`() {
        val stripes = picture(1000) {
            clear(Color.BLACK)
            val white = Paint().apply { color = Color.WHITE; isAntiAlias = false }
            for (x in 0..<1000 step 2) drawRect(org.jetbrains.skia.Rect.makeXYWH(x.toFloat(), 0f, 1f, 1000f), white)
        }
        val scaled = CoverImages.scaled(stripes, 88)!!
        val levels = (4..83).map { Color.getR(scaled.getColor(it, 44)) }
        assertThat(levels.max() - levels.min()).isAtMost(6)
        assertThat(abs(levels.average() - 128)).isLessThan(4.0)
    }

    @Test
    fun `tells circles from other pictures and takes the color from inside`() {
        fun look(draw: Canvas.() -> Unit) = CoverImages.lookOf(CoverImages.decode(picture(draw = draw))!!)
        val fill = Paint().apply { color = red; isAntiAlias = true }

        val onBlue = look {
            clear(Color.BLUE)
            drawCircle(300f, 300f, 280f, fill)
        }
        assertThat(onBlue.isRound).isTrue()
        assertThat(Color.getR(onBlue.seedColor!!)).isGreaterThan(150)
        assertThat(look { drawCircle(300f, 300f, 300f, fill) }.isRound).isTrue()

        assertThat(look { clear(red) }.isRound).isFalse()
        assertThat(look { clear(Color.WHITE); drawCircle(300f, 300f, 100f, fill) }.isRound).isFalse()
        assertThat(look { clear(Color.WHITE); drawRect(org.jetbrains.skia.Rect.makeLTRB(60f, 60f, 540f, 540f), fill) }.isRound).isFalse()
        assertThat(look { clear(Color.makeRGB(90, 90, 92)) }.seedColor).isNull()
    }
}
