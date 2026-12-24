package com.pixel.player.data.jellyfin

import android.content.Context
import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.jupiter.api.Test

/**
 * The dashboard skips its automatic sync for a day after a complete one, so only a sync whose
 * songs reached the shared library may count as complete.
 */
class JellyfinRepositoryFullSyncTest {

    // Saved credentials, so the repository starts out logged in.
    private val storedPrefs = mutableMapOf<String, Any>(
        "server_url" to "https://music.example.com",
        "username" to "listener",
        "access_token" to "token",
        "user_id" to "user-1",
    )

    private val prefsEditor: SharedPreferences.Editor = mockk(relaxed = true) {
        every { putLong(any(), any()) } answers {
            storedPrefs[firstArg()] = secondArg<Long>()
            self as SharedPreferences.Editor
        }
    }

    private val prefs: SharedPreferences = mockk(relaxed = true) {
        every { getString(any(), any()) } answers { storedPrefs[firstArg()] as? String ?: secondArg() }
        every { getLong(any(), any()) } answers { storedPrefs[firstArg()] as? Long ?: secondArg() }
        every { edit() } returns prefsEditor
    }

    private val api: JellyfinApiService = mockk(relaxed = true) {
        coEvery { getUserViews() } returns Result.success(emptyList())
        coEvery { getMusicItems(any(), any(), any()) } returns Result.success(0 to emptyList())
        coEvery { getPlaylists() } returns Result.success(emptyList())
    }

    private val jellyfinDao: JellyfinDao = mockk(relaxed = true) {
        coEvery { getPlaylistCount() } returns 0
        coEvery { getAllPlaylistsList() } returns emptyList()
    }

    private val musicDao: MusicDao = mockk(relaxed = true) {
        coEvery { getAllJellyfinSongIds() } returns emptyList()
    }

    private fun repository(
        playlistWriteBack: JellyfinPlaylistWriteBack = idleJellyfinPlaylistWriteBack()
    ) = JellyfinRepository(
        api = api,
        dao = jellyfinDao,
        musicDao = musicDao,
        favoritesDao = mockk<FavoritesDao>(relaxed = true) {
            coEvery { getFavoriteSongIdsOnce() } returns emptyList()
        },
        playlistPreferencesRepository = mockk(relaxed = true),
        userPreferencesRepository = mockk(relaxed = true) {
            every { jellyfinSelectedLibraryIdsFlow } returns flowOf(emptySet())
            every { jellyfinSyncFavoritesFlow } returns flowOf(false)
            every { groupByAlbumArtistFlow } returns flowOf(true)
            stubDefaultArtistParsing()
        },
        artistCreditsStore = emptyJellyfinArtistCredits(),
        playlistWriteBack = playlistWriteBack,
        libraryStaging = mockk(relaxed = true),
        accountCleanup = { mockk(relaxed = true) },
        workManager = { mockk(relaxed = true) },
        // Encrypted prefs are unavailable on the JVM, so the repository falls back to these.
        context = mockk<Context>(relaxed = true) {
            every { getSharedPreferences(any(), any()) } returns prefs
        }
    )

    @Test
    fun `a complete sync holds off the next automatic one`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns emptyList()
        val repository = repository()
        assertThat(repository.isLoggedIn).isTrue()
        assertThat(repository.isFullSyncDue).isTrue()

        repository.syncAllPlaylistsAndSongs()

        assertThat(repository.isFullSyncDue).isFalse()
    }

    @Test
    fun `a playlist sync sends local edits first and keeps what still waits on them`() = runTest {
        val writeBack = idleJellyfinPlaylistWriteBack().apply {
            every { pendingDeletes() } returns setOf("deleted")
            every { hasPendingChanges("edited") } returns true
        }
        coEvery { api.getPlaylists() } returns Result.success(
            listOf("deleted", "edited", "fresh").map { JSONObject().put("Id", it).put("Name", "Server $it") }
        )
        coEvery { jellyfinDao.getPlaylistById("edited") } returns
            JellyfinPlaylistEntity("edited", "Renamed here", songCount = 1, duration = 0L, lastSyncTime = 0L)
        val inserted = mutableListOf<JellyfinPlaylistEntity>()
        coEvery { jellyfinDao.insertPlaylist(capture(inserted)) } just Runs
        val repository = repository(writeBack)

        repository.syncPlaylists()
        val editedSongs = repository.syncPlaylistSongs("edited")

        coVerifyOrder {
            writeBack.flush()
            api.getPlaylists()
        }
        // A deletion still on its way doesn't bring the playlist back; a rename keeps its name.
        assertThat(inserted.map { it.id to it.name })
            .containsExactly("edited" to "Renamed here", "fresh" to "Server fresh")
        assertThat(editedSongs.getOrThrow()).isEqualTo(0)
        coVerify(exactly = 0) { api.getPlaylistItems("edited") }
    }

    @Test
    fun `a sync whose shared library update fails stays due`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } throws IllegalStateException("db closed")
        val repository = repository()
        assertThat(repository.isLoggedIn).isTrue()

        repository.syncAllPlaylistsAndSongs()

        assertThat(repository.isFullSyncDue).isTrue()
    }
}
