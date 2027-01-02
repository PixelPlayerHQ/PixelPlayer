package com.pixel.player.desktop.ui.lyrics

import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.AppState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The lyrics of one song, where it is in them and whether the list follows it. */
@Stable
class LyricsState internal constructor(internal val track: Track?) {
    var isLoading by mutableStateOf(track != null)
        private set

    /** LRCLIB is asked, because the song has none of its own. */
    var isSearching by mutableStateOf(false)
        private set

    /** Lines with a time. Empty when the song has none. */
    var cues: List<SyncedLine> by mutableStateOf(emptyList())
        private set

    /** Lines without times, which only scroll by hand. */
    var plain: List<String> by mutableStateOf(emptyList())
        private set

    /** The line that is sung, or -1 before the first one. */
    var active by mutableIntStateOf(-1)
        private set

    /** Keeps the active line in the centre. Ends when a person scrolls. */
    var isFollowing by mutableStateOf(true)

    val isSynced get() = cues.isNotEmpty()
    val isEmpty get() = cues.isEmpty() && plain.isEmpty()

    /** False until the first line is where it belongs, so that nothing is seen jumping there. */
    internal var isPlaced by mutableStateOf(false)
        private set
    internal val list = LazyListState()

    /** Goes up from 0 after a jump beyond what is on screen. */
    internal val light = AnimatedFloat(1f)

    internal suspend fun load(app: AppState) {
        if (track == null || !isLoading && !isEmpty) return
        show(app.lyrics.chosen(track) ?: app.library.lyrics(track) ?: app.lyrics.found(track), app.player)
        if (isEmpty && app.settings.value.searchesLyrics) {
            isLoading = true
            isSearching = true
            try {
                show(app.lyrics.lookUp(track), app.player)
            } finally {
                isSearching = false
            }
        }
        isLoading = false
    }

    private fun show(lyrics: Lyrics?, player: Player) {
        cues = lyrics?.synced.orEmpty().filter { it.line.isNotBlank() }
        plain = if (isSynced) emptyList() else lyrics?.plain.orEmpty().dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        updateActive(player.positionMs())
    }

    private fun updateActive(positionMs: Long) {
        active = cues.lastStartedAt(positionMs)
    }

    /** Sleeps from line to line, and wakes once a second for a seek that came from the system. */
    internal suspend fun track(player: Player, isPlaying: Boolean) {
        if (!isSynced) return
        while (true) {
            val position = player.positionMs()
            updateActive(position)
            if (!isPlaying) return
            val next = cues.getOrNull(active + 1)?.time ?: Int.MAX_VALUE
            delay((next - position).coerceIn(MIN_SLEEP_MS, MAX_SLEEP_MS))
        }
    }

    internal suspend fun follow() {
        var line = Int.MIN_VALUE
        snapshotFlow { active to list.layoutInfo.viewportSize }.collectLatest { (active, _) ->
            // A new size of the list keeps the line where it is, without an animation.
            val isAdvance = isPlaced && active != line
            line = active
            val isFar = isAdvance && distance(active.coerceAtLeast(0) + 1) == null
            if (isFar) light.snapTo(0f)
            centre(active.coerceAtLeast(0), isAdvance)
            isPlaced = true
            if (light.value < 1f) light.animateTo(1f, Motion.fade(95))
        }
    }

    /** The first item of the list is the space above the lines. */
    private suspend fun centre(line: Int, isAnimated: Boolean) {
        val index = line + 1
        if (distance(index) == null) {
            list.scrollToItem(index)
            distance(index)?.let { missing -> list.scroll { scrollBy(missing) } }
            return
        }
        list.scroll(MutatePriority.Default) {
            if (!isAnimated) {
                distance(index)?.let { scrollBy(it) }
                return@scroll
            }
            // Against the distance of every frame: the lines change their height on the way.
            val start = distance(index) ?: return@scroll
            animate(start, 0f, animationSpec = Motion.move(210)) { wanted, _ ->
                distance(index)?.let { scrollBy(it - wanted) }
            }
        }
    }

    /** Where the active line is, null when it is not laid out. For draw lambdas, without an allocation. */
    internal fun activeItem(): LazyListItemInfo? {
        if (active < 0) return null
        val items = list.layoutInfo.visibleItemsInfo
        for (place in items.indices) if (items[place].index == active + 1) return items[place]
        return null
    }

    /** How far the middle of an item is below the middle of the list. Null when it is not laid out. */
    private fun distance(index: Int): Float? {
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        return item.offset + item.size / 2f - (info.viewportStartOffset + info.viewportEndOffset) / 2f
    }

    private companion object {
        const val MIN_SLEEP_MS = 10L
        const val MAX_SLEEP_MS = 1_000L
    }
}

/** The index of the last line that began by [positionMs], or -1. */
internal fun List<SyncedLine>.lastStartedAt(positionMs: Long): Int {
    val found = binarySearchBy(positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) { it.time }
    if (found < 0) return -found - 2
    // Lines may share a time: the last of them counts.
    var last = found
    while (last < lastIndex && this[last + 1].time == this[found].time) last++
    return last
}

/** Loads the lyrics of [track] and keeps the active line right while this is on screen. */
@Composable
fun rememberLyrics(app: AppState, track: Track?): LyricsState {
    val playback by app.player.state.collectAsState()
    val isPlaying = playback.isPlaying && !playback.isLoading
    val state = remember(track?.id, app.lyricsVersion) { LyricsState(track) }
    // Switching the search off also ends one that is under way.
    LaunchedEffect(state, app.settings.value.searchesLyrics) { state.load(app) }
    val seeks = app.clock.seeks
    LaunchedEffect(state, state.isLoading, isPlaying, seeks) { if (!state.isLoading) state.track(app.player, isPlaying) }
    return state
}
