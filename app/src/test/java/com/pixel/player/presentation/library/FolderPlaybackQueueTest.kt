package com.pixel.player.presentation.library

import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FolderPlaybackQueueTest {
    private val songs = listOf(
        song("opener", "Zulu", trackNumber = 1),
        song("closer", "Alpha", trackNumber = 2),
        song("live2", "Alpha live", trackNumber = 2),
        song("live1", "Bravo live", trackNumber = 1),
        song("demo", "Demo", trackNumber = 1)
    )
    private val folder = MusicFolder(
        path = "/music/Album",
        name = "Album",
        songs = stubs("closer", "opener"),
        subFolders = persistentListOf(
            MusicFolder("/music/Album/Demos", "Demos", stubs("demo", "opener")),
            MusicFolder("/music/Album/Live", "Live", stubs("live2", "live1"))
        )
    )

    @Test
    fun `plays every level in its shown order and each song once`() {
        val queue = queue(SortOption.FolderNameZA, SortOption.FolderSongTrackNumber)

        assertEquals(listOf("opener", "closer", "live1", "live2", "demo"), queue)
    }

    @Test
    fun `leaves out songs that are no longer in the library`() {
        val queue = queue(SortOption.FolderNameAZ, SortOption.FolderSongTitleAZ, songs.filter { it.id != "closer" })

        assertEquals(listOf("opener", "demo", "live2", "live1"), queue)
    }

    private fun queue(folderSort: SortOption, songSort: SortOption, library: List<Song> = songs): List<String> =
        folderPlaybackQueue(folder, library.associateBy { it.id }, folderSort, songSort).map { it.id }

    /** The tree knows no track numbers. */
    private fun stubs(vararg ids: String) =
        ids.map { id -> songs.first { it.id == id }.copy(trackNumber = 0) }.toImmutableList()

    private fun song(id: String, title: String, trackNumber: Int) =
        Song.emptySong().copy(id = id, title = title, trackNumber = trackNumber)
}
