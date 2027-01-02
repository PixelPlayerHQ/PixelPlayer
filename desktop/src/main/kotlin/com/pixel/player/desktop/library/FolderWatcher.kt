package com.pixel.player.desktop.library

import com.pixel.player.desktop.Host
import dev.nucleusframework.fswatcher.FsWatchBackendStrategy
import dev.nucleusframework.fswatcher.FsWatchDeliveryMode
import dev.nucleusframework.fswatcher.FsWatchEvent
import dev.nucleusframework.fswatcher.FsWatchException
import dev.nucleusframework.fswatcher.FsWatcherConfig
import dev.nucleusframework.fswatcher.FsWatchers
import java.nio.file.Path
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/** Emits whenever something in the folders changed that the index may have to follow. */
internal fun interface FolderWatcher {
    fun changes(folders: List<String>): Flow<Unit>
}

/**
 * FSEvents on macOS, ReadDirectoryChangesW on Windows, inotify on Linux. Takes the events as they
 * come: the debouncing mode of the library wakes up all the time to look for events that have
 * settled, and [LibraryImpl] waits for that itself.
 */
internal object SystemFolderWatcher : FolderWatcher {
    private val config = FsWatcherConfig(
        backend = FsWatchBackendStrategy.NativeOnly,
        deliveryMode = FsWatchDeliveryMode.Raw,
    )

    override fun changes(folders: List<String>): Flow<Unit> = channelFlow {
        if (folders.isEmpty() || !FsWatchers.isSupported(config)) return@channelFlow
        val paths = folders.map { Path.of(it) }
        FsWatchers.create(config).use { watcher ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                watcher.events.collect { if (isRelevant(it, paths)) send(Unit) }
            }
            for (folder in paths) {
                try {
                    watcher.watch(folder, recursive = true)
                } catch (e: FsWatchException) {
                    logWarning("Can't watch $folder: ${e.message}")
                }
            }
            awaitCancellation()
        }
    }

    private fun isRelevant(event: FsWatchEvent, folders: List<Path>): Boolean = event.needsRescan || when (event) {
        is FsWatchEvent.Created -> isRelevant(event.path, event.isDirectory, folders)
        is FsWatchEvent.Modified -> isRelevant(event.path, event.isDirectory, folders)
        is FsWatchEvent.Removed -> isRelevant(event.path, event.isDirectory, folders)
        is FsWatchEvent.Moved -> isRelevant(event.from, event.isDirectory, folders) || isRelevant(event.to, event.isDirectory, folders)
        is FsWatchEvent.Other -> event.paths.any { isRelevant(it, event.isDirectory, folders) }
        is FsWatchEvent.Overflow -> true
    }

    private fun isRelevant(path: Path, isDirectory: Boolean?, folders: List<Path>): Boolean {
        val name = path.fileName?.toString() ?: return true
        val folder = folders.filter(path::startsWith).maxByOrNull { it.nameCount }
        // Apple Music writes into its library all the time.
        if ((folder?.relativize(path) ?: path.fileName).any { Host.current.isLeftOut(it.toString()) }) return false
        // What was removed may have been a folder, which null stands for.
        return isDirectory != false || isMusicFile(name) || isCoverFile(name)
    }
}

internal fun logWarning(message: String) = System.err.println("library: $message")
