package com.pixel.player.utils

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.pixel.player.MainActivity
import com.pixel.player.MainActivityIntentContract
import com.pixel.player.R
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages dynamic app shortcuts for the launcher and persists the last playlist
 * to DataStore so Quick Settings tiles can access it even when the app is closed.
 */
@Singleton
class AppShortcutManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userPreferencesRepository: UserPreferencesRepository
) {
    companion object {
        private const val SHORTCUT_ID_LAST_PLAYLIST = "last_playlist"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Updates the dynamic shortcut for the last played playlist and persists
     * the playlist ID/name to DataStore for Quick Settings tile access.
     * @param playlistId The ID of the playlist
     * @param playlistName The display name of the playlist
     */
    fun updateLastPlaylistShortcut(playlistId: String, playlistName: String) {
        scope.launch {
            userPreferencesRepository.setLastPlaylist(playlistId, playlistName)
            // The system refuses shortcuts while the user is locked or after too many updates.
            // Playback has already started and must not end over that.
            try {
                publishLastPlaylistShortcut(playlistId, playlistName)
            } catch (e: RuntimeException) {
                Timber.w(e, "Could not publish the last playlist shortcut")
            }
        }
    }

    private fun publishLastPlaylistShortcut(playlistId: String, playlistName: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivityIntentContract.ACTION_OPEN_PLAYLIST
            putExtra(MainActivityIntentContract.EXTRA_PLAYLIST_ID, playlistId)
        }
        // A shortcut without a label is an error, and imported playlists can have an empty name.
        val label = playlistName.ifBlank { context.getString(R.string.shortcut_playlist_short) }
        val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID_LAST_PLAYLIST)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.drawable.shortcut_playlist_purple))
            .setIntent(intent)
            .build()

        ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(SHORTCUT_ID_LAST_PLAYLIST))
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
    }

    /**
     * Removes the last playlist shortcut if it exists.
     */
    fun removeLastPlaylistShortcut() {
        scope.launch {
            userPreferencesRepository.clearLastPlaylist()
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(SHORTCUT_ID_LAST_PLAYLIST))
        }
    }
}
