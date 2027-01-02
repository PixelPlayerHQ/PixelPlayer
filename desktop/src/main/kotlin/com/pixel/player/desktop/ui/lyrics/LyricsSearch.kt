package com.pixel.player.desktop.ui.lyrics

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.lyrics.FoundLyrics
import com.pixel.player.desktop.lyrics.LyricsAnswer
import com.pixel.player.desktop.lyrics.OnlineLyrics
import com.pixel.player.desktop.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A search by hand for the lyrics of [track]. It sends nothing before [submit], and then only [text]. */
@Stable
class LyricsSearch internal constructor(val track: Track, private val lyrics: OnlineLyrics, private val scope: CoroutineScope) {
    internal val text = TextFieldState(OnlineLyrics.queryFor(track))

    var isSearching by mutableStateOf(false)
        private set

    /** Null until the first search. */
    var answer: LyricsAnswer? by mutableStateOf(null)
        private set
    var chosen: FoundLyrics? by mutableStateOf(null)
    private var job: Job? = null

    fun submit() {
        val wanted = text.text.toString().trim().ifEmpty { return }
        job?.cancel()
        isSearching = true
        answer = null
        chosen = null
        job = scope.launch {
            val found = lyrics.search(wanted, track)
            answer = found
            chosen = (found as? LyricsAnswer.Found)?.lyrics?.firstOrNull()
            isSearching = false
        }
    }

    /** Whoever changes the words doesn't wait for what was asked before. */
    fun cancel() {
        job?.cancel()
        isSearching = false
    }
}
