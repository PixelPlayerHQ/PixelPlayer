package com.pixel.player.desktop.library

import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.engine.ProbeResult
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Brings the index in line with the files. May be cancelled at any time: what was read is kept. */
internal class LibraryScanner(
    private val index: LibraryIndex,
    private val probe: MediaProbe,
    private val onProgress: (ScanProgress) -> Unit,
    /** Called at most about once a second, with the ids of songs that changed or went away. */
    private val onChange: suspend (trackIds: Collection<Long>) -> Unit,
) {
    private class Reading(val file: FoundFile, val known: KnownFile?, val isMove: Boolean, val addedMs: Long)

    suspend fun scan() {
        val folders = index.folders()
        val found = withContext(Dispatchers.IO) { find(folders) { ensureActive() } }
        val known = index.knownFiles().associateBy { it.path }
        val readings = ArrayList<Reading>()
        val changes = ArrayList<ScanChange>()
        val added = ArrayList<Pair<FoundFile, Boolean>>()
        val seen = HashSet<String>()
        for (result in found) {
            for (file in result.files.files) {
                // Folders that lie in each other show the same file twice.
                if (!seen.add(file.path)) continue
                val before = known[file.path]
                when {
                    before == null -> added += file to result.isNewFolder
                    before.size != file.size || before.modifiedNs != file.modifiedNs ->
                        readings += Reading(file, before, isMove = false, addedMs = System.currentTimeMillis())
                    before.id != null && before.coverStamp != file.coverStamp ->
                        changes += ScanChange.FolderCover(before.id, file)
                }
            }
        }

        val gone = known.values.filter { file ->
            file.path !in seen && found.none { it.files.couldNotRead(file.path) }
        }
        val moved = movedFiles(gone, added.map { it.first })
        val now = System.currentTimeMillis()
        for ((file, isInNewFolder) in added) {
            // In a folder that is scanned for the first time nothing was added just now.
            val addedMs = if (isInNewFolder) minOf(file.createdMs, now) else now
            val before = moved[file]
            readings += Reading(file, before, isMove = before != null, addedMs)
        }
        val keptForMove = moved.values.toSet()
        gone.filter { it !in keptForMove }.mapTo(changes) { ScanChange.Gone(it.path) }

        if (changes.isNotEmpty()) {
            index.apply(changes)
            val changedCovers = changes.filterIsInstance<ScanChange.FolderCover>().map { it.id }
            onChange(changedCovers + gone.mapNotNull { it.id })
        }
        if (readings.isNotEmpty()) readAll(readings)
        index.setScanned(found.filter { it.isNewFolder && it.files.unreadable.isEmpty() }.map { it.folder })
    }

    private class FolderResult(val folder: String, val isNewFolder: Boolean, val files: FoundFiles)

    /** The innermost folder first, because its songs follow its state and not that of the outer one. */
    private fun find(folders: List<MusicFolder>, checkActive: () -> Unit): List<FolderResult> = folders
        .sortedByDescending { it.path.length }
        .map { FolderResult(it.path, !it.isScanned, findMusic(it.path, checkActive)) }

    /**
     * Which of the new files is which of the missing ones. Only where size and modification time to
     * the nanosecond fit exactly one of each; [read] compares the length of the song as well.
     */
    private fun movedFiles(gone: List<KnownFile>, added: List<FoundFile>): Map<FoundFile, KnownFile> {
        if (gone.isEmpty() || added.isEmpty()) return emptyMap()
        val missing = gone.filter { it.id != null }.groupBy { it.size to it.modifiedNs }
        return added.groupBy { it.size to it.modifiedNs }.entries.mapNotNull { (stamp, files) ->
            val before = missing[stamp]?.singleOrNull()
            val file = files.singleOrNull()
            if (before != null && file != null) file to before else null
        }.toMap()
    }

    private suspend fun readAll(readings: List<Reading>) = coroutineScope {
        val results = Channel<List<ScanChange>>(BATCH_SIZE)
        val next = AtomicInteger()
        val readers = List(READERS) {
            launch(Dispatchers.IO) {
                while (true) {
                    val reading = readings.getOrNull(next.getAndIncrement()) ?: break
                    results.send(read(reading))
                }
            }
        }
        launch {
            readers.joinAll()
            results.close()
        }

        var done = 0
        onProgress(ScanProgress(0, readings.size))
        val batch = ArrayList<ScanChange>()
        val unreported = ArrayList<Long>()
        var progressAt = TimeSource.Monotonic.markNow()
        var changeAt = progressAt
        for (changes in results) {
            batch += changes
            changes.mapNotNullTo(unreported) { (it as? ScanChange.Song)?.id }
            done++
            if (progressAt.elapsedNow() >= PROGRESS_INTERVAL) {
                onProgress(ScanProgress(done, readings.size))
                progressAt = TimeSource.Monotonic.markNow()
            }
            if (batch.size >= BATCH_SIZE) {
                index.apply(batch)
                batch.clear()
                if (changeAt.elapsedNow() >= CHANGE_INTERVAL) {
                    onChange(unreported)
                    unreported.clear()
                    changeAt = TimeSource.Monotonic.markNow()
                }
            }
        }
        index.apply(batch)
        onChange(unreported)
    }

    private fun read(reading: Reading): List<ScanChange> {
        val file = reading.file
        val result = probe(file.path)
        // Nothing is known about a file on a drive that is gone by now. The next scan reads it.
        if (result == null && !canRead(file.path)) return emptyList()
        val before = reading.known
        val isSameSong = before?.id != null && (!reading.isMove || result?.durationMs == before.durationMs)
        return buildList {
            if (reading.isMove && !isSameSong && before != null) add(ScanChange.Gone(before.path))
            if (result == null) {
                add(ScanChange.NoMusic(file))
            } else {
                val tags = readTrackTags(Path.of(file.path), result.tags)
                add(ScanChange.Song(if (isSameSong) before.id else null, file, result, tags, reading.addedMs))
            }
        }
    }

    /** A file the native code can't cope with must not keep the others out of the library. */
    private fun probe(path: String): ProbeResult? = try {
        probe.probe(path)
    } catch (e: Exception) {
        logWarning("Can't read $path: $e")
        null
    }

    private fun canRead(path: String): Boolean = try {
        Files.newInputStream(Path.of(path)).use { it.read() }
        true
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val READERS = 4
        const val BATCH_SIZE = 64
        val PROGRESS_INTERVAL = 100.milliseconds
        val CHANGE_INTERVAL = 1.seconds
    }
}
