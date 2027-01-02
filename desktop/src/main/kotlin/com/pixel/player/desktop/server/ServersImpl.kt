package com.pixel.player.desktop.server

import com.pixel.player.data.model.Lyrics
import com.pixel.player.desktop.engine.ProbeResult
import com.pixel.player.desktop.engine.StreamFailure
import com.pixel.player.desktop.engine.StreamState
import com.pixel.player.desktop.library.FoundFile
import com.pixel.player.desktop.library.KnownSong
import com.pixel.player.desktop.library.LibraryIndex
import com.pixel.player.desktop.library.Message
import com.pixel.player.desktop.library.ScanChange
import com.pixel.player.desktop.library.coverKey
import com.pixel.player.desktop.library.stableHash
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.SongFile
import com.pixel.player.desktop.player.SongSource
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class ServersImpl(
    private val index: LibraryIndex,
    private val http: Http,
    private val secrets: Secrets,
    folder: Path,
    private val scope: CoroutineScope,
    /** The songs with these ids changed or went away. */
    private val onChange: suspend (trackIds: Collection<Long>) -> Unit,
    private val onSelect: suspend (source: Long) -> Unit,
    /** How soon a server that did not answer is asked again. Then it takes longer each time. */
    private val reconnectTime: Duration,
) : Servers, SongSource {
    private val servers = index.servers
    private val accounts = ConcurrentHashMap<Long, Account>()
    private val songFiles = SongFiles(servers, folder, scope, request = ::requestFor, onFailure = ::onStreamFailure)
    private val coverLoads = Semaphore(PARALLEL_COVERS)

    /** Goes up with every favorite that is set here, so that an older answer of a server does not undo it. */
    private val favoriteChanges = AtomicInteger()

    /** Until then the library still decides which source it shows, and would undo a choice. */
    private val isStarted = CompletableDeferred<Unit>()

    private val mutableState = MutableStateFlow(ServersState())
    override val state: StateFlow<ServersState> = mutableState.asStateFlow()
    override val files: StateFlow<ServerFiles> get() = songFiles.state

    /** A server and the connection to it. */
    private inner class Account(@Volatile var server: Server) {
        private val opening = Mutex()
        val sending = Mutex()
        var syncing: Job? = null
        var reconnecting: Job? = null
        var resending: Job? = null

        @Volatile
        var client: ServerClient? = null
            private set

        suspend fun client(): ServerClient = client ?: opening.withLock {
            client ?: open(withContext(Dispatchers.IO) { secrets.load(server.account) } ?: throw ServerException(ServerProblem.PasswordNotKept))
        }

        fun open(secret: String): ServerClient = server.client(http, secret) { details ->
            server = server.copy(details = details)
            setStatus(server.id) { it.copy(server = server) }
            scope.launch { servers.update(server) }
        }.also {
            client = it
            songFiles.provide(server.id)
        }

        /** Asks the server, and learns from it whether it can be reached. */
        suspend fun <T> ask(question: suspend (ServerClient) -> T): T {
            if (state.value[server.id]?.isOffline == true) throw ServerException(ServerProblem.Offline)
            try {
                return question(client()).also { setProblem(server.id, null) }
            } catch (e: ServerException) {
                if (e.problem.isAboutServer) setProblem(server.id, e.problem)
                throw e
            }
        }
    }

    private val ServerProblem.isAboutServer: Boolean
        get() = if (this is ServerProblem.Failed) status >= 500 else this !is ServerProblem.NotA

    private fun setStatus(id: Long, change: (ServerStatus) -> ServerStatus) =
        mutableState.update { state -> state.copy(all = state.all.map { if (it.server.id == id) change(it) else it }) }

    private fun setProblem(id: Long, problem: ServerProblem?) {
        val before = state.value[id]?.problem
        if (before == problem) return
        setStatus(id) { it.copy(problem = problem) }
        if (problem == null) songFiles.resume() else if (problem.isPassing) reconnect(id)
    }

    /** Asks once in a while until the server answers, then catches up with it. */
    private fun reconnect(id: Long) {
        val account = accounts[id] ?: return
        synchronized(account) {
            if (account.reconnecting?.isActive == true) return
            account.reconnecting = scope.launch {
                var pause = reconnectTime
                while (true) {
                    delay(pause)
                    val status = state.value[id] ?: return@launch
                    if (status.isOffline || status.problem?.isPassing != true) return@launch
                    try {
                        account.ask { it.ping() }
                        break
                    } catch (_: ServerException) {
                        pause = minOf(pause * 2, MAX_RECONNECT_TIME)
                    }
                }
                sync(id)
            }
        }
    }

    /** Reads what is known. [source] is the server that was shown last; the one that is still there comes back. */
    suspend fun open(source: Long): Long {
        val stored = servers.servers()
        stored.forEach { accounts[it.server.id] = Account(it.server) }
        mutableState.value = ServersState(stored.map { ServerStatus(it.server, it.isOffline, songCount = it.songCount, syncedAtMs = it.syncedMs) })
        for (server in stored) if (server.isOffline) songFiles.suspend(server.server.id, true)
        songFiles.open()
        // The player needs them at once when a song is chosen.
        scope.launch {
            for (account in accounts.values) try {
                account.client()
            } catch (e: ServerException) {
                setProblem(account.server.id, e.problem)
                songFiles.provide(account.server.id)
            }
            songFiles.resume()
        }
        return source.takeIf(accounts::containsKey) ?: 0
    }

    /** The library shows [source], and another one may be chosen from now on. */
    fun start(source: Long) {
        isStarted.complete(Unit)
        if (source != 0L) sync(source)
    }

    // Accounts

    override suspend fun test(login: ServerLogin, replacing: Long): TestedLogin {
        val tested = TestedLogin(login, signIn(http, login))
        if (isKnown(tested.signedIn.server, besides = replacing)) {
            discard(tested)
            throw ServerException(ServerProblem.Duplicate)
        }
        return tested
    }

    override fun discard(tested: TestedLogin) = signOut(tested.signedIn.run { server.client(http, secret) {} })

    private fun signOut(client: ServerClient) {
        scope.launch {
            try {
                client.signOut()
            } catch (_: ServerException) {
                // The session stays on the server, where its list of devices shows it.
            }
        }
    }

    override suspend fun add(tested: TestedLogin) {
        isStarted.await()
        val (server, secret) = tested.signedIn
        if (isKnown(server)) throw ServerException(ServerProblem.Duplicate)
        selectNow(keep(server, secret))
    }

    private suspend fun keep(server: Server, secret: String): Long {
        store(server, secret)
        val added = server.copy(id = servers.add(server))
        accounts[added.id] = Account(added).apply { open(secret) }
        mutableState.update { it.copy(all = it.all + ServerStatus(added)) }
        return added.id
    }

    override suspend fun change(id: Long, tested: TestedLogin, mayLose: Boolean): ServerLoss? {
        val account = accounts[id] ?: return null
        val (server, secret) = tested.signedIn
        if (isKnown(server, besides = id)) throw ServerException(ServerProblem.Duplicate)
        if (!isSameAccount(account.server, tested.signedIn)) {
            if (!mayLose) lossOf(id)?.let { return it }
            replace(account.server, server, secret)
            return null
        }
        store(account.server, secret)
        account.syncing?.cancelAndJoin()
        account.client?.let(::signOut)
        account.server = account.server.copy(url = server.url, userName = server.userName, details = server.details)
        account.open(secret)
        servers.update(account.server)
        setStatus(id) { it.copy(server = account.server, problem = null) }
        sync(id)
        return null
    }

    private suspend fun lossOf(id: Long): ServerLoss? {
        val (downloads, bytes) = songFiles.downloadsOf(id)
        val favorites = servers.messages(id).count { it.kind == Message.Kind.Favorite }
        return if (downloads > 0 || favorites > 0) ServerLoss(downloads, bytes, favorites) else null
    }

    /** Hearts, plays and downloads of one person are nothing for the account of another. */
    private suspend fun replace(old: Server, new: Server, secret: String) {
        val hasOwnName = old.name != ServerAddress.hostOf(old.url)
        val wasShown = index.source == old.id
        val id = keep(if (hasOwnName) new.copy(name = old.name) else new, secret)
        if (wasShown) selectNow(id) else sync(id)
        remove(old.id)
    }

    /** Whether what is known of [old] is also true for [new], which has signed in. */
    private suspend fun isSameAccount(old: Server, new: SignedIn): Boolean {
        // Jellyfin makes up an id for each of its users that no other server has.
        if (old.kind == ServerKind.Jellyfin) return old.details.userId == new.server.details.userId
        if (!old.userName.equals(new.server.userName, ignoreCase = true)) return false
        if (old.url == new.server.url) return true
        // Subsonic has nothing of the kind, but a server that moved still has its songs under their ids.
        val titles = servers.sampleTitles(old.id, SAMPLE_SONGS)
        val client = SubsonicClient(http, new.server, new.secret)
        val found = titles.count { (path, title) -> client.titleOf(ServerPath.songOf(path)) == title }
        // Some may have changed since they were read.
        return found > 0 && found >= titles.size * 3 / 4
    }

    private fun isKnown(server: Server, besides: Long = 0) = accounts.values.any { it.server.id != besides && it.server.isSameAs(server) }

    private fun Server.isSameAs(other: Server) = kind == other.kind && url == other.url && userName.equals(other.userName, ignoreCase = true)

    private suspend fun store(server: Server, secret: String) {
        val label = "PixelPlayer: ${server.userName} on ${ServerAddress.hostOf(server.url)}"
        val isStored = withContext(Dispatchers.IO) { secrets.store(server.account, label, secret) }
        if (!isStored) throw ServerException(ServerProblem.PasswordNotKept)
    }

    override fun rename(id: Long, name: String) {
        val account = accounts[id] ?: return
        account.server = account.server.copy(name = name.trim().ifEmpty { ServerAddress.hostOf(account.server.url) })
        setStatus(id) { it.copy(server = account.server) }
        scope.launch { servers.update(account.server) }
    }

    override fun remove(id: Long) {
        val account = accounts.remove(id) ?: return
        mutableState.update { state -> state.copy(all = state.all.filter { it.server.id != id }) }
        scope.launch {
            withContext(NonCancellable) {
                account.reconnecting?.cancel()
                account.resending?.cancel()
                account.syncing?.cancelAndJoin()
                if (index.source == id) onSelect(0)
                account.client?.let(::signOut)
                withContext(Dispatchers.IO) { secrets.remove(account.server.account) }
                val songs = servers.songs(id).values.map { it.id }
                songFiles.forgetServer(id)
                servers.remove(id)
                onChange(songs)
            }
        }
    }

    override fun select(id: Long) {
        // Undispatched, so that the last of several choices wins.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isStarted.await()
            if (id == 0L || accounts.containsKey(id)) selectNow(id)
        }
    }

    private suspend fun selectNow(id: Long) {
        onSelect(id)
        val status = state.value[id] ?: return
        if (System.currentTimeMillis() - status.syncedAtMs > FRESH.inWholeMilliseconds || status.problem != null) sync(id)
    }

    override fun setOffline(id: Long, isOffline: Boolean) {
        val account = accounts[id] ?: return
        setStatus(id) { it.copy(isOffline = isOffline, problem = null) }
        songFiles.suspend(id, isOffline)
        scope.launch {
            servers.setOffline(id, isOffline)
            if (isOffline) account.syncing?.cancel() else sync(id)
        }
    }

    // Reading

    override fun sync(id: Long) {
        val account = accounts[id] ?: return
        synchronized(account) {
            if (account.syncing?.isActive == true) return
            val last = account.syncing
            account.syncing = scope.launch {
                // One that was cancelled may still be writing.
                withContext(NonCancellable) { last?.join() }
                synchronize(account)
            }
        }
    }

    /** Returns when the reading that runs now, if any, is over. */
    internal suspend fun awaitSync(id: Long) {
        accounts[id]?.syncing?.join()
    }

    private suspend fun synchronize(account: Account) {
        val id = account.server.id
        setStatus(id) { it.copy(sync = ServerSync()) }
        try {
            if (!send(account)) sendLater(account)
            val songs = account.ask { readSongs(account, it, servers.servers().firstOrNull { stored -> stored.server.id == id }?.mark) }
            account.ask { readFavorites(id, it, songs.isComplete) }
            account.ask { readPlaylists(id, it, songs.isComplete) }
            // What is missing may be back soon, so the next time does not wait and looks at everything.
            if (songs.isComplete) {
                val now = System.currentTimeMillis()
                servers.setSynced(id, songs.mark, now)
                setStatus(id) { it.copy(syncedAtMs = now) }
            }
            onChange(emptyList())
        } catch (_: ServerException) {
            // The state tells it. What was read stays.
        } finally {
            withContext(NonCancellable) {
                val count = servers.songCount(id)
                setStatus(id) { it.copy(sync = null, songCount = count) }
            }
        }
    }

    /** [mark] is for the next time. Unless it [isComplete], nothing of the server may be taken for gone. */
    private class SongsRead(val mark: String?, val isComplete: Boolean)

    /** Brings the index in line with the songs of the server. */
    private suspend fun readSongs(account: Account, client: ServerClient, lastMark: String?): SongsRead {
        val id = account.server.id
        val first = Reading(id)
        val pass = client.readSongs(lastMark) { songs, total -> first.take(songs, total) }
        first.finish()
        if (pass is SongPass.Unchanged) return SongsRead(pass.mark, isComplete = true)
        if (pass is SongPass.Changes && servers.songCount(id) == pass.total) return SongsRead(pass.mark, isComplete = true)

        // Only a look at everything shows what is gone.
        val (reading, whole) = if (pass is SongPass.Everything) {
            first to pass
        } else {
            val second = Reading(id)
            second to client.readSongs(null) { songs, total -> second.take(songs, total) }.also { second.finish() }
        }
        val isComplete = whole is SongPass.Everything && whole.isComplete && reading.removeOthers()
        return SongsRead(whole.mark.takeIf { isComplete }, isComplete)
    }

    /** One pass over the songs of a server. */
    private inner class Reading(private val serverId: Long) {
        private var known: Map<String, KnownSong>? = null
        private val seen = HashSet<String>()
        private val changed = ArrayList<Long>()
        private var reportedAt = TimeSource.Monotonic.markNow()
        private var hasNews = false

        suspend fun take(songs: List<ServerSong>, total: Int?) {
            val before = known ?: servers.songs(serverId).also { known = it }
            val outdated = ArrayList<String>()
            val changes = songs.mapNotNull { song ->
                val path = ServerPath.of(serverId, song.id)
                seen += path
                val old = before[path]
                val stamp = song.stamp()
                if (old?.stamp == stamp) return@mapNotNull null
                if (old != null) changed += old.id
                if (old != null && old.size != song.size) outdated += path
                song.toChange(path, old?.id, stamp)
            }
            if (outdated.isNotEmpty()) songFiles.replace(outdated)
            if (changes.isNotEmpty()) {
                index.apply(changes)
                hasNews = true
            }
            setStatus(serverId) { it.copy(sync = ServerSync(seen.size, total)) }
            if (reportedAt.elapsedNow() >= CHANGE_INTERVAL) report()
        }

        suspend fun finish() {
            if (hasNews) report()
        }

        private suspend fun report() {
            onChange(changed.toList())
            changed.clear()
            hasNews = false
            reportedAt = TimeSource.Monotonic.markNow()
        }

        /** False if that would leave nothing, which is more likely a server that has lost its disk. */
        suspend fun removeOthers(): Boolean {
            val before = known ?: servers.songs(serverId)
            if (seen.isEmpty() && before.isNotEmpty()) return false
            val gone = before.filterKeys { it !in seen }
            if (gone.isEmpty()) return true
            songFiles.forget(gone.keys)
            servers.removeSongs(gone.keys.toList())
            onChange(gone.values.map { it.id })
            return true
        }

        private fun ServerSong.stamp(): Long = stableHash(
            listOf(
                tags.title, tags.artist, tags.artists, tags.album, tags.albumArtist, tags.albumId, tags.trackNumber, tags.discNumber,
                tags.year, tags.genre, tags.gainTrackDb, tags.gainAlbumDb, durationMs, format, size, addedMs, cover, folderPath,
            ).joinToString("\n"),
        )

        private fun ServerSong.toChange(path: String, id: Long?, stamp: Long) = ScanChange.Song(
            id,
            FoundFile(path, size, modifiedNs = stamp, createdMs = addedMs, coverPath = cover, coverStamp = 0),
            ProbeResult(durationMs, format, hasCover = false, tags = emptyMap()),
            tags,
            addedMs = addedMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
            ScanChange.OnServer(
                serverId,
                folderPath = if (folderPath.isEmpty()) "" else ServerPath.of(serverId, folderPath.trimStart('/')),
                // Known before the picture is, so that all songs of an album share one request.
                coverKey = cover?.let { coverKey("$serverId/$it") },
            ),
        )
    }

    private suspend fun readFavorites(id: Long, client: ServerClient, areSongsComplete: Boolean) {
        val changes = favoriteChanges.get()
        // What the server has not heard yet is newer than what it says.
        val (added, removed) = servers.messages(id).filter { it.kind == Message.Kind.Favorite }.partition { it.value == 1L }
        val favorites = client.favorites()
        // And so is what was changed here in the meantime. The next time is soon enough.
        if (favoriteChanges.get() != changes) return
        val ids = favorites.items + added.map { it.songId } - removed.mapTo(HashSet()) { it.songId }
        servers.setFavorites(id, ids.map { ServerPath.of(id, it) }, mayRemove = areSongsComplete && favorites.isComplete)
    }

    private suspend fun readPlaylists(id: Long, client: ServerClient, areSongsComplete: Boolean) {
        val known = servers.playlistStamps(id)
        val playlists = client.playlists()
        val changed = playlists.items.filter { it.stamp == null || known[it.id] != it.stamp }
        for (some in changed.chunked(PARALLEL_PLAYLISTS)) {
            val songs = coroutineScope { some.map { async { client.playlistSongs(it.id) } }.awaitAll() }
            some.zip(songs) { playlist, entries ->
                val stamp = playlist.stamp.takeIf { entries.isComplete }
                val mayRemove = areSongsComplete && entries.isComplete
                servers.savePlaylist(id, playlist.id, playlist.name, stamp, entries.items.map { ServerPath.of(id, it) }, mayRemove)
            }
        }
        if (areSongsComplete && playlists.isComplete) servers.removePlaylists(id, known.keys - playlists.items.mapTo(HashSet()) { it.id })
    }

    // Telling

    /** [Track.path] is that of a song on a server. */
    suspend fun setFavorite(path: String, isFavorite: Boolean) {
        tell(path, Message.Kind.Favorite, if (isFavorite) 1 else 0)
    }

    /** [isReported] if the server was told when the song began. */
    suspend fun countPlay(track: Track, isReported: Boolean) {
        val account = accounts[track.serverId] ?: return
        if (isReported && account.client?.countsReports == true) return
        // The time of its start, more or less. That is what servers show.
        tell(track.path, Message.Kind.Play, System.currentTimeMillis())
    }

    private suspend fun tell(path: String, kind: Message.Kind, value: Long) {
        val account = accounts[ServerPath.serverOf(path)] ?: return
        servers.addMessage(account.server.id, kind, ServerPath.songOf(path), value)
        if (kind == Message.Kind.Favorite) favoriteChanges.incrementAndGet()
        scope.launch {
            try {
                if (!send(account)) sendLater(account)
            } catch (_: ServerException) {
                // It waits in the index for the next time.
            }
        }
    }

    /** Sends what waits, in order. What the server does not take goes on waiting. False if it wants to be asked less often. */
    private suspend fun send(account: Account): Boolean = account.sending.withLock {
        for (message in servers.messages(account.server.id)) {
            try {
                account.ask { client ->
                    when (message.kind) {
                        Message.Kind.Favorite -> client.setFavorite(message.songId, message.value == 1L)
                        Message.Kind.Play -> client.countPlay(message.songId, message.value)
                    }
                }
            } catch (e: ServerException) {
                if (e.problem.isAboutServer) throw e
                if (e.problem == TOO_MANY_REQUESTS) return false
                // It may be about this song only, which must not stand in the way of the others.
                continue
            }
            servers.removeMessage(message.id)
        }
        return true
    }

    private fun sendLater(account: Account): Unit = synchronized(account) {
        if (account.resending?.isActive == true) return
        account.resending = scope.launch {
            var pause = reconnectTime
            try {
                do {
                    delay(pause)
                    pause = minOf(pause * 2, MAX_RECONNECT_TIME)
                } while (!send(account))
            } catch (_: ServerException) {
                // Once the server is back, everything is sent.
            }
        }
    }

    suspend fun report(track: Track, state: PlaybackState, positionMs: Long): Boolean {
        val account = accounts[track.serverId] ?: return false
        return try {
            account.ask { it.reportPlayback(ServerPath.songOf(track.path), state, positionMs) }
            true
        } catch (_: ServerException) {
            false
        }
    }

    // Covers and lyrics

    /** Throws [ServerException] when it can't be told whether there is one. */
    suspend fun cover(path: String, cover: String, sizePx: Int): ByteArray? {
        val account = accounts[ServerPath.serverOf(path)] ?: throw ServerException(ServerProblem.Offline)
        return coverLoads.withPermit { account.ask { it.load(it.cover(cover, sizePx)) } }
    }

    suspend fun lyrics(track: Track): Lyrics? = try {
        accounts[track.serverId]?.ask { it.lyrics(ServerPath.songOf(track.path), track.artist, track.title) }
    } catch (_: ServerException) {
        null
    }

    /** Where the song is on this computer. Null if it is not. */
    fun fileOf(track: Track): String? = if (songFiles.isHere(track.path)) songFiles.file(track)?.path else null

    // Files

    override fun download(tracks: List<Track>) {
        scope.launch { songFiles.download(tracks.filter { it.isOnServer }) }
    }

    override fun removeDownloads(tracks: List<Track>) {
        scope.launch { songFiles.remove(tracks.map { it.path }) }
    }

    private fun requestFor(path: String): SongRequest {
        val id = ServerPath.serverOf(path)
        val status = state.value[id]
        if (status?.isOffline != false) return SongRequest.None
        val client = accounts[id]?.client
        return when {
            client != null -> SongRequest.Ready(client.song(ServerPath.songOf(path)))
            // The secrets have not answered yet.
            status.problem == null -> SongRequest.Later
            else -> SongRequest.None
        }
    }

    private fun onStreamFailure(path: String, state: StreamState): Boolean {
        val isLogin = state.httpStatus == 401 || WRONG_LOGIN.containsMatchIn(state.answer)
        val problem = when (state.failure) {
            StreamFailure.Network -> ServerProblem.NoAnswer
            // Without a status, the answer was no good: it may be from another file than the one before.
            StreamFailure.Refused -> if (isLogin) ServerProblem.WrongLogin else return state.httpStatus == 0
            else -> return true
        }
        setProblem(ServerPath.serverOf(path), problem)
        return true
    }

    override fun open(track: Track): SongFile {
        if (!track.isOnServer) return SongFile(track.path)
        // Without a file and a stream, the engine says that it does not play.
        return songFiles.file(track) ?: SongFile(track.path)
    }

    override fun isHere(track: Track): Boolean = !track.isOnServer || songFiles.isHere(track.path)

    override fun isAvailable(track: Track): Boolean = isHere(track) || state.value[track.serverId]?.isReachable == true

    override fun use(current: Track?, next: Track?) = songFiles.use(listOfNotNull(current, next).filter { it.isOnServer }.map { it.path })

    /** After the songs of the library changed. */
    suspend fun refresh() = songFiles.refresh()

    fun close() {
        isStarted.cancel()
        songFiles.close()
    }

    private companion object {
        const val PARALLEL_COVERS = 6
        const val PARALLEL_PLAYLISTS = 5
        const val SAMPLE_SONGS = 12
        val CHANGE_INTERVAL = 1.seconds
        /** What was read so recently is not read again just because the server is shown. */
        val FRESH = 10.minutes
        val MAX_RECONNECT_TIME = 1.minutes
        val TOO_MANY_REQUESTS = ServerProblem.Failed(429)
        /** Subsonic sends its errors as an answer like any other. */
        val WRONG_LOGIN = Regex("""["']?code["']?\s*[:=]\s*["']?4[04]\b""")
    }
}
