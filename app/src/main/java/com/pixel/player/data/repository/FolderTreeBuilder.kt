package com.pixel.player.data.repository

import android.content.Context
import android.os.Environment
import com.pixel.player.data.database.FolderSongRow
import com.pixel.player.data.model.FolderSource
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.StorageType
import com.pixel.player.utils.StorageUtils
import com.pixel.player.utils.foldedNameOrder
import kotlinx.collections.immutable.toImmutableList
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderTreeBuilder @Inject constructor() {

    /** [folderSongs] in the order in which a folder lists its songs. */
    fun buildFolderTree(
        folderSongs: List<FolderSongRow>,
        folderSource: FolderSource,
        context: Context
    ): List<MusicFolder> {
        if (folderSongs.isEmpty()) return emptyList()

        val storages = StorageUtils.getAvailableStorages(context)
        val internalStorageRoot = storages
            .firstOrNull { it.storageType == StorageType.INTERNAL }
            ?.path
            ?.path
            ?: Environment.getExternalStorageDirectory().path
        val sourceName = context.getString(folderSource.labelRes)

        val rootNames = when (folderSource) {
            FolderSource.INTERNAL -> mapOf(internalStorageRoot to sourceName)
            FolderSource.SD_CARD -> {
                val removableStorages = storages
                    .filter { it.storageType != StorageType.INTERNAL }
                    .associate { it.path.path to context.getString(it.labelRes, it.labelNumber) }
                inferRemovableStorageRoots(
                    folderSongs = folderSongs,
                    internalStorageRoot = internalStorageRoot,
                    knownRemovableRoots = removableStorages.keys
                ).associateWith { sourceName } + removableStorages
            }
        }

        return buildFolderTreeForRoots(folderSongs, rootNames)
    }

    /**
     * The folders below the storage roots, which [rootNames] has by path. Songs directly in a root
     * are listed under an entry of their own: it has the path and the name of the root, but none of
     * the folders in it.
     */
    internal fun buildFolderTreeForRoots(
        folderSongs: List<FolderSongRow>,
        rootNames: Map<String, String>
    ): List<MusicFolder> {
        val namesByPath = rootNames.mapKeys { normalizePath(it.key) }
        return normalizeRootPaths(rootNames.keys)
            .flatMap { rootPath -> buildFolderTreeForRoot(folderSongs, rootPath, namesByPath.getValue(rootPath)) }
            .sortedByName()
    }

    private fun List<MusicFolder>.sortedByName(): List<MusicFolder> =
        sortedWith(compareBy(foldedNameOrder()) { it.name })

    private fun buildFolderTreeForRoot(
        folderSongs: List<FolderSongRow>,
        normalizedSelectedRoot: String,
        rootName: String
    ): List<MusicFolder> {
        val rootPrefix = "$normalizedSelectedRoot/"
        val folderMap = mutableMapOf<String, TempFolder>()
        val rootFolder = getOrCreateTempFolder(normalizedSelectedRoot, folderMap, rootName)

        for (song in folderSongs) {
            val parentPath = normalizePath(song.parentDirectoryPath)
            if (parentPath.isBlank() || !isPathAtOrUnder(parentPath, normalizedSelectedRoot, rootPrefix)) {
                continue
            }

            val folder = getOrCreateTempFolder(parentPath, folderMap, getNameFromPath(parentPath))
            folder.songs.add(song.toFolderStubSong())

            var currentPath = parentPath
            while (currentPath.length > normalizedSelectedRoot.length && isPathAtOrUnder(currentPath, normalizedSelectedRoot, rootPrefix)) {
                val parentOfCurrent = getParentPath(currentPath) ?: break

                if (!isPathAtOrUnder(parentOfCurrent, normalizedSelectedRoot, rootPrefix)) break

                val parentFolder = getOrCreateTempFolder(parentOfCurrent, folderMap, getNameFromPath(parentOfCurrent))
                val added = parentFolder.subFolderPaths.add(currentPath)

                if (!added) break

                currentPath = parentOfCurrent
            }
        }

        return buildList {
            rootFolder.subFolderPaths.mapNotNullTo(this) { path -> buildImmutableFolder(path, folderMap) }
            if (rootFolder.songs.isNotEmpty()) {
                add(MusicFolder(rootFolder.path, rootFolder.name, rootFolder.songs.toImmutableList()))
            }
        }
    }

    internal fun inferRemovableStorageRoots(
        folderSongs: List<FolderSongRow>,
        internalStorageRoot: String,
        knownRemovableRoots: Set<String>
    ): Set<String> {
        val normalizedInternalRoot = normalizePath(internalStorageRoot)
        val normalizedKnownRemovableRoots = normalizeRootPaths(knownRemovableRoots)

        return folderSongs.mapNotNull { song ->
            val parentPath = normalizePath(song.parentDirectoryPath)
            if (parentPath.isBlank() || isPathAtOrUnder(parentPath, normalizedInternalRoot)) {
                return@mapNotNull null
            }

            normalizedKnownRemovableRoots.firstOrNull { root ->
                isPathAtOrUnder(parentPath, root)
            } ?: inferStorageRootFromPath(parentPath)
        }.toSet()
    }

    /** Whether [path] is one of the mounted [storageRoots] or has the form of a root. */
    fun isStorageRoot(path: String, storageRoots: Set<String>): Boolean =
        path in storageRoots || inferStorageRootFromPath(path) == path

    private fun inferStorageRootFromPath(path: String): String? {
        val parts = path.trim('/').split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return null

        return when {
            parts[0] == "storage" && parts.size >= 3 && parts[1] == "emulated" ->
                "/storage/emulated/${parts[2]}"
            parts[0] == "storage" && parts.size >= 2 ->
                "/storage/${parts[1]}"
            parts.size >= 3 && parts[0] == "mnt" && parts[1] == "media_rw" ->
                "/mnt/media_rw/${parts[2]}"
            parts.size >= 2 && parts[0] == "mnt" ->
                "/mnt/${parts[1]}"
            parts[0].startsWith("sdcard", ignoreCase = true) ->
                "/${parts[0]}"
            else -> null
        }
    }

    private fun normalizeRootPaths(rootPaths: Set<String>): List<String> {
        val normalizedRoots = rootPaths
            .map(::normalizePath)
            .filter { it.isNotBlank() }
            .distinct()

        return normalizedRoots.filterNot { candidate ->
            normalizedRoots.any { other ->
                other != candidate && isPathAtOrUnder(path = other, root = candidate)
            }
        }
    }

    private fun isPathAtOrUnder(path: String, root: String, rootPrefix: String = "$root/"): Boolean {
        if (path == root) return true
        return path.startsWith(rootPrefix)
    }

    private fun getOrCreateTempFolder(path: String, map: MutableMap<String, TempFolder>, name: String): TempFolder {
        return map.getOrPut(path) {
            TempFolder(path, name)
        }
    }

    private fun buildImmutableFolder(path: String, map: Map<String, TempFolder>): MusicFolder? {
        val temp = map[path] ?: return null
        
        val subFolders = temp.subFolderPaths
            .mapNotNull { subPath -> buildImmutableFolder(subPath, map) }
            .sortedByName()
            .toImmutableList()
            
        return MusicFolder(
            path = temp.path,
            name = temp.name,
            songs = temp.songs.toImmutableList(),
            subFolders = subFolders
        )
    }

    private fun getParentPath(path: String): String? {
        val lastSeparatorIndex = path.lastIndexOf('/')
        if (lastSeparatorIndex <= 0) return null 
        return path.substring(0, lastSeparatorIndex)
    }

    private fun getNameFromPath(path: String): String {
        val lastSeparatorIndex = path.lastIndexOf('/')
        if (lastSeparatorIndex == -1) return path
        return path.substring(lastSeparatorIndex + 1)
    }
    
    private fun normalizePath(path: String): String {
        return if (path.endsWith("/")) path.dropLast(1) else path
    }

    private fun FolderSongRow.toFolderStubSong(): Song {
        val parentPath = normalizePath(parentDirectoryPath)
        val syntheticPath = if (parentPath.isBlank()) title else "$parentPath/$title"
        val resolvedAlbumArtUri = when {
            LocalArtworkUri.isLocalArtworkUri(albumArtUriString) -> albumArtUriString
            id > 0L && LocalArtworkUri.looksLikeVolatileArtworkUri(albumArtUriString) ->
                LocalArtworkUri.buildSongUri(id)
            else -> albumArtUriString
        }
        return Song(
            id = id.toString(),
            title = title,
            artist = "",
            artistId = -1L,
            album = "",
            albumId = -1L,
            path = syntheticPath,
            contentUriString = "",
            albumArtUriString = resolvedAlbumArtUri,
            duration = 0L,
            trackNumber = 0,
            year = 0,
            dateAdded = 0L,
            dateModified = 0L,
            mimeType = null,
            bitrate = null,
            sampleRate = null
        )
    }

    private class TempFolder(
        val path: String,
        val name: String,
        val songs: MutableList<Song> = ArrayList(), 
        val subFolderPaths: MutableSet<String> = HashSet() 
    )
}
