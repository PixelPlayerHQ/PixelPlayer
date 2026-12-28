package com.pixel.player.data.preferences

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import timber.log.Timber

internal val DOWNLOAD_EXPORT_FOLDER_URI = stringPreferencesKey("cloud_download_export_tree_uri")

/**
 * Gives back the lasting access to folders the user picked. Android has one grant for a folder
 * however many features use it: playlist sync, download export and CUE sheets.
 */
@Singleton
class FolderGrants @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val m3uSyncPreferences: M3uSyncPreferences,
    private val cueFoldersPreferences: CueFoldersPreferences
) {
    /**
     * Releases what no feature needs any more of the access to [folder]. Call this after the
     * feature that is done with the folder has forgotten it.
     */
    suspend fun releaseUnused(folder: Uri) {
        try {
            val unused = READ_AND_WRITE and neededAccess(folder.toString()).inv()
            if (unused != 0) context.contentResolver.releasePersistableUriPermission(folder, unused)
        } catch (e: SecurityException) {
            Timber.w(e, "There was no access to release for %s", folder)
        }
    }

    private suspend fun neededAccess(folder: String): Int = when {
        m3uSyncPreferences.snapshot().treeUri == folder -> READ_AND_WRITE
        dataStore.data.first()[DOWNLOAD_EXPORT_FOLDER_URI] == folder -> READ_AND_WRITE
        folder in cueFoldersPreferences.folders() -> Intent.FLAG_GRANT_READ_URI_PERMISSION
        else -> 0
    }

    private companion object {
        const val READ_AND_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
