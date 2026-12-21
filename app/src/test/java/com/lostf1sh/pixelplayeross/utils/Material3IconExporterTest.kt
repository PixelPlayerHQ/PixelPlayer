package com.lostf1sh.pixelplayeross.utils

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.Color
import com.lostf1sh.pixelplayeross.ui.theme.DarkColorScheme
import com.lostf1sh.pixelplayeross.ui.theme.LightColorScheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class Material3IconExporterTest {

    @Test
    fun `calculateGlyphBounds centers default 1024px icon symmetrically`() {
        val bounds = calculateGlyphBounds(DEFAULT_ICON_EXPORT_SIZE_PX, DEFAULT_ICON_INSET_FRACTION)

        assertEquals(195, bounds.left)
        assertEquals(195, bounds.top)
        assertEquals(829, bounds.right)
        assertEquals(829, bounds.bottom)
        assertEquals(bounds.width, bounds.height)
        assertEquals(DEFAULT_ICON_EXPORT_SIZE_PX - bounds.right, bounds.left)
    }

    @Test
    fun `calculateGlyphBounds clamps extreme insets safely`() {
        val zeroInset = calculateGlyphBounds(512, -0.5f)
        assertEquals(GlyphBounds(0, 0, 512, 512), zeroInset)

        val largeInset = calculateGlyphBounds(512, 0.9f)
        assertTrue(largeInset.width > 0)
        assertTrue(largeInset.height > 0)
        assertEquals(largeInset.left, 512 - largeInset.right)
    }

    @Test
    fun `calculateGlyphBounds rejects non-positive sizes`() {
        assertThrows(IllegalArgumentException::class.java) {
            calculateGlyphBounds(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            calculateGlyphBounds(-128)
        }
    }

    @Test
    fun `calculateCornerRadiusPx matches each export shape`() {
        assertEquals(0f, calculateCornerRadiusPx(1024, IconExportShape.SQUARE))
        assertEquals(
            1024f * ROUNDED_ICON_CORNER_FRACTION,
            calculateCornerRadiusPx(1024, IconExportShape.ROUNDED),
        )
        assertEquals(512f, calculateCornerRadiusPx(1024, IconExportShape.CIRCLE))
    }

    @Test
    fun `resolveIconColors returns opaque colors for every palette in light and dark themes`() {
        val schemes = listOf(LightColorScheme, DarkColorScheme)
        for (scheme in schemes) {
            for (palette in IconExportPalette.entries) {
                val resolved = resolveIconColors(scheme, palette)
                assertEquals(
                    1f,
                    resolved.background.alpha,
                    1e-4f,
                    "Expected opaque background for $palette",
                )
                assertEquals(
                    1f,
                    resolved.foreground.alpha,
                    1e-4f,
                    "Expected opaque foreground for $palette",
                )
            }
        }
    }

    @Test
    fun `resolveIconColors defaults primary container palette to About screen colors`() {
        val resolvedDark = resolveIconColors(DarkColorScheme, IconExportPalette.PRIMARY_CONTAINER)
        assertEquals(DarkColorScheme.primaryContainer, resolvedDark.background)
        assertEquals(DarkColorScheme.onPrimaryContainer, resolvedDark.foreground)

        val resolvedLight = resolveIconColors(LightColorScheme, IconExportPalette.PRIMARY_CONTAINER)
        assertEquals(LightColorScheme.primaryContainer, resolvedLight.background)
        assertEquals(LightColorScheme.onPrimaryContainer, resolvedLight.foreground)
    }

    @Test
    fun `resolveIconColors composites translucent secondaryContainer over surface`() {
        val translucentScheme = LightColorScheme.copy(
            surface = Color.White,
            secondaryContainer = Color(0xFF0000FF).copy(alpha = 0.5f),
            onSecondaryContainer = Color(0xFF0000FF).copy(alpha = 0.8f),
        )

        val resolved = resolveIconColors(translucentScheme, IconExportPalette.SECONDARY_CONTAINER)
        assertEquals(1f, resolved.background.alpha, 1e-4f)
        assertEquals(1f, resolved.foreground.alpha, 1e-4f)
        assertTrue(resolved.background.red > 0.4f)
        assertTrue(resolved.background.blue > 0.9f)
    }

    @Test
    fun `buildIconExportFileName formats deterministic safe png names`() {
        // 2026-12-07T17:30:00Z
        val timestampMs = 1796664600000L
        val fileName = buildIconExportFileName(
            shape = IconExportShape.SQUARE,
            palette = IconExportPalette.PRIMARY_CONTAINER,
            timestampMs = timestampMs,
        )

        assertEquals("pixelplayer_icon_primary_container_square_20261207_173000.png", fileName)
        assertTrue(fileName.matches(Regex("^[a-z0-9_]+\\.png$")))
    }

    @Test
    fun `buildShareIconFileName generates unique safe png names across consecutive shares`() {
        val first = buildShareIconFileName(timestampMs = 1_700_000_000_000L)
        val second = buildShareIconFileName(timestampMs = 1_700_000_000_000L)

        assertNotEquals(first, second)
        assertTrue(first.matches(Regex("^pixelplayer_m3_icon_[0-9]+_[a-z0-9]+\\.png$")))
        assertTrue(second.matches(Regex("^pixelplayer_m3_icon_[0-9]+_[a-z0-9]+\\.png$")))
    }

    @Test
    fun `pruneExpiredShareCacheFiles removes expired and excess files while preserving recent and excluded ones`(
        @TempDir tempDir: File,
    ) {
        val nowMs = 10_000_000_000L
        val maxAgeMs = 60_000L

        val expired = File(tempDir, "expired.png").apply {
            writeText("old")
            setLastModified(nowMs - maxAgeMs - 1_000L)
        }
        val olderRecent = File(tempDir, "recent_1.png").apply {
            writeText("r1")
            setLastModified(nowMs - 30_000L)
        }
        val midRecent = File(tempDir, "recent_2.png").apply {
            writeText("r2")
            setLastModified(nowMs - 20_000L)
        }
        val newest = File(tempDir, "recent_3.png").apply {
            writeText("r3")
            setLastModified(nowMs - 5_000L)
        }

        pruneExpiredShareCacheFiles(
            directory = tempDir,
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            maxRetainedFiles = 2,
            excludeFile = newest,
        )

        assertFalse(expired.exists(), "Expired share file should be deleted")
        assertFalse(olderRecent.exists(), "Oldest excess share file should be pruned")
        assertTrue(midRecent.exists(), "Recent file within retention cap should remain")
        assertTrue(newest.exists(), "Newly created share file must never be deleted")
    }

    @Test
    fun `deleteDocumentQuietly uses DocumentsContract for document Uris and falls back to ContentResolver`() {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>(relaxed = true)
        val uri = mockk<Uri>()
        every { context.contentResolver } returns resolver

        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.isDocumentUri(context, uri) } returns true
            every { DocumentsContract.deleteDocument(resolver, uri) } returns true

            deleteDocumentQuietly(context, uri)

            verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
            verify(exactly = 0) { resolver.delete(any(), any(), any()) }

            every { DocumentsContract.deleteDocument(resolver, uri) } returns false
            deleteDocumentQuietly(context, uri)
            verify(exactly = 1) { resolver.delete(uri, null, null) }
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    @Test
    fun `saveMaterial3IconToUri deletes newly created document when PNG write fails`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>(relaxed = true)
        val uri = mockk<Uri>()
        val bitmap = mockk<Bitmap>(relaxed = true)
        val spec = IconExportSpec(
            backgroundArgb = 0xFF112233.toInt(),
            foregroundArgb = 0xFFFFFFFF.toInt(),
        )
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns ByteArrayOutputStream()
        every { bitmap.compress(Bitmap.CompressFormat.PNG, 100, any()) } returns false

        mockkStatic("com.lostf1sh.pixelplayeross.utils.Material3IconExporterKt")
        mockkStatic(DocumentsContract::class)
        try {
            every { renderMaterial3IconBitmap(context, spec, any()) } returns bitmap
            every { DocumentsContract.isDocumentUri(context, uri) } returns true
            every { DocumentsContract.deleteDocument(resolver, uri) } returns true

            val result = saveMaterial3IconToUri(context, uri, spec)

            assertTrue(result.isFailure)
            verify(exactly = 1) { bitmap.recycle() }
            verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
        } finally {
            unmockkStatic(DocumentsContract::class)
            unmockkStatic("com.lostf1sh.pixelplayeross.utils.Material3IconExporterKt")
        }
    }

    @Test
    fun `saveMaterial3IconToUri deletes newly created document when openOutputStream throws IOException`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>(relaxed = true)
        val uri = mockk<Uri>()
        val bitmap = mockk<Bitmap>(relaxed = true)
        val spec = IconExportSpec(
            backgroundArgb = 0xFF112233.toInt(),
            foregroundArgb = 0xFFFFFFFF.toInt(),
        )
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } throws IOException("No space left on device")

        mockkStatic("com.lostf1sh.pixelplayeross.utils.Material3IconExporterKt")
        mockkStatic(DocumentsContract::class)
        try {
            every { renderMaterial3IconBitmap(context, spec, any()) } returns bitmap
            every { DocumentsContract.isDocumentUri(context, uri) } returns true
            every { DocumentsContract.deleteDocument(resolver, uri) } returns true

            val result = saveMaterial3IconToUri(context, uri, spec)

            assertTrue(result.isFailure)
            verify(exactly = 1) { bitmap.recycle() }
            verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
        } finally {
            unmockkStatic(DocumentsContract::class)
            unmockkStatic("com.lostf1sh.pixelplayeross.utils.Material3IconExporterKt")
        }
    }
}
