package com.pixel.player.desktop.server

import com.pixel.player.desktop.engine.SongStream
import com.pixel.player.desktop.engine.StreamState
import com.pixel.player.desktop.library.ServerIndex
import com.pixel.player.desktop.library.StoredSong
import com.pixel.player.desktop.library.logWarning
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.SongFile
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlin.io.path.name
import kotlin.io.path.useDirectoryEntries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How to ask a server for a song. */
internal sealed interface SongRequest {
    class Ready(val request: HttpRequest) : SongRequest
    /** Not known yet: [SongFiles.provide] will be called. */
    data object Later : SongRequest
    /** Nothing can be asked of the server now. */
    data object None : SongRequest
}

/**
 * The songs of servers that are on this computer: downloads, which stay, and what was played, up to
 * [maxCacheBytes]. A song that plays is loaded to its end, then the one after it, so that both are
 * there when the network is not. Downloads wait for these.
 */
internal class SongFiles(
    private val index: ServerIndex,
    /** Created and owned by this class. */
    private val folder: Path,
    private val scope: CoroutineScope,
    private val maxCacheBytes: Long = 4L shl 30,
    private val request: (path: String) -> SongRequest,
    /** Whether it may work later. */
    private val onFailure: (path: String, state: StreamState) -> Boolean,
) {
    private class Loading(val stream: SongStream, var hasRequest: Boolean) {
        /** Its file has been taken, or is being taken, to where it stays. */
        var isKept = false
    }

    private val lock = Any()

    // With the lock.
    private val files = HashMap<String, StoredSong>()
    /** Downloads that are not here yet, in the order in which they were asked for. */
    private val waiting = LinkedHashMap<String, StoredSong>()
    private val streams = HashMap<String, Loading>()
    private val progress = HashMap<String, Float>()
    private val downloads = HashMap<String, Job>()
    /** Downloads that did not work. They wait for [resume]. */
    private val stuck = HashSet<String>()
    private val trackIds = HashMap<String, Long>()
    private var streamCount = 0L

    private val played = MutableStateFlow<List<String>>(emptyList())
    /** Servers of which nothing may be asked. */
    private val suspended = MutableStateFlow<Set<Long>>(emptySet())
    private val isPlayedLoading = MutableStateFlow(false)
    private val moreDownloads = Channel<Unit>(Channel.CONFLATED)

    private val mutableState = MutableStateFlow(ServerFiles())
    val state: StateFlow<ServerFiles> = mutableState.asStateFlow()

    suspend fun open() {
        val stored = index.files()
        withContext(Dispatchers.IO) {
            Files.createDirectories(folder.resolve(LOADING))
            // What was not complete when the app ended has gaps that nobody knows of any more.
            folder.resolve(LOADING).useDirectoryEntries { entries -> entries.forEach(Files::deleteIfExists) }
        }
        synchronized(lock) {
            for (song in stored) if (song.name != null) files[song.path] = song else waiting[song.path] = song
            publish()
        }
        scope.launch { loadPlayed() }
        repeat(PARALLEL_DOWNLOADS) { scope.launch { loadDownloads() } }
        moreDownloads.trySend(Unit)
    }

    // For the player

    fun isHere(path: String): Boolean = synchronized(lock) { path in files }

    /** The complete file if it is here, else one that is being loaded. Null when it can't be. */
    fun file(track: Track): SongFile? = synchronized(lock) {
        trackIds[track.path] = track.id
        storedFile(track)?.let { SongFile(it.toString()) } ?: stream(track.path, track.durationMs)?.let { SongFile(track.path, it) }
    }

    /** With the lock. */
    private fun storedFile(track: Track): Path? {
        val stored = files[track.path] ?: return null
        val file = folder.resolve(stored.name!!)
        if (Files.exists(file)) {
            val used = stored.copyWith(track.id, usedMs = System.currentTimeMillis())
            files[track.path] = used
            scope.launch { index.saveFiles(listOf(used)) }
            return file
        }
        // Somebody has tidied up.
        files.remove(track.path)
        scope.launch { index.forgetFiles(listOf(track.path)) }
        publish()
        return null
    }

    /** With the lock. */
    private fun stream(path: String, durationMs: Long): SongStream? {
        // Also one whose file is gone: it is still open.
        streams[path]?.let { return it.stream }
        val request = request(path)
        if (request == SongRequest.None) return null
        val file = folder.resolve(LOADING).resolve("${++streamCount}-${nameOf(path)}")
        val ready = (request as? SongRequest.Ready)?.request
        return SongStream(file, ready, durationMs).also { streams[path] = Loading(it, hasRequest = ready != null) }
    }

    /** Songs were opened before it was known how to ask for them. Now it is, or it is known that they can't be had. */
    fun provide(serverId: Long) {
        synchronized(lock) {
            for ((path, loading) in streams.filter { (path, loading) -> !loading.hasRequest && ServerPath.serverOf(path) == serverId }) {
                val request = request(path)
                if (request is SongRequest.Ready) {
                    loading.stream.provide(request.request)
                    loading.hasRequest = true
                } else if (request == SongRequest.None) {
                    // What waits for it in the engine fails.
                    loading.stream.suspend(true)
                    loading.stream.close()
                    delete(loading.stream.file)
                    streams.remove(path)
                }
            }
        }
        moreDownloads.trySend(Unit)
    }

    /** What plays and what comes next. */
    fun use(paths: List<String>) {
        played.value = paths
    }

    /** Stops what is loaded from a server, or goes on with it. Downloads wait until then. */
    fun suspend(serverId: Long, isSuspended: Boolean) {
        synchronized(lock) {
            suspended.update { if (isSuspended) it + serverId else it - serverId }
            for ((path, loading) in streams) if (ServerPath.serverOf(path) == serverId) loading.stream.suspend(isSuspended)
            if (isSuspended) for ((path, job) in downloads) if (ServerPath.serverOf(path) == serverId) job.cancel()
        }
        if (!isSuspended) resume()
    }

    /** With the lock. */
    private fun isSuspended(path: String) = ServerPath.serverOf(path) in suspended.value

    private suspend fun loadPlayed(): Unit = combine(played, suspended, ::Pair).collectLatest { (paths) ->
        closeUnused(paths)
        try {
            for (path in paths) {
                val stream = synchronized(lock) { streams[path]?.takeIf { path !in files && !isSuspended(path) }?.stream } ?: continue
                isPlayedLoading.value = true
                load(path, stream, isDownload = false)
            }
        } finally {
            isPlayedLoading.value = false
        }
    }

    private fun closeUnused(used: List<String>) = synchronized(lock) {
        val unused = streams.filter { (path) -> path !in used && path !in downloads }
        for ((path, loading) in unused) {
            loading.stream.close()
            if (!loading.isKept) delete(loading.stream.file)
            streams.remove(path)
        }
    }

    /** Loads [path] to its end and keeps it. False if that did not work. */
    private suspend fun load(path: String, stream: SongStream, isDownload: Boolean): Boolean {
        stream.load()
        var isOver = false
        try {
            var state = stream.state()
            while (!state.isFinal) {
                if (isDownload && state.size > 0) setProgress(path, state.loaded.toFloat() / state.size)
                state = stream.await(state.loaded, step = (state.size / PROGRESS_STEPS).coerceAtLeast(MIN_STEP))
            }
            isOver = true
            if (state.status == StreamState.Status.Complete) {
                withContext(NonCancellable) { keep(path, stream.file, state.loaded, isDownload) }
                return true
            }
            // It was stopped here, which says nothing about the server.
            if (synchronized(lock) { isSuspended(path) || streams[path]?.stream !== stream }) return false
            val isWorthWaiting = onFailure(path, state)
            synchronized(lock) {
                progress.remove(path)
                if (isWorthWaiting) stuck += path else waiting.remove(path)
                publish()
            }
            if (!isWorthWaiting) index.forgetFiles(listOf(path))
            return false
        } finally {
            if (!isOver && isDownload) synchronized(lock) {
                progress.remove(path)
                publish()
            }
            // The engine still gets what it asks for, and so does a download of the same song.
            val isShared = synchronized(lock) { if (isDownload) path in played.value else path in downloads }
            if (!isOver && !isShared) stream.unload()
        }
    }

    private suspend fun keep(path: String, file: Path, size: Long, isDownload: Boolean) {
        val name = nameOf(path)
        synchronized(lock) {
            val loading = streams[path]
            if (loading == null || loading.isKept) return
            loading.isKept = true
        }
        try {
            withContext(Dispatchers.IO) { Files.move(file, folder.resolve(name), REPLACE_EXISTING) }
        } catch (e: IOException) {
            logWarning("A song could not be kept: $e")
            // It would fail again at once.
            synchronized(lock) {
                streams[path]?.isKept = false
                progress.remove(path)
                if (path in waiting) stuck += path
                publish()
            }
            return
        }
        val stored = synchronized(lock) {
            val isWanted = isDownload || waiting.remove(path) != null
            waiting.remove(path)
            progress.remove(path)
            StoredSong(path, trackIds[path], name, size, isWanted, System.currentTimeMillis()).also {
                files[path] = it
                publish()
            }
        }
        index.saveFiles(listOf(stored))
        makeRoom()
    }

    private suspend fun makeRoom() {
        val old = synchronized(lock) {
            val cached = files.values.filter { !it.isDownload }.sortedBy { it.usedMs }
            var excess = cached.sumOf { it.size } - maxCacheBytes
            cached.filter { it.path !in played.value }.takeWhile { song -> (excess > 0).also { excess -= song.size } }.map { it.path }
        }
        if (old.isNotEmpty()) forget(old)
    }

    // Downloads

    suspend fun download(tracks: List<Track>) {
        val changed = synchronized(lock) {
            tracks.mapNotNull { track ->
                trackIds[track.path] = track.id
                val known = files[track.path]
                when {
                    known?.isDownload == true || track.path in waiting -> null
                    known != null -> known.copyWith(track.id, isDownload = true).also { files[track.path] = it }
                    else -> StoredSong(track.path, track.id, null, 0, isDownload = true, usedMs = 0).also { waiting[track.path] = it }
                }
            }.also { publish() }
        }
        index.saveFiles(changed)
        resume()
    }

    /** After the server could not be reached for a while. */
    fun resume() {
        synchronized(lock) { stuck.clear() }
        moreDownloads.trySend(Unit)
    }

    private suspend fun loadDownloads() {
        for (signal in moreDownloads) {
            while (true) {
                isPlayedLoading.first { !it }
                val job = synchronized(lock, ::nextDownload) ?: break
                // There may be enough for the other one too.
                moreDownloads.trySend(Unit)
                job.join()
                synchronized(lock) { downloads.values.remove(job) }
                closeUnused(played.value)
            }
        }
    }

    /** With the lock. */
    private fun nextDownload(): Job? = waiting.keys.firstNotNullOfOrNull { path ->
        if (path in stuck || path in downloads || isSuspended(path)) return@firstNotNullOfOrNull null
        if (request(path) !is SongRequest.Ready) return@firstNotNullOfOrNull null
        val stream = stream(path, durationMs = 0) ?: return@firstNotNullOfOrNull null
        scope.launch { load(path, stream, isDownload = true) }.also { downloads[path] = it }
    }

    private fun setProgress(path: String, value: Float) = synchronized(lock) {
        progress[path] = value
        publish()
    }

    // Forgetting

    suspend fun remove(paths: Collection<String>) {
        synchronized(lock) { paths.mapNotNull { waiting.remove(it); downloads[it] } }.forEach { it.cancel() }
        forget(paths)
    }

    /** What plays goes on: its file is open. */
    suspend fun forget(paths: Collection<String>) {
        val names = synchronized(lock) { paths.mapNotNull { files.remove(it)?.name }.also { publish() } }
        withContext(Dispatchers.IO) { names.forEach { delete(folder.resolve(it)) } }
        index.forgetFiles(paths)
    }

    /** The server has other files for these songs. Those that were downloaded are downloaded again. */
    suspend fun replace(paths: Collection<String>) {
        val downloaded = synchronized(lock) {
            // One that is half here would go on with the new file.
            for (path in paths) downloads[path]?.cancel()
            paths.mapNotNull(files::get).filter { it.isDownload }.map { StoredSong(it.path, it.trackId, null, 0, isDownload = true, usedMs = 0) }
        }
        forget(paths - synchronized(lock) { waiting.keys.toSet() })
        index.saveFiles(downloaded)
        synchronized(lock) {
            downloaded.associateByTo(waiting) { it.path }
            publish()
        }
        resume()
    }

    /** How many downloads of the server are here, and their bytes. */
    fun downloadsOf(serverId: Long): Pair<Int, Long> = synchronized(lock) {
        val downloads = files.values.filter { it.isDownload && ServerPath.serverOf(it.path) == serverId }
        downloads.size to downloads.sumOf { it.size }
    }

    suspend fun forgetServer(id: Long) {
        val paths = synchronized(lock) { (files.keys + waiting.keys).filter { ServerPath.serverOf(it) == id } }
        remove(paths)
        synchronized(lock) { trackIds.keys.removeIf { ServerPath.serverOf(it) == id } }
    }

    /** The ids of songs may have changed. */
    suspend fun refresh() {
        val stored = index.files()
        synchronized(lock) {
            for (song in stored) if (song.trackId != null) trackIds[song.path] = song.trackId
            publish()
        }
    }

    fun close() = synchronized(lock) {
        for (loading in streams.values) loading.stream.close()
        streams.clear()
    }

    /** With the lock. */
    private fun publish() {
        fun id(song: StoredSong) = trackIds[song.path] ?: song.trackId
        val (downloaded, cached) = files.values.partition { it.isDownload }
        mutableState.value = ServerFiles(
            downloaded = downloaded.mapNotNullTo(HashSet(), ::id),
            cached = cached.mapNotNullTo(HashSet(), ::id),
            loading = waiting.values.mapNotNull { song -> id(song)?.let { it to (progress[song.path] ?: 0f) } }.toMap(),
        )
    }

    private fun StoredSong.copyWith(trackId: Long?, usedMs: Long = this.usedMs, isDownload: Boolean = this.isDownload) =
        StoredSong(path, trackId, name, size, isDownload, usedMs)

    private fun delete(file: Path) {
        try {
            Files.deleteIfExists(file)
        } catch (e: IOException) {
            logWarning("Can't delete ${file.name}: $e")
        }
    }

    private companion object {
        const val LOADING = "loading"
        const val PARALLEL_DOWNLOADS = 2
        const val PROGRESS_STEPS = 20
        const val MIN_STEP = 256L shl 10

        fun nameOf(path: String): String =
            MessageDigest.getInstance("SHA-256").digest(path.encodeToByteArray()).toHexString().take(32)
    }
}
