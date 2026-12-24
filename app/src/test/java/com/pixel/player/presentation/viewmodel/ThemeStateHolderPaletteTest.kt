package com.pixel.player.presentation.viewmodel

import android.content.ComponentCallbacks2
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.pixel.player.data.preferences.AlbumArtColorAccuracy
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.utils.AlbumArtUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Songs can change faster than covers are processed, and the palette style and accuracy load
 * asynchronously and can change meanwhile. These pin that the current song and the cached
 * per-album schemes always end up with the colors of the cover shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThemeStateHolderPaletteTest {
    private val processor = mockk<ColorSchemeProcessor>()
    private val preferences = mockk<ThemePreferencesRepository>()
    private val style = MutableStateFlow(AlbumArtPaletteStyle.TONAL_SPOT)
    private val accuracy = MutableStateFlow(AlbumArtColorAccuracy.DEFAULT)
    private val holderScope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
    private lateinit var holder: ThemeStateHolder

    @BeforeEach
    fun setUp() {
        mockkObject(AlbumArtUtils)
        every { AlbumArtUtils.artworkCacheVersion } returns MutableStateFlow(0L)
        every { preferences.albumArtPaletteStyleFlow } returns style
        every { preferences.albumArtColorAccuracyFlow } returns accuracy
        holder = ThemeStateHolder(processor, preferences)
        holder.initialize(holderScope)
    }

    @AfterEach
    fun tearDown() {
        holderScope.cancel()
        unmockkObject(AlbumArtUtils)
    }

    @Test
    fun `a jump to a new cover keeps the old colors until the new ones are ready`() = runTest {
        val old = pair(0xFFFF0000.toInt())
        val new = pair(0xFF00FF00.toInt())
        val completeNew = stubPending("art://new", new)
        stub("art://old", old)
        holder.showColorsOf("art://old")

        val jump = launch { holder.showColorsOf("art://new") }
        runCurrent()
        assertSame(old, holder.currentAlbumArtColorSchemePair.value)

        completeNew.complete(Unit)
        jump.join()
        assertSame(new, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `a cancelled repeat request for the same cover does not discard its colors`() = runTest {
        val old = pair(0xFFFF0000.toInt())
        val new = pair(0xFF00FF00.toInt())
        val completeNew = stubPending("art://new", new)
        stub("art://old", old)
        holder.showColorsOf("art://old")

        val request = launch { holder.showColorsOf("art://new") }
        runCurrent()
        val repeat = launch { holder.showColorsOf("art://new") }
        runCurrent()
        repeat.cancelAndJoin()
        completeNew.complete(Unit)
        request.join()

        assertSame(new, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `a song without a cover drops the colors of the song before it`() = runTest {
        val completePending = stubPending("art://pending", pair(0xFF0000FF.toInt()))
        stub("art://old", pair(0xFFFF0000.toInt()))
        holder.showColorsOf("art://old")
        val pending = launch { holder.showColorsOf("art://pending") }
        runCurrent()

        holder.showColorsOf(null)
        assertNull(holder.currentAlbumArtColorSchemePair.value)

        completePending.complete(Unit)
        pending.join()
        assertNull(holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `a cover that cannot be loaded drops the colors of the song before it`() = runTest {
        stub("art://old", pair(0xFFFF0000.toInt()))
        stub("art://broken", null)
        holder.showColorsOf("art://old")

        holder.showColorsOf("art://broken")

        assertNull(holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `an edited cover updates the player and the cards that show it`() = runTest {
        val old = pair(0xFFFF0000.toInt())
        val edited = pair(0xFF00FF00.toInt())
        stub("art://a", old)
        coEvery { processor.invalidateScheme("art://a") } returns Unit
        holder.showColorsOf("art://a")
        holder.loadAlbumColorScheme("art://a")
        val card = holder.getAlbumColorSchemeFlow("art://a", eager = false)
        assertSame(old, card.value)
        stub("art://a", edited)

        holder.forceRegenerateColorScheme("art://a")

        assertSame(edited, holder.currentAlbumArtColorSchemePair.value)
        assertSame(edited, card.value)
    }

    @Test
    fun `regenerating the colors of a cover that cannot be read keeps the old ones`() = runTest {
        val old = pair(0xFFFF0000.toInt())
        stub("art://a", old)
        holder.showColorsOf("art://a")
        holder.loadAlbumColorScheme("art://a")
        stub("art://a", null)

        assertNull(holder.regenerateColorScheme("art://a"))

        assertSame(old, holder.currentAlbumArtColorSchemePair.value)
        assertSame(old, holder.getAlbumColorSchemeFlow("art://a", eager = false).value)
        coVerify(exactly = 0) { processor.invalidateScheme(any()) }
    }

    @Test
    fun `editing the cover of another song leaves the player alone`() = runTest {
        val playing = pair(0xFFFF0000.toInt())
        stub("art://playing", playing)
        stub("art://other", pair(0xFF00FF00.toInt()))
        coEvery { processor.invalidateScheme("art://other") } returns Unit
        holder.showColorsOf("art://playing")

        holder.forceRegenerateColorScheme("art://other")

        assertSame(playing, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `album cards wait for each other but not the playing song`() = runTest {
        val playing = pair(0xFFFF0000.toInt())
        stub("art://playing", playing)
        val cards = (1..3).map { "art://card$it" }
        cards.forEach { stubPending(it, pair(0xFF00FF00.toInt())) }

        val jobs = cards.map { uri -> launch { holder.loadAlbumColorScheme(uri) } }
        runCurrent()
        holder.showColorsOf("art://playing")

        assertSame(playing, holder.currentAlbumArtColorSchemePair.value)
        coVerify(exactly = 0) { processor.getOrGenerateColorScheme(cards.last(), any(), any(), any()) }

        // A card that leaves the screen makes room for the next one.
        jobs.first().cancelAndJoin()
        runCurrent()
        coVerify(exactly = 1) { processor.getOrGenerateColorScheme(cards.last(), any(), any(), any()) }
        jobs.forEach { it.cancelAndJoin() }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `album colors requested before a memory warning still arrive`() = runTest {
        val scheme = pair(0xFF00FF00.toInt())
        val complete = stubPending("art://album", scheme)
        every { processor.clearMemoryCache() } returns Unit
        val album = holder.getAlbumColorSchemeFlow("art://album")

        holder.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        complete.complete(Unit)

        assertEquals(scheme, awaitValue(album) { it != null })
    }

    @Test
    fun `an album requested from a scope that is already gone can be requested again`() = runTest {
        val scheme = pair(0xFF00FF00.toInt())
        stub("art://album", scheme)
        val gone = childScope()
        holder.initialize(gone)
        gone.coroutineContext.job.cancelAndJoin()
        val album = holder.getAlbumColorSchemeFlow("art://album")

        holder.initialize(childScope())

        assertEquals(scheme, awaitValue(album) { it != null })
    }

    @Test
    fun `artwork finished under the default style is regenerated when the stored style lands mid-way`() = runTest {
        val tonal = pair(0xFF0000FF.toInt())
        val vibrant = pair(0xFF00FF00.toInt())
        coEvery {
            processor.getOrGenerateColorScheme("art://a", AlbumArtPaletteStyle.TONAL_SPOT, AlbumArtColorAccuracy.DEFAULT, any())
        } coAnswers {
            // The preference read finishes while the first artwork of the launch is processing.
            style.value = AlbumArtPaletteStyle.VIBRANT
            tonal
        }
        coEvery {
            processor.getOrGenerateColorScheme("art://a", AlbumArtPaletteStyle.VIBRANT, AlbumArtColorAccuracy.DEFAULT, any())
        } returns vibrant

        holder.showColorsOf("art://a")

        assertSame(vibrant, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `changing the style restyles album schemes that were generated under the old one`() = runTest {
        val tonal = pair(0xFF0000FF.toInt())
        val vibrant = pair(0xFF00FF00.toInt())
        coEvery {
            processor.getOrGenerateColorScheme("art://b", AlbumArtPaletteStyle.TONAL_SPOT, AlbumArtColorAccuracy.DEFAULT, any())
        } returns tonal
        coEvery {
            processor.getOrGenerateColorScheme("art://b", AlbumArtPaletteStyle.VIBRANT, AlbumArtColorAccuracy.DEFAULT, any())
        } returns vibrant

        val album = holder.getAlbumColorSchemeFlow("art://b")
        assertEquals(tonal, awaitValue(album) { it != null })

        style.value = AlbumArtPaletteStyle.VIBRANT

        assertEquals(vibrant, awaitValue(album) { it == vibrant })
    }

    @Test
    fun `a style change whose regeneration fails keeps the current palette`() = runTest {
        val tonal = pair(0xFF0000FF.toInt())
        coEvery {
            processor.getOrGenerateColorScheme("art://c", AlbumArtPaletteStyle.TONAL_SPOT, AlbumArtColorAccuracy.DEFAULT, any())
        } returns tonal
        coEvery {
            processor.getOrGenerateColorScheme("art://c", AlbumArtPaletteStyle.VIBRANT, AlbumArtColorAccuracy.DEFAULT, any())
        } returns null
        holder.showColorsOf("art://c")

        style.value = AlbumArtPaletteStyle.VIBRANT

        coVerify {
            processor.getOrGenerateColorScheme("art://c", AlbumArtPaletteStyle.VIBRANT, AlbumArtColorAccuracy.DEFAULT, any())
        }
        assertSame(tonal, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `older artwork completing after the new song cannot replace its palette`() = runTest {
        val current = pair(0xFF00FF00.toInt())
        val completeOld = stubPending("art://old", pair(0xFFFF0000.toInt()))
        stub("art://current", current)

        val oldRequest = launch { holder.showColorsOf("art://old") }
        runCurrent()
        holder.showColorsOf("art://current")
        completeOld.complete(Unit)
        oldRequest.join()

        assertSame(current, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `older artwork failing after the new song cannot clear its palette`() = runTest {
        val current = pair(0xFF00FF00.toInt())
        val failOld = stubPending("art://old", null)
        stub("art://current", current)

        val oldRequest = launch { holder.showColorsOf("art://old") }
        runCurrent()
        holder.showColorsOf("art://current")
        failOld.complete(Unit)
        oldRequest.join()

        assertSame(current, holder.currentAlbumArtColorSchemePair.value)
    }

    @Test
    fun `album palettes cancelled with their scope are requested again by the next scope`() = runTest {
        val scheme = pair(0xFF00FF00.toInt())
        val release = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("art://d", any(), any(), any()) } coAnswers {
            release.await()
            scheme
        }
        val recreated = childScope()
        holder.initialize(recreated)
        val album = holder.getAlbumColorSchemeFlow("art://d")
        recreated.coroutineContext.job.cancelAndJoin()

        holder.initialize(childScope())
        release.complete(Unit)

        assertEquals(scheme, awaitValue(album) { it != null })
    }

    @Test
    fun `lazy and failed album schemes are not stampeded on scope recreation`() = runTest {
        coEvery { processor.getOrGenerateColorScheme("art://missing", any(), any(), any()) } returns null
        coEvery { processor.getOrGenerateColorScheme("art://lazy", any(), any(), any()) } returns pair(0xFF123456.toInt())

        holder.getAlbumColorSchemeFlow("art://lazy", eager = false)
        holder.getAlbumColorSchemeFlow("art://missing", eager = true)
        // Wait for the initial eager attempt on art://missing to finish with null.
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (true) {
                    runCatching {
                        coVerify(exactly = 1) {
                            processor.getOrGenerateColorScheme("art://missing", any(), any(), any())
                        }
                    }.onSuccess { break }
                    kotlinx.coroutines.delay(10)
                }
            }
        }

        holder.initialize(childScope())
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(50) }

        coVerify(exactly = 0) { processor.getOrGenerateColorScheme("art://lazy", any(), any(), any()) }
        coVerify(exactly = 1) { processor.getOrGenerateColorScheme("art://missing", any(), any(), any()) }
    }

    private fun TestScope.childScope(): CoroutineScope =
        CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))

    /** The holder generates on [Dispatchers.IO], so wait in real time rather than virtual. */
    private suspend fun awaitValue(
        flow: StateFlow<ColorSchemePair?>,
        until: (ColorSchemePair?) -> Boolean
    ): ColorSchemePair? = withContext(Dispatchers.Default) {
        withTimeout(5_000) { flow.first(until) }
    }

    private fun pair(primary: Int) = ColorSchemePair(
        light = lightColorScheme(primary = Color(primary)),
        dark = darkColorScheme(primary = Color(primary))
    )

    private fun stub(uri: String, result: ColorSchemePair?) {
        coEvery { processor.getOrGenerateColorScheme(uri, any(), any(), any()) } returns result
    }

    /** Like [stub], but the result comes only after the returned gate is completed. */
    private fun stubPending(uri: String, result: ColorSchemePair?): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme(uri, any(), any(), any()) } coAnswers {
            gate.await()
            result
        }
        return gate
    }
}
