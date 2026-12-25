package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.FolderSongRow
import org.junit.jupiter.api.Test

class FolderTreeBuilderTest {

    private val builder = FolderTreeBuilder()

    @Test
    fun inferRemovableStorageRoots_usesSdCardVolumeRoot() {
        val rows = listOf(
            folderSong(parentDirectoryPath = "/storage/1234-5678/Music/Album")
        )

        val roots = builder.inferRemovableStorageRoots(
            folderSongs = rows,
            internalStorageRoot = "/storage/emulated/0",
            knownRemovableRoots = emptySet()
        )

        assertThat(roots).containsExactly("/storage/1234-5678")
    }

    @Test
    fun buildFolderTreeForRoots_includesSdCardFolders() {
        val rows = listOf(
            folderSong(
                id = 1L,
                parentDirectoryPath = "/storage/1234-5678/Music/Album",
                title = "First Song"
            )
        )

        val folders = builder.buildFolderTreeForRoots(
            folderSongs = rows,
            rootNames = mapOf("/storage/1234-5678" to "SD card")
        )

        assertThat(folders.map { it.name }).containsExactly("Music")
        assertThat(folders.single().subFolders.map { it.name }).containsExactly("Album")
        assertThat(folders.single().totalSongCount).isEqualTo(1)
    }

    @Test
    fun buildFolderTreeForRoots_doesNotMatchSiblingPathPrefix() {
        val rows = listOf(
            folderSong(
                id = 1L,
                parentDirectoryPath = "/storage/emulated/0/Music",
                title = "Internal Song"
            ),
            folderSong(
                id = 2L,
                parentDirectoryPath = "/storage/emulated/0-other/Music",
                title = "Wrong Prefix Song"
            )
        )

        val folders = builder.buildFolderTreeForRoots(
            folderSongs = rows,
            rootNames = mapOf("/storage/emulated/0" to "Internal storage")
        )

        assertThat(folders).hasSize(1)
        assertThat(folders.single().songs.map { it.title }).containsExactly("Internal Song")
        assertThat(folders.single().totalSongCount).isEqualTo(1)
    }

    @Test
    fun inferRemovableStorageRoots_supportsMediaRwSdCardPaths() {
        val rows = listOf(
            folderSong(parentDirectoryPath = "/mnt/media_rw/1234-5678/Music")
        )

        val roots = builder.inferRemovableStorageRoots(
            folderSongs = rows,
            internalStorageRoot = "/storage/emulated/0",
            knownRemovableRoots = emptySet()
        )

        assertThat(roots).containsExactly("/mnt/media_rw/1234-5678")
    }

    @Test
    fun buildFolderTreeForRoots_listsSongsInTheRootUnderTheStorageName() {
        val rows = listOf(
            folderSong(id = 1L, parentDirectoryPath = "/storage/emulated/0", title = "Loose Song"),
            folderSong(id = 2L, parentDirectoryPath = "/storage/emulated/0/Music", title = "Filed Song")
        )

        val folders = builder.buildFolderTreeForRoots(
            folderSongs = rows,
            rootNames = mapOf("/storage/emulated/0" to "Internal storage")
        )

        assertThat(folders.map { it.name to it.path }).containsExactly(
            "Internal storage" to "/storage/emulated/0",
            "Music" to "/storage/emulated/0/Music"
        )
        val rootEntry = folders.single { it.path == "/storage/emulated/0" }
        assertThat(rootEntry.songs.map { it.title }).containsExactly("Loose Song")
        assertThat(rootEntry.subFolders).isEmpty()
    }

    @Test
    fun isStorageRoot_tellsRootsFromTheFoldersInThem() {
        val mounted = setOf("/storage/emulated/0", "/volumes/usb/disk")

        listOf("/storage/emulated/0", "/storage/1234-5678", "/mnt/media_rw/1234-5678", "/volumes/usb/disk")
            .forEach { assertThat(builder.isStorageRoot(it, mounted)).isTrue() }
        listOf("/storage/emulated/0/Music", "/storage/1234-5678/Music", "/volumes/usb/disk/Music")
            .forEach { assertThat(builder.isStorageRoot(it, mounted)).isFalse() }
    }

    private fun folderSong(
        id: Long = 1L,
        parentDirectoryPath: String,
        title: String = "Song"
    ): FolderSongRow = FolderSongRow(
        id = id,
        parentDirectoryPath = parentDirectoryPath,
        title = title,
        albumArtUriString = null
    )
}
