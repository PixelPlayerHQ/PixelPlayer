package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.net.Uri
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtColorAccuracy
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtPaletteStyle
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreference
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreferencesRepository
import com.lostf1sh.pixelplayeross.utils.AlbumArtUtils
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The palette style and accuracy load asynchronously and can change while artwork is being
 * processed, and songs can change faster than artwork is processed. These pin that neither the
 * current song nor the cached per-album schemes end up with a stale palette.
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
        every { preferences.playerThemePreferenceFlow } returns flowOf(ThemePreference.ALBUM_ART)
        every { preferences.globalNowPlayingThemeEnabledFlow } returns flowOf(false)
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

        holder.extractAndGenerateColorScheme(uri("art://a"), currentSongUriString = "art://a")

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
        holder.extractAndGenerateColorScheme(uri("art://c"), "art://c")

        style.value = AlbumArtPaletteStyle.VIBRANT

        coVerify {
            processor.getOrGenerateColorScheme("art://c", AlbumArtPaletteStyle.VIBRANT, AlbumArtColorAccuracy.DEFAULT, any())
        }
        assertSame(tonal, holder.currentAlbumArtColorSchemePair.value)
        assertEquals("art://c", holder.currentAlbumArtUri.value)
    }

    @Test
    fun `older artwork completing after the new song cannot replace its palette`() = runTest {
        val old = pair(0xFFFF0000.toInt())
        val current = pair(0xFF00FF00.toInt())
        val completeOld = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("art://old", any(), any(), any()) } coAnswers {
            completeOld.await()
            old
        }
        coEvery { processor.getOrGenerateColorScheme("art://current", any(), any(), any()) } returns current

        val oldRequest = launch { holder.extractAndGenerateColorScheme(uri("art://old"), "art://old") }
        runCurrent()
        holder.extractAndGenerateColorScheme(uri("art://current"), "art://current")
        completeOld.complete(Unit)
        oldRequest.join()

        assertSame(current, holder.currentAlbumArtColorSchemePair.value)
        assertEquals("art://current", holder.currentAlbumArtUri.value)
    }

    @Test
    fun `older artwork failing after the new song cannot clear its palette`() = runTest {
        val current = pair(0xFF00FF00.toInt())
        val failOld = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("art://old", any(), any(), any()) } coAnswers {
            failOld.await()
            error("unreadable artwork")
        }
        coEvery { processor.getOrGenerateColorScheme("art://current", any(), any(), any()) } returns current

        val oldRequest = launch { holder.extractAndGenerateColorScheme(uri("art://old"), "art://old") }
        runCurrent()
        holder.extractAndGenerateColorScheme(uri("art://current"), "art://current")
        failOld.complete(Unit)
        oldRequest.join()

        assertSame(current, holder.currentAlbumArtColorSchemePair.value)
        assertEquals("art://current", holder.currentAlbumArtUri.value)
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

    private fun uri(value: String): Uri {
        val uri = mockk<Uri>()
        every { uri.toString() } returns value
        return uri
    }
}
