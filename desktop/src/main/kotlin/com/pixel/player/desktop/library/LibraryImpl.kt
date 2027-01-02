package com.pixel.player.desktop.library

import androidx.sqlite.SQLiteException
import com.pixel.player.data.model.Lyrics
import com.pixel.player.desktop.StartTrace
import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Artist
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Http
import com.pixel.player.desktop.server.Keychain
import com.pixel.player.desktop.server.Secrets
import com.pixel.player.desktop.server.ServerPath
import com.pixel.player.desktop.server.Servers
import com.pixel.player.desktop.server.ServersImpl
import com.pixel.player.desktop.server.SystemHttp
import com.pixel.player.desktop.server.isOnServer
import com.pixel.player.utils.EmbeddedLyricsInspector
import com.pixel.player.utils.LyricsUtils
import com.pixel.player.utils.decodeTextFile
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The library with its index and scaled covers in [directory], which it creates and owns.
 *
 * A folder that can't be read keeps its songs, because it may be on a drive that is not connected.
 * What changed while the app was closed is found by the scan at the start.
 */
class LibraryImpl internal constructor(
    directory: Path,
    private val probe: MediaProbe,
    private val watcher: FolderWatcher,
    private val settleTime: Duration,
    http: Http = SystemHttp,
    secrets: Secrets = Keychain(),
    reconnectTime: Duration = 5.seconds,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** How long [close] waits for a drive that does not answer. */
    private val closePatience: Duration = 5.seconds,
) : Library, AutoCloseable {

    constructor(directory: Path, probe: MediaProbe) : this(directory, probe, SystemFolderWatcher, 1500.milliseconds)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val index = LibraryIndex(directory.resolve("library.db"))
    internal val serversImpl = ServersImpl(index, http, secrets, directory.resolve("songs"), scope, ::showServerChange, ::showSource, reconnectTime)
    override val servers: Servers get() = serversImpl
    private val coversImpl = CoversImpl(index, probe, directory.resolve("covers"), askServer = serversImpl::cover)
    private val scanner = LibraryScanner(index, probe, ::showProgress, ::showChange)

    private val scanRequests = Channel<Unit>(Channel.CONFLATED)
    private val readBrokenAgain = AtomicBoolean()

    /** A new list each time it is set, so that the same folders are watched anew after [rescan]. */
    private class Watched(val folders: List<String>)
    private val watched = MutableStateFlow<Watched?>(null)

    @Volatile
    private var currentScan: Job? = null

    /** The index and the state change to another source together. */
    private val sourceLock = Mutex()

    private val mutableState = MutableStateFlow(LibraryState())
    override val state: StateFlow<LibraryState> = mutableState.asStateFlow()

    val covers: Covers get() = coversImpl

    private val playlistsImpl = PlaylistsImpl(index)
    override val playlists: Playlists get() = playlistsImpl

    init {
        scope.launch {
            val source = serversImpl.open(index.servers.shown())
            index.source = source
            val folders = index.folders().map { it.path }
            val count = index.trackCount()
            val favorites = index.favorites()
            playlistsImpl.open()
            watched.value = Watched(folders)
            mutableState.update { it.copy(source = source, folders = folders, trackCount = count, favorites = favorites, isReady = true) }
            StartTrace.mark("library")
            serversImpl.start(source)
            scanRequests.trySend(Unit)
            for (request in scanRequests) {
                val scan = launch { scan() }
                currentScan = scan
                scan.join()
            }
        }
        scope.launch { followChanges() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun followChanges() {
        watched.filterNotNull().flatMapLatest { watcher.changes(it.folders) }.conflate().collect {
            // Copying an album makes many events. What comes in meanwhile is one more.
            delay(settleTime)
            scanRequests.trySend(Unit)
        }
    }

    override fun addFolder(path: String) = changeFolders {
        // FSEvents and the walk both need the real path, and links in the folder are not followed.
        val folder = try {
            Path.of(path).toRealPath().invariantSeparatorsPathString
        } catch (e: IOException) {
            logWarning("Can't open $path: $e")
            return@changeFolders
        }
        index.addFolder(folder)
    }

    override fun removeFolder(path: String) = changeFolders { index.removeFolder(path) }

    override suspend fun unreadableFolders(): Set<String> = withContext(Dispatchers.IO) {
        state.value.folders.filterNotTo(HashSet(), ::canReadFolder)
    }

    override fun rescan() = changeFolders { readBrokenAgain.set(true) }

    /** What was read at the start must not take the place of a change that came meanwhile. */
    private suspend fun awaitReady() = state.first { it.isReady }

    private fun changeFolders(change: suspend () -> Unit) {
        scope.launch {
            awaitReady()
            change()
            val folders = index.folders().map { it.path }
            mutableState.update { it.copy(folders = folders) }
            watched.value = Watched(folders)
            // A running scan still works on the old folders.
            currentScan?.cancel()
            scanRequests.trySend(Unit)
        }
    }

    private suspend fun scan() {
        val before = state.value.revision
        try {
            if (readBrokenAgain.getAndSet(false)) index.forgetNoMusic()
            scanner.scan()
            if (state.value.revision != before) coversImpl.deleteUnused()
        } catch (e: SQLiteException) {
            // A full disk, most likely. The next change or start of the app tries again.
            logWarning("The scan stopped: $e")
        } finally {
            mutableState.update { it.copy(scan = null) }
        }
    }

    private fun showProgress(progress: ScanProgress) = mutableState.update { it.copy(scan = progress) }

    private suspend fun showChange(trackIds: Collection<Long>) {
        coversImpl.forget(trackIds)
        val count = index.trackCount()
        val favorites = index.favorites()
        mutableState.update { it.copy(trackCount = count, favorites = favorites, revision = it.revision + 1) }
        playlistsImpl.refresh()
    }

    private suspend fun showServerChange(trackIds: Collection<Long>) {
        showChange(trackIds)
        serversImpl.refresh()
    }

    /** Everything that is shown is about [source] from now on. */
    private suspend fun showSource(source: Long) {
        awaitReady()
        sourceLock.withLock {
            if (source == index.source) return
            index.servers.setShown(source)
            index.source = source
            val count = index.trackCount()
            mutableState.update { it.copy(source = source, trackCount = count, revision = it.revision + 1) }
            playlistsImpl.refresh()
        }
    }

    override suspend fun tracks(query: String, sort: TrackSort, filter: TrackFilter): List<Track> =
        index.tracks(query, sort, filter)

    override suspend fun folder(path: String?): FolderContent {
        val source = index.source
        if (source != 0L) return index.serverFolder(path ?: ServerPath.of(source, ""))
        val paths = if (path == null) state.value.folders else listOf(path)
        val tracks = paths.map { it to index.tracks("", TrackSort(), TrackFilter.InFolder(it)) }
        // One dispatcher for both: looking at the folder may have to wait for a slow drive.
        return withContext(Dispatchers.IO) {
            if (path == null) FolderContent.ofRoots(tracks) else FolderContent.of(path, tracks.single().second, Files.isReadable(Path.of(path)))
        }
    }

    override suspend fun albums(query: String): List<Album> = index.albums(query)
    override suspend fun artists(query: String): List<Artist> = index.artists(query)
    override suspend fun track(id: Long): Track? = index.track(id)

    override suspend fun setFavorite(trackId: Long, favorite: Boolean) {
        index.setFavorite(trackId, favorite)
        mutableState.update { it.copy(favorites = if (favorite) it.favorites + trackId else it.favorites - trackId) }
        val path = index.track(trackId)?.path ?: return
        if (ServerPath.serverOf(path) != 0L) serversImpl.setFavorite(path, favorite)
    }

    override suspend fun lyrics(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        if (track.isOnServer) {
            serversImpl.lyrics(track) ?: serversImpl.fileOf(track)?.let(::lyricsInTags)
        } else {
            lyricsFile(track.path) ?: lyricsInTags(track.path)
        }
    }

    private fun lyricsFile(songPath: String): Lyrics? = LYRICS_EXTENSIONS.firstNotNullOfOrNull { extension ->
        val file = Path.of("${songPath.substringBeforeLast('.')}.$extension")
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_LYRICS_BYTES) return@firstNotNullOfOrNull null
            Files.readAllBytes(file).decodeTextFile()?.let(LyricsUtils::parseLyrics)
                ?.takeIf { !it.synced.isNullOrEmpty() || !it.plain.isNullOrEmpty() }
        } catch (e: IOException) {
            logWarning("Can't read $file: $e")
            null
        }
    }

    private fun lyricsInTags(songPath: String): Lyrics? {
        val tags = probe.probe(songPath)?.tags ?: return null
        val fields = tags.filterKeys(EmbeddedLyricsInspector::isLyricsKey).mapValues { arrayOf(it.value) }
        return (EmbeddedLyricsInspector.inspect(fields) as? EmbeddedLyricsInspector.Result.Usable)?.lyrics
    }

    /**
     * Stops a scan after the files it is reading now, and leaves it behind when that takes longer than
     * [closePatience]: cancelled, it does not come back to the index. Nothing may be called afterwards.
     */
    override fun close() {
        val work = scope.coroutineContext.job
        work.cancel()
        runBlocking { withTimeoutOrNull(closePatience) { work.join() } }
        serversImpl.close()
        coversImpl.clearMemory()
        index.close()
    }

    private companion object {
        val LYRICS_EXTENSIONS = listOf("ttml", "lrc")
        const val MAX_LYRICS_BYTES = 1L shl 20
    }
}
