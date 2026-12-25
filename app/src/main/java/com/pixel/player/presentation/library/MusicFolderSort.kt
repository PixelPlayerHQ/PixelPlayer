package com.pixel.player.presentation.library

import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.utils.foldedNameOrder

/** Orders the folders of one level of the Folders tab. Any option that isn't for folders sorts by name (A-Z). */
internal fun sortMusicFolders(folders: Iterable<MusicFolder>, sortOption: SortOption): List<MusicFolder> {
    val nameOrder = foldedNameOrder()
    return when (sortOption) {
        SortOption.FolderNameZA -> folders.sortedWith(
            compareByDescending<MusicFolder, String>(nameOrder) { it.name }
                .thenBy { it.path }
        )
        SortOption.FolderSongCountAsc -> folders.sortedWith(
            compareBy<MusicFolder> { it.totalSongCount }
                .thenBy(nameOrder) { it.name }
                .thenBy { it.path }
        )
        SortOption.FolderSongCountDesc -> folders.sortedWith(
            compareByDescending<MusicFolder> { it.totalSongCount }
                .thenBy(nameOrder) { it.name }
                .thenBy { it.path }
        )
        SortOption.FolderSubdirCountAsc -> folders.sortedWith(
            compareBy<MusicFolder> { it.totalSubFolderCount }
                .thenBy(nameOrder) { it.name }
                .thenBy { it.path }
        )
        SortOption.FolderSubdirCountDesc -> folders.sortedWith(
            compareByDescending<MusicFolder> { it.totalSubFolderCount }
                .thenBy(nameOrder) { it.name }
                .thenBy { it.path }
        )
        else -> folders.sortedWith(
            compareBy<MusicFolder, String>(nameOrder) { it.name }
                .thenBy { it.path }
        )
    }
}

/**
 * The songs below [folder] in the order in which the Folders tab lists them: its own songs, then
 * those of each subfolder. The tree has no more than the titles, so the songs themselves come from
 * [songsById]; one that isn't there is left out.
 */
internal fun folderPlaybackQueue(
    folder: MusicFolder,
    songsById: Map<String, Song>,
    folderSort: SortOption,
    songSort: SortOption
): List<Song> {
    val queue = LinkedHashMap<String, Song>()
    fun add(level: MusicFolder) {
        sortFolderSongs(level.songs.mapNotNull { songsById[it.id] }, songSort)
            .forEach { song -> queue.putIfAbsent(song.id, song) }
        sortMusicFolders(level.subFolders, folderSort).forEach(::add)
    }
    add(folder)
    return queue.values.toList()
}

internal fun MusicFolder.allSongs(): List<Song> = songs + subFolders.flatMap { it.allSongs() }
