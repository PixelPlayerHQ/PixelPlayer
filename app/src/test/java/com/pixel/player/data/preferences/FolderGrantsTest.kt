package com.pixel.player.data.preferences

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FolderGrantsTest {

    @TempDir
    lateinit var dir: File

    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val folder = mockk<Uri>().also { uri -> every { uri.toString() } returns FOLDER }

    private inner class Features(scope: TestScope) {
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            File(dir, "settings.preferences_pb")
        }
        val m3u = M3uSyncPreferences(store, Json)
        val cue = CueFoldersPreferences(store)
        val grants = FolderGrants(mockk<Context> { every { contentResolver } returns resolver }, store, m3u, cue)
    }

    private fun verifyReleased(flags: Int) {
        verify(exactly = 1) { resolver.releasePersistableUriPermission(any(), any()) }
        verify { resolver.releasePersistableUriPermission(folder, flags) }
    }

    @Test
    fun `a folder that playlist sync still uses keeps its access`() = runTest {
        val features = Features(this)
        features.m3u.selectTree(FOLDER)

        features.grants.releaseUnused(folder)

        verify(exactly = 0) { resolver.releasePersistableUriPermission(any(), any()) }
    }

    @Test
    fun `a folder that downloads are still exported to keeps its access`() = runTest {
        val features = Features(this)
        features.store.edit { it[DOWNLOAD_EXPORT_FOLDER_URI] = FOLDER }

        features.grants.releaseUnused(folder)

        verify(exactly = 0) { resolver.releasePersistableUriPermission(any(), any()) }
    }

    @Test
    fun `a folder that only CUE sheets are read from can't be written to any more`() = runTest {
        val features = Features(this)
        features.cue.addFolder(FOLDER)

        features.grants.releaseUnused(folder)

        verifyReleased(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun `a folder nobody uses is given back`() = runTest {
        val features = Features(this)
        features.m3u.selectTree("$FOLDER-other")
        features.cue.addFolder("$FOLDER-other")

        features.grants.releaseUnused(folder)

        verifyReleased(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    private companion object {
        const val FOLDER = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
    }
}
