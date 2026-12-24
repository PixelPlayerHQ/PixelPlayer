package com.pixel.player.data.jellyfin

import android.content.Context
import androidx.work.WorkManager
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.database.JellyfinSongEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.favorites.mapBackedPrefs
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.preferences.editPlaylistsIn
import com.pixel.player.data.stream.CloudAccountCleanup
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * [JellyfinRepository]s over a [FakeJellyfinServer], with the cached songs, the playlists and the
 * preferences in memory. A second [repository] stands for the app after a restart.
 */
internal class JellyfinRepositoryHarness(
    private val directory: File,
    val server: FakeJellyfinServer,
    signedInAs: String? = "user-1"
) {
    val prefs: MutableMap<String, Any?> = ConcurrentHashMap<String, Any>().let { stored ->
        if (signedInAs != null) {
            stored["server_url"] = SERVER
            stored["username"] = "alice"
            stored["access_token"] = "old-token"
            stored["user_id"] = signedInAs
        }
        @Suppress("UNCHECKED_CAST")
        stored as MutableMap<String, Any?>
    }

    /** Cached song rows by playlist id; the library's are under [LIBRARY]. */
    val cachedSongs = ConcurrentHashMap<String, List<JellyfinSongEntity>>()
    val playlists = ConcurrentHashMap<String, JellyfinPlaylistEntity>()
    val appPlaylists = ConcurrentHashMap<String, Playlist>()
    val selectedLibraryIds = MutableStateFlow<Set<String>>(emptySet())

    val writeBack: JellyfinPlaylistWriteBack = idleJellyfinPlaylistWriteBack()
    val cleanup: CloudAccountCleanup = mockk(relaxed = true)
    val workManager: WorkManager = mockk(relaxed = true)
    val musicDao: MusicDao = mockk(relaxed = true)

    val dao: JellyfinDao = mockk(relaxed = true) {
        coEvery { replaceLibrarySongs(any()) } answers {
            cachedSongs[LIBRARY] = firstArg<List<JellyfinSongEntity>>()
        }
        coEvery { insertSongs(any()) } answers {
            firstArg<List<JellyfinSongEntity>>().groupBy { it.playlistId }.forEach { (playlistId, songs) ->
                cachedSongs[playlistId] = (songs + cachedSongs[playlistId].orEmpty()).distinctBy { it.id }
            }
        }
        coEvery { replacePlaylistSongs(any(), any()) } answers {
            cachedSongs[firstArg<String>()] = secondArg<List<JellyfinSongEntity>>()
        }
        coEvery { deleteSongsByPlaylist(any()) } answers { cachedSongs.remove(firstArg<String>()) }
        coEvery { hasSongsOutsideLibrary(any()) } returns true
        coEvery { getAllDistinctJellyfinIds() } answers {
            cachedSongs.values.flatten().map { it.jellyfinId }.distinct()
        }
        coEvery { getDistinctJellyfinSongs(any()) } answers {
            cachedSongs.values.flatten().distinctBy { it.jellyfinId }
        }
        coEvery { clearAllSongs() } answers { cachedSongs.clear() }
        coEvery { insertPlaylist(any()) } answers {
            val playlist = firstArg<JellyfinPlaylistEntity>()
            playlists[playlist.id] = playlist
        }
        coEvery { getPlaylistById(any()) } answers { playlists[firstArg<String>()] }
        coEvery { getPlaylistCount() } answers { playlists.size }
        coEvery { getAllPlaylistsList() } answers { playlists.values.toList() }
        coEvery { deletePlaylist(any()) } answers { playlists.remove(firstArg<String>()) }
        coEvery { clearAllPlaylists() } answers { playlists.clear() }
    }

    val playlistPreferences: PlaylistPreferencesRepository = mockk(relaxed = true) {
        coEvery { getPlaylistOnce(any()) } answers { appPlaylists[firstArg<String>()] }
        coEvery { createPlaylist(name = any(), songIds = any(), customId = any(), source = any()) } answers {
            val playlist = Playlist(
                id = args.filterIsInstance<String>().single { it.startsWith("jellyfin_playlist:") },
                name = firstArg(),
                songIds = secondArg(),
                source = "JELLYFIN"
            )
            appPlaylists[playlist.id] = playlist
            playlist
        }
        editPlaylistsIn(appPlaylists)
        coEvery { deletePlaylist(any()) } answers { appPlaylists.remove(firstArg<String>()) }
    }

    private val userPreferences: UserPreferencesRepository = mockk(relaxed = true) {
        every { jellyfinSelectedLibraryIdsFlow } returns selectedLibraryIds
        every { jellyfinSyncFavoritesFlow } returns flowOf(false)
        every { groupByAlbumArtistFlow } returns flowOf(true)
        coEvery { setJellyfinSelectedLibraryIds(any()) } answers { selectedLibraryIds.value = firstArg() }
        coEvery { clearJellyfinSelectedLibraryIds() } answers { selectedLibraryIds.value = emptySet() }
        stubDefaultArtistParsing()
    }

    fun repository() = JellyfinRepository(
        api = server.api(),
        dao = dao,
        musicDao = musicDao,
        favoritesDao = mockk<FavoritesDao>(relaxed = true),
        playlistPreferencesRepository = playlistPreferences,
        userPreferencesRepository = userPreferences,
        artistCreditsStore = emptyJellyfinArtistCredits(),
        playlistWriteBack = writeBack,
        libraryStaging = JellyfinLibraryStaging(File(directory, "staging")),
        accountCleanup = { cleanup },
        workManager = { workManager },
        // Encrypted preferences are unavailable on the JVM, so the repository falls back to these.
        context = mockk<Context>(relaxed = true) {
            every { getSharedPreferences(any(), any()) } returns mapBackedPrefs(prefs)
            every { filesDir } returns directory
        }
    )

    fun librarySongIds(): List<String> = cachedSongs[LIBRARY].orEmpty().map { it.jellyfinId }

    companion object {
        const val SERVER = "https://jf.example"
        const val LIBRARY = "__library__"
    }
}
