package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.library.sortFolderSongs
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The folder tree only holds title-only stubs. When a folder opens, the songs the library already
 * holds replace them, so a metadata sort does not re-sort the list once the stubs are loaded.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderNavigationStateHolderTest {

    private val holder = FolderNavigationStateHolder()

    private val afterglow = song(id = "1", title = "Afterglow", trackNumber = 3)
    private val blueHour = song(id = "2", title = "Blue Hour", trackNumber = 1)
    private val coda = song(id = "3", title = "Coda", trackNumber = 2)
    private val single = song(id = "4", title = "Single", trackNumber = 1)

    private val albumFolder = MusicFolder(
        path = "$ROOT/Artist/Album",
        name = "Album",
        songs = persistentListOf(afterglow.stub(), blueHour.stub(), coda.stub())
    )
    private val artistFolder = MusicFolder(
        path = "$ROOT/Artist",
        name = "Artist",
        songs = persistentListOf(single.stub()),
        subFolders = persistentListOf(albumFolder)
    )

    private var state = PlayerUiState(
        folderSourceRootPath = ROOT,
        musicFolders = persistentListOf(artistFolder)
    )

    private fun navigateTo(path: String, cache: Map<String, Song> = emptyMap()) {
        state = holder.open(state, path, cache)
    }

    @Test
    fun `opening a folder replaces its stubs with the cached songs in the same order`() {
        navigateTo(albumFolder.path, cacheOf(afterglow, blueHour, coda, single))

        assertEquals(listOf(afterglow, blueHour, coda), state.currentFolder?.songs)
        assertEquals(albumFolder.path, state.currentFolderPath)
    }

    @Test
    fun `a folder opened from the cache is already in album order`() {
        navigateTo(albumFolder.path, cacheOf(afterglow, blueHour, coda))

        val songs = state.currentFolder?.songs.orEmpty()
        assertEquals(
            listOf("2", "3", "1"),
            sortFolderSongs(songs, SortOption.FolderSongAlbum).map { it.id }
        )
    }

    @Test
    fun `songs missing from the cache stay stubs so they are loaded later`() {
        navigateTo(albumFolder.path, cacheOf(blueHour))

        assertEquals(
            listOf(afterglow.stub(), blueHour, coda.stub()),
            state.currentFolder?.songs
        )
    }

    @Test
    fun `going back opens the parent folder with the cached songs, then the root`() {
        val cache = cacheOf(afterglow, blueHour, coda, single)
        navigateTo(albumFolder.path, cache)

        state = holder.goBack(state, cache)
        assertEquals(artistFolder.path, state.currentFolder?.path)
        assertEquals(listOf(single), state.currentFolder?.songs)

        state = holder.goBack(state, cache)
        assertNull(state.currentFolder)
        assertNull(state.currentFolderPath)
    }

    @Test
    fun `songs directly in the storage root have a folder that leads back to the root`() {
        val rootEntry = MusicFolder(path = ROOT, name = "Internal storage", songs = persistentListOf(single.stub()))
        state = state.copy(musicFolders = persistentListOf(artistFolder, rootEntry))

        navigateTo(ROOT)
        assertEquals("Internal storage", state.currentFolder?.name)
        assertNull(holder.goBack(state, emptyMap()).currentFolder)

        // It lists none of the folders in the root, so it is not their parent either.
        navigateTo(artistFolder.path)
        assertNull(holder.goBack(state, emptyMap()).currentFolder)
    }

    @Test
    fun `a saved path opens its folder once the tree is loaded`() {
        val restored = PlayerUiState(currentFolderPath = albumFolder.path, musicFolders = state.musicFolders)

        assertEquals(albumFolder, holder.followTree(restored).currentFolder)
    }

    @Test
    fun `the open folder follows the tree and keeps the songs it has loaded`() {
        navigateTo(albumFolder.path, cacheOf(afterglow, blueHour, coda))
        val newSong = song(id = "5", title = "Dusk", trackNumber = 4).stub()

        state = holder.followTree(state.withAlbumSongs(afterglow.stub(), coda.stub(), newSong))

        assertEquals(listOf(afterglow, coda, newSong), state.currentFolder?.songs)
    }

    @Test
    fun `a folder that is gone gives way to the closest one left`() {
        navigateTo(albumFolder.path)
        val withoutAlbum = artistFolder.copy(
            subFolders = persistentListOf(MusicFolder("${artistFolder.path}/Other", "Other", persistentListOf(coda.stub())))
        )

        assertEquals(
            artistFolder.path,
            holder.followTree(state.copy(musicFolders = persistentListOf(withoutAlbum))).currentFolderPath
        )
        assertNull(holder.followTree(state.copy(musicFolders = persistentListOf())).currentFolderPath)
    }

    @Test
    fun `edited and deleted songs change in the open folder`() = runTest {
        val library = MutableStateFlow(listOf(afterglow, blueHour, coda))
        val uiState = MutableStateFlow(holder.open(state, albumFolder.path, emptyMap()))
        backgroundScope.launch {
            holder.openFolderSongs(uiState) { ids -> library.map { songs -> songs.filter { it.id in ids } } }
                .collect { loaded -> uiState.update { holder.withLoadedSongs(it, loaded) } }
        }
        runCurrent()
        assertEquals(listOf(afterglow, blueHour, coda), uiState.value.currentFolder?.songs)

        val edited = blueHour.copy(title = "Blue Hour (Edit)")
        library.value = listOf(afterglow, edited, coda)
        runCurrent()
        assertEquals(listOf(afterglow, edited, coda), uiState.value.currentFolder?.songs)

        library.value = listOf(afterglow, coda)
        runCurrent()
        assertEquals(listOf(afterglow, coda), uiState.value.currentFolder?.songs)
    }

    private fun PlayerUiState.withAlbumSongs(vararg songs: Song): PlayerUiState = copy(
        musicFolders = persistentListOf(
            artistFolder.copy(subFolders = persistentListOf(albumFolder.copy(songs = songs.toList().toImmutableList())))
        )
    )

    private fun cacheOf(vararg songs: Song): Map<String, Song> = songs.associateBy { it.id }

    // Mirrors FolderTreeBuilder's stubs: only the id, title and path are known.
    private fun Song.stub() = copy(
        artist = "",
        artistId = -1L,
        album = "",
        albumId = -1L,
        contentUriString = "",
        duration = 0L,
        trackNumber = 0,
        dateAdded = 0L
    )

    private fun song(id: String, title: String, trackNumber: Int) = Song(
        id = id,
        title = title,
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "$ROOT/Artist/Album/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 180_000L + id.toLong(),
        trackNumber = trackNumber,
        dateAdded = 0L,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )

    private companion object {
        const val ROOT = "/storage/emulated/0"
    }
}
