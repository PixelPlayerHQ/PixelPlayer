package com.pixel.player.desktop.player

import com.pixel.player.desktop.engine.AudioEngine
import com.pixel.player.desktop.engine.EngineEvent
import com.pixel.player.desktop.engine.EngineSettings
import com.pixel.player.desktop.engine.EngineSource
import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.model.Track
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The queue, played by [engine], which it owns. Settings, queue and position are kept as JSON in
 * [folder]; the queue of the last run comes back paused.
 *
 * Every call has changed [state] when it returns. Calls come from any thread and never wait for
 * a file or the sound device.
 */
class PlayerImpl internal constructor(
    private val engine: AudioEngine,
    folder: Path,
    private val random: Random = Random.Default,
    private val songs: SongSource = LocalSongs,
    sleepClock: SleepClock? = null,
) : Player, AutoCloseable {

    private val files = PlayerFiles(folder)
    private val lock = Any()
    private val playback = files.readPlayback()

    private val _state = MutableStateFlow(
        PlayerState(shuffle = playback.shuffle, repeat = playback.repeat, selectedDeviceId = playback.deviceId),
    )
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(playback.settings)
    override val settings: StateFlow<PlayerSettings> = _settings.asStateFlow()

    private val _jumps = MutableStateFlow(0)

    /** Changes whenever the position does other than by playing on. */
    internal val jumps: StateFlow<Int> = _jumps.asStateFlow()

    // All of the following only with the lock.

    /** Keys in the order from before shuffle; empty while shuffle is off. */
    private var unshuffled: List<Long> = emptyList()
    private var lastKey = 0L
    private var wantsPlaying = false

    /** The queue items behind the tokens given to the engine since the last [load]. */
    private val issued = HashMap<Long, Long>()
    private var lastToken = 0L
    private var currentToken = NONE
    private var hasStarted = false
    private var next: EngineSource? = null
    private var nextKey = NONE

    /** Where the current song goes on when the engine does not have it: after a restart, or at its end. */
    private var unloadedPositionMs: Long? = 0L

    /** Where the current song was last put or paused, for when the engine loses it while nothing plays. */
    private var restingPositionMs = 0L

    /** Songs that did not play. They are passed over until the user picks them. */
    private val broken = HashSet<Long>()
    private var failuresInARow = 0
    private var isClosed = false

    /** What the sleep timer leaves of the volume. Stays low after it, until something plays again. */
    private var sleepLevel = 1f

    /** Which session the queue belongs to, null for one that is gone. */
    private var session = playback.session

    /** The one that a person is in, maybe while the queue of another still plays. */
    private var wantedSession = session.orEmpty()
    private val isRestored = CountDownLatch(1)
    private var isQueueSaved = true
    private var isSaveScheduled = false

    /** Its thread ends after a save, so that it never wakes an idle app. */
    private val saver = ScheduledThreadPoolExecutor(1) { Thread(it, "Player saver").apply { isDaemon = true } }.apply {
        setKeepAliveTime(1, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
        executeExistingDelayedTasksAfterShutdownPolicy = false
    }
    private val clock = sleepClock ?: object : SleepClock {
        override fun now() = System.currentTimeMillis()
        override fun schedule(delayMs: Long, action: () -> Unit) {
            saver.schedule(action, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    init {
        engine.update(playback.settings.toEngine())
        playback.deviceId?.let(engine::selectOutput)
        thread(name = "Player events", isDaemon = true) {
            try {
                restoreQueue()
            } finally {
                isRestored.countDown()
            }
            refreshDevices()
            while (true) onEvent(engine.awaitEvent() ?: break)
        }
    }

    override fun positionMs(): Long = synchronized(lock) { unloadedPositionMs ?: engine.positionMs() }

    // The queue.

    override fun play(tracks: List<Track>, startIndex: Int, source: String, shuffle: Boolean?) = change {
        if (tracks.isEmpty()) return@change
        val isShuffled = shuffle ?: state.value.shuffle
        val items = newItems(tracks)
        val chosen = startIndex.coerceIn(items.indices)
        val start = (chosen..items.lastIndex).firstOrNull { songs.isAvailable(tracks[it]) } ?: chosen
        if (wantedSession != session) {
            session?.let { left ->
                val paused = pausedQueue()
                saver.execute { files.write(left, paused) }
            }
            session = wantedSession
        }
        broken.clear()
        unshuffled = emptyList()
        setQueue(items, start) { it.copy(source = source, shuffle = isShuffled) }
        if (isShuffled) shuffle(items)
        load(play = true)
    }

    override fun playQueueItem(index: Int) = change {
        val item = state.value.queue.getOrNull(index) ?: return@change
        broken -= item.key
        _state.value = state.value.copy(index = index)
        load(play = true)
    }

    override fun playNext(tracks: List<Track>) = insert(tracks) { index + 1 }

    override fun addToQueue(tracks: List<Track>) = insert(tracks) { queue.size }

    override fun insertIntoQueue(tracks: List<Track>, at: Int) = insert(tracks) { at.coerceIn(0, queue.size) }

    private fun insert(tracks: List<Track>, place: PlayerState.() -> Int) = change {
        if (tracks.isEmpty()) return@change
        val items = newItems(tracks)
        val old = state.value
        val at = old.place()
        if (old.shuffle) {
            // After the same song as in the shuffled queue, or at the end as there.
            val before = old.queue.getOrNull(at - 1)?.key.takeIf { at < old.queue.size }
            val target = if (before == null) unshuffled.size else unshuffled.indexOf(before) + 1
            unshuffled = unshuffled.take(target) + items.map { it.key } + unshuffled.drop(target)
        }
        val index = if (at <= old.index) old.index + items.size else old.index.coerceAtLeast(0)
        setQueue(old.queue.take(at) + items + old.queue.drop(at), index)
        if (old.queue.isEmpty()) load(play = false)
    }

    override fun removeFromQueue(indices: Set<Int>) = change {
        val old = state.value
        val kept = old.queue.filterIndexed { index, _ -> index !in indices }
        if (kept.size == old.queue.size) return@change
        val keys = kept.mapTo(HashSet()) { it.key }
        unshuffled = unshuffled.filter { it in keys }
        val before = (0 until old.index).count { it !in indices }
        when {
            kept.isEmpty() -> {
                setQueue(kept, -1)
                unload(0)
                engine.stop()
            }
            old.index !in indices -> setQueue(kept, before)
            // The next song takes the place of the current one. Behind the last one, the music stops.
            before < kept.size -> {
                setQueue(kept, before)
                load(play = wantsPlaying)
            }
            else -> {
                setQueue(kept, 0)
                load(play = false)
            }
        }
    }

    override fun moveInQueue(from: Int, to: Int) = change {
        val old = state.value
        if (from !in old.queue.indices || to !in old.queue.indices || from == to) return@change
        val queue = old.queue.toMutableList().apply { add(to, removeAt(from)) }
        val index = when (old.index) {
            from -> to
            in from + 1..to -> old.index - 1
            in to until from -> old.index + 1
            else -> old.index
        }
        setQueue(queue, index)
    }

    override fun clearUpcoming() = change {
        val old = state.value
        val kept = old.queue.take(old.index + 1)
        val keys = kept.mapTo(HashSet()) { it.key }
        unshuffled = unshuffled.filter { it in keys }
        setQueue(kept, old.index)
    }

    override fun setShuffle(enabled: Boolean) = change {
        val old = state.value
        if (old.shuffle == enabled) return@change
        _state.value = old.copy(shuffle = enabled)
        if (enabled) {
            shuffle(old.queue)
        } else {
            val places = unshuffled.withIndex().associate { (place, key) -> key to place }
            val queue = old.queue.sortedBy { places.getValue(it.key) }
            val current = old.queue.getOrNull(old.index)
            unshuffled = emptyList()
            setQueue(queue, queue.indexOf(current))
        }
    }

    /** Puts the current song first and the others behind it at random. [order] is what comes back later. */
    private fun shuffle(order: List<QueueItem>) {
        unshuffled = order.map { it.key }
        val old = state.value
        val current = old.queue.getOrNull(old.index) ?: return
        setQueue(listOf(current) + (old.queue - current).shuffled(random), 0)
    }

    private fun newItems(tracks: List<Track>) = tracks.map { QueueItem(++lastKey, it) }

    private fun setQueue(queue: List<QueueItem>, index: Int, also: (PlayerState) -> PlayerState = { it }) {
        _state.value = also(state.value.copy(queue = queue, index = index))
        isQueueSaved = false
    }

    // Playback.

    override fun togglePlay() = change {
        if (state.value.current == null) return@change
        when {
            state.value.isPlaying -> pause()
            unloadedPositionMs != null -> {
                state.value.queue.getOrNull(state.value.index)?.let { broken -= it.key }
                load(play = true, startMs = unloadedPositionMs!!)
            }
            else -> {
                wakeUp()
                wantsPlaying = true
                engine.resume()
            }
        }
        _state.value = state.value.copy(isPlaying = wantsPlaying)
    }

    private fun pause() {
        wantsPlaying = false
        restingPositionMs = positionMs()
        engine.pause()
    }

    override fun next() = change {
        val index = indexAfterCurrent(wraps = state.value.repeat != RepeatMode.Off) ?: return@change
        _state.value = state.value.copy(index = index)
        load(play = true)
    }

    override fun previous() = change {
        val old = state.value
        if (old.current == null) return@change
        val isFirst = old.index == 0 && old.repeat == RepeatMode.Off
        if (isFirst || positionMs() > RESTART_MS) {
            jump(0)
        } else {
            _state.value = old.copy(index = if (old.index == 0) old.queue.lastIndex else old.index - 1)
            load(play = true)
        }
    }

    override fun seekTo(positionMs: Long) = change { jump(positionMs.coerceAtLeast(0)) }

    private fun jump(positionMs: Long) {
        restingPositionMs = positionMs
        if (unloadedPositionMs != null) unloadedPositionMs = positionMs else engine.seekTo(positionMs)
        _jumps.value++
    }

    override fun cycleRepeat() = change {
        val modes = RepeatMode.entries
        _state.value = state.value.copy(repeat = modes[(state.value.repeat.ordinal + 1) % modes.size])
    }

    /** The place after the current one, without [broken] songs. Null at the end, and when no other song is left. */
    private fun indexAfterCurrent(wraps: Boolean): Int? {
        val (queue, index) = state.value
        val candidates = (index + 1..queue.lastIndex).asSequence() + if (wraps) (0..index).asSequence() else emptySequence()
        return candidates.firstOrNull { it in queue.indices && queue[it].key !in broken && songs.isAvailable(queue[it].track) }
    }

    /** What plays when the current song ends by itself. */
    private fun indexAtEnd(): Int? {
        val (queue, index) = state.value
        val repeat = state.value.repeat
        if (repeat == RepeatMode.One && queue.getOrNull(index)?.key !in broken) return index
        return indexAfterCurrent(wraps = repeat != RepeatMode.Off)
    }

    /** Hands the current song to the engine. */
    private fun load(play: Boolean, startMs: Long = 0) {
        wakeUp()
        val item = state.value.queue[state.value.index]
        issued.clear()
        next = null
        nextKey = NONE
        wantsPlaying = play
        hasStarted = false
        unloadedPositionMs = null
        restingPositionMs = startMs
        val source = sourceOf(item)
        currentToken = source.token
        engine.play(source, startMs, paused = !play)
        _state.value = state.value.copy(isPlaying = play)
        _jumps.value++
    }

    private fun unload(positionMs: Long) {
        currentToken = NONE
        next = null
        nextKey = NONE
        issued.clear()
        wantsPlaying = false
        unloadedPositionMs = positionMs
        _state.value = state.value.copy(isPlaying = false)
    }

    private fun sourceOf(item: QueueItem): EngineSource {
        val token = ++lastToken
        issued[token] = item.key
        val file = songs.open(item.track)
        return EngineSource(token, file.path, gainOf(item.track), file.stream)
    }

    private fun gainOf(track: Track): Float = when (settings.value.replayGain) {
        ReplayGainMode.Off -> null
        ReplayGainMode.Track -> track.replayGainTrackDb ?: track.replayGainAlbumDb
        ReplayGainMode.Album -> track.replayGainAlbumDb ?: track.replayGainTrackDb
    } ?: 0f

    /** Keeps the engine's next song in step with the queue. */
    private fun updateNext() {
        if (currentToken == NONE) return
        val isLast = state.value.sleepTimer == SleepTimer.EndOfSong || failuresInARow >= MAX_FAILURES
        val item = if (isLast) null else indexAtEnd()?.let { state.value.queue[it] }
        if (item?.key == (if (next == null) null else nextKey) && (item == null || next?.gainDb == gainOf(item.track))) return
        next = item?.let(::sourceOf)
        nextKey = item?.key ?: NONE
        engine.setNext(next)
    }

    private fun onEvent(event: EngineEvent) = when (event) {
        is EngineEvent.Started -> change { onStarted(event.token) }
        is EngineEvent.Failed -> change { onFailed(event.token, event.message) }
        EngineEvent.Ended -> change { onEnded() }
        is EngineEvent.PlayingChanged -> change {
            // The engine never starts by itself, so that would be an answer to an older call.
            if (!event.isPlaying || wantsPlaying) _state.value = state.value.copy(isPlaying = event.isPlaying)
        }
        is EngineEvent.LoadingChanged -> change { _state.value = state.value.copy(isLoading = event.isLoading) }
        is EngineEvent.DeviceChanged -> refreshDevices()
    }

    private fun onStarted(token: Long) {
        val key = issued[token] ?: return
        failuresInARow = 0
        if (token == currentToken) {
            hasStarted = true
            return
        }
        val index = state.value.queue.indexOfFirst { it.key == key }
        currentToken = token
        hasStarted = true
        if (token == next?.token) {
            next = null
            nextKey = NONE
        }
        if (index >= 0) {
            _state.value = state.value.copy(index = index)
            // The timer was set in the moment in which the song before ended.
            if (state.value.sleepTimer == SleepTimer.EndOfSong) fallAsleep()
        } else {
            // It was taken out of the queue in the moment it began.
            playAfterCurrent()
        }
        _jumps.value++
    }

    private fun onFailed(token: Long, message: String) {
        val key = issued.remove(token) ?: return
        val isCurrent = token == currentToken
        if (!isCurrent && token != next?.token) return
        val track = state.value.queue.find { it.key == key }?.track
        System.err.println("Player: ${track?.path} does not play: $message")
        if (isCurrent && !wantsPlaying) {
            // Nobody waits for it: a restored song on a drive that is not there yet, for example.
            unload(restingPositionMs)
            return
        }
        failuresInARow++
        if (broken.add(key) && track != null) _state.value = state.value.copy(error = "“${track.title}” can’t be played")
        if (isCurrent) {
            playAfterCurrent()
        } else {
            next = null
            nextKey = NONE
        }
    }

    private fun onEnded() {
        // Otherwise it is about the song before, and the current one is still to come.
        if (!hasStarted) return
        if (state.value.sleepTimer == SleepTimer.EndOfSong) {
            _state.value = state.value.copy(sleepTimer = null)
            playAfterCurrent(null)
        } else {
            playAfterCurrent(indexAtEnd())
        }
    }

    private fun playAfterCurrent(index: Int? = indexAfterCurrent(wraps = state.value.repeat != RepeatMode.Off)) {
        if (index == null || failuresInARow >= MAX_FAILURES) {
            unload(0)
            engine.stop()
            return
        }
        _state.value = state.value.copy(index = index)
        load(play = wantsPlaying)
    }

    // The sleep timer.

    override fun setSleepTimer(timer: SleepTimer?) = change {
        _state.value = state.value.copy(sleepTimer = timer)
        setSleepLevel(1f)
        if (timer is SleepTimer.At) awaitSleep(timer)
    }

    /** Looks at the time in between: a delay stands still while the Mac sleeps, and the time of day does not. */
    private fun awaitSleep(timer: SleepTimer.At) {
        val leftMs = timer.timeMs - clock.now()
        if (leftMs <= 0) {
            fallAsleep()
            return
        }
        if (leftMs < SLEEP_FADE_MS) setSleepLevel(leftMs / SLEEP_FADE_MS.toFloat())
        val delayMs = if (leftMs <= SLEEP_FADE_MS) SLEEP_FADE_STEP_MS else minOf(leftMs - SLEEP_FADE_MS, SLEEP_LOOK_MS)
        clock.schedule(minOf(delayMs, leftMs)) {
            synchronized(lock) { if (!isClosed && state.value.sleepTimer === timer) awaitSleep(timer) }
        }
    }

    private fun fallAsleep() = change {
        if (wantsPlaying) pause()
        _state.value = state.value.copy(isPlaying = false, sleepTimer = null)
    }

    private fun wakeUp() {
        if (state.value.sleepTimer == null) setSleepLevel(1f)
    }

    private fun setSleepLevel(level: Float) {
        if (sleepLevel == level) return
        sleepLevel = level
        engine.update(settings.value.toEngine())
    }

    // Settings.

    override fun setVolume(volume: Float) = changeSettings { it.copy(volume = volume.coerceIn(0f, 1f)) }
    override fun setCrossfade(ms: Int) = changeSettings { it.copy(crossfadeMs = ms.coerceIn(0, MAX_CROSSFADE_MS)) }
    override fun setEqualizer(settings: EqualizerSettings) = changeSettings { it.copy(equalizer = settings) }

    override fun setReplayGain(mode: ReplayGainMode) = changeSettings { it.copy(replayGain = mode) }

    private fun changeSettings(change: (PlayerSettings) -> PlayerSettings) = change {
        val old = settings.value
        val new = change(old)
        if (new == old) return@change
        val oldGain = state.value.current?.let(::gainOf)
        _settings.value = new
        engine.update(new.toEngine())
        // The engine takes the gain with the song, so that it goes on with the same song once more.
        if (unloadedPositionMs == null && state.value.current?.let(::gainOf) != oldGain) {
            load(play = wantsPlaying, startMs = engine.positionMs())
        }
    }

    private fun PlayerSettings.toEngine() = EngineSettings(volume * sleepLevel, crossfadeMs, equalizer)

    override fun selectOutput(deviceId: String?) = change {
        _state.value = state.value.copy(selectedDeviceId = deviceId)
        engine.selectOutput(deviceId)
    }

    private fun refreshDevices() {
        // Outside the lock: it asks the system, and the progress bar must not wait for that.
        val devices = engine.outputDevices()
        synchronized(lock) { _state.value = state.value.copy(devices = devices) }
    }

    // Keeping it.

    /** Runs [block] on its own, then brings the engine and the files in step with what it changed. */
    private inline fun change(block: () -> Unit) {
        synchronized(lock) {
            if (isClosed) return
            val before = state.value
            block()
            updateNext()
            useSongs()
            val after = state.value
            if (after.error != null && after.error == before.error && after.current != before.current) {
                _state.value = after.copy(error = null)
            }
            scheduleSave()
        }
    }

    private fun useSongs() {
        val current = state.value.current.takeIf { unloadedPositionMs == null }
        songs.use(current, if (current == null || next == null) null else state.value.queue.firstOrNull { it.key == nextKey }?.track)
    }

    private fun scheduleSave() {
        if (isSaveScheduled) return
        isSaveScheduled = true
        saver.schedule(::save, SAVE_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private fun save() {
        val playback: SavedPlayback
        val queue: SavedQueue?
        synchronized(lock) {
            isSaveScheduled = false
            val state = state.value
            playback = SavedPlayback(settings.value, state.index, positionMs(), state.shuffle, state.repeat, state.selectedDeviceId, session)
            queue = if (isQueueSaved) null else savedQueue()
            isQueueSaved = true
        }
        queue?.let(files::write)
        files.write(playback)
    }

    private fun savedQueue(): SavedQueue {
        val state = state.value
        val places = HashMap<Long, Int>(state.queue.size * 2)
        state.queue.forEachIndexed { index, item -> places[item.key] = index }
        return SavedQueue(state.queue.map { it.track }, unshuffled.map(places::getValue), state.source)
    }

    private fun restoreQueue() {
        val saved = files.readQueue()
        synchronized(lock) {
            if (isClosed || saved.tracks.isEmpty() || state.value.queue.isNotEmpty()) return
            restore(PausedQueue(saved, playback.index, playback.positionMs))
            updateNext()
            useSongs()
        }
    }

    private fun restore(paused: PausedQueue) {
        val saved = paused.queue
        val items = newItems(saved.tracks)
        val isShuffled = saved.unshuffledOrder.sorted() == items.indices.toList()
        unshuffled = if (isShuffled) saved.unshuffledOrder.map { items[it].key } else emptyList()
        _state.value = state.value.copy(
            queue = items,
            index = paused.index.coerceIn(items.indices),
            shuffle = isShuffled,
            source = saved.source,
        )
        // A song that has to come from a server comes when it is asked for.
        if (songs.isHere(items[state.value.index].track)) {
            load(play = false, startMs = paused.positionMs)
        } else {
            unload(paused.positionMs)
            engine.stop()
        }
    }

    private fun pausedQueue() = PausedQueue(savedQueue(), state.value.index, positionMs())

    private fun clear() {
        broken.clear()
        unshuffled = emptyList()
        setQueue(emptyList(), -1) { it.copy(source = "") }
        unload(0)
        engine.stop()
    }

    /**
     * Brings back the queue that was paused in the session [name] and keeps the current one for its own.
     * What plays goes on, until something else is played.
     */
    fun openSession(name: String) {
        synchronized(lock) {
            wantedSession = name
            if (wantsPlaying) return
        }
        onSaver { switchTo(name) }
    }

    private fun switchTo(name: String) {
        val left: String?
        val paused: PausedQueue
        synchronized(lock) {
            if (wantedSession != name || session == name || wantsPlaying) return
            left = session
            paused = pausedQueue()
        }
        if (left != null) files.write(left, paused)
        val next = files.readPaused(name)
        change {
            // Something may have begun to play meanwhile.
            if (wantedSession != name || session != left || wantsPlaying) return@change
            session = name
            isQueueSaved = false
            broken.clear()
            if (next == null || next.queue.tracks.isEmpty()) clear() else restore(next)
        }
    }

    /** For a source that is gone. Its music stops. */
    fun forgetSession(name: String) = onSaver {
        change {
            if (session != name) return@change
            clear()
            session = null
        }
        files.removePaused(name)
    }

    /** In the order of the calls, and not before the queue of the last run is there. */
    private inline fun onSaver(crossinline action: () -> Unit) {
        synchronized(lock) {
            if (isClosed) return
            saver.execute {
                isRestored.await()
                action()
            }
        }
    }

    /** Saves and closes the engine. */
    override fun close() {
        // Without the queue of the last run, its place in it would be lost.
        isRestored.await()
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
        }
        // After what is still being written: all of it goes through the same files.
        saver.submit(Runnable(::save)).get()
        saver.shutdown()
        engine.close()
    }

    private companion object {
        const val NONE = 0L
        const val RESTART_MS = 3_000L
        const val MAX_CROSSFADE_MS = 12_000
        const val MAX_FAILURES = 5
        const val SAVE_DELAY_MS = 1_000L
        const val SLEEP_FADE_MS = 4_000L
        const val SLEEP_FADE_STEP_MS = 40L
        const val SLEEP_LOOK_MS = 60_000L
    }
}

/** The time of day and delays for the sleep timer. Another one for tests. */
internal interface SleepClock {
    fun now(): Long
    fun schedule(delayMs: Long, action: () -> Unit)
}
