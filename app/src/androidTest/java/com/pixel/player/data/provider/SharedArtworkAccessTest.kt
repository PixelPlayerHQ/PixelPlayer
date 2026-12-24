package com.pixel.player.data.provider

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pixel.player.utils.AlbumArtUtils
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads covers as another app does: `adb shell` has a uid of its own, no signature the artwork
 * provider knows, and no cover is playing.
 */
@RunWith(AndroidJUnit4::class)
class SharedArtworkAccessTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val allCovers = "content://${SharedArtworkContentProvider.authority(context.packageName)}/".toUri()

    @Before
    fun cacheCovers() {
        revokeAll()
        SharedArtworkContentProvider.clearPublishedSessionArtwork()
        listOf(COVER, OTHER_COVER).forEach { songId ->
            AlbumArtUtils.getCachedAlbumArtFile(context, songId).outputStream().use { output ->
                Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output)
            }
        }
    }

    @After
    fun removeCovers() {
        revokeAll()
        listOf(COVER, OTHER_COVER).forEach { AlbumArtUtils.getCachedAlbumArtFile(context, it).delete() }
    }

    @Test
    fun anAppWithoutAGrantReadsNothing() {
        assertThat(readAsShell(COVER)).isEmpty()
    }

    @Test
    fun aGrantForOneCoverOpensOnlyThatOne() {
        context.grantUriPermission(SHELL, uriOf(COVER), Intent.FLAG_GRANT_READ_URI_PERMISSION)

        assertThat(readAsShell(COVER)).isEqualTo(coverBytes(COVER))
        assertThat(readAsShell(OTHER_COVER)).isEmpty()
    }

    @Test
    fun theGrantForAMediaBrowserOpensEveryCover() {
        context.grantUriPermission(
            SHELL,
            allCovers,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        )

        assertThat(readAsShell(COVER)).isEqualTo(coverBytes(COVER))
        assertThat(readAsShell(OTHER_COVER)).isEqualTo(coverBytes(OTHER_COVER))
    }

    private fun uriOf(songId: Long): Uri = SharedArtworkContentProvider.buildSongUri(context, songId)

    private fun coverBytes(songId: Long): ByteArray = AlbumArtUtils.getCachedAlbumArtFile(context, songId).readBytes()

    private fun readAsShell(songId: Long): ByteArray {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("content read --uri ${uriOf(songId)}")
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun revokeAll() {
        context.revokeUriPermission(allCovers, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        listOf(COVER, OTHER_COVER).forEach {
            context.revokeUriPermission(uriOf(it), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private companion object {
        const val SHELL = "com.android.shell"
        const val COVER = 9_100_000_001L
        const val OTHER_COVER = 9_100_000_002L
    }
}
