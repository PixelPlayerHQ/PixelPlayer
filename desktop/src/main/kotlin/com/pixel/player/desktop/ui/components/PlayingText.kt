package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PlaybackClock
import com.pixel.player.desktop.ui.Strings
import kotlin.math.sign

/**
 * Title and artist of the song that plays. Those of the next one come from the side that the song
 * comes from, over [distance]. [rank] is for the title, see [PlayingTitle]. While it [isWaiting] for its
 * server, that is said in place of the artist.
 */
@Composable
fun PlayingText(
    playback: PlayerState,
    clock: PlaybackClock,
    title: TextStyle,
    artist: TextStyle,
    titleColor: ColorProducer,
    artistColor: ColorProducer,
    modifier: Modifier = Modifier,
    gap: Dp = 3.dp,
    distance: Dp = 9.dp,
    rank: Int = 0,
    isWaiting: Boolean = false,
) {
    val direction = rememberSongDirection(playback)
    Swap(
        PlayingSong(playback.currentKey, playback.current),
        { _, _ -> textMotion(distance * direction) },
        modifier,
        keyOf = { it.key },
    ) { song ->
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            PlayingTitle(song.track?.title ?: Strings.NothingPlaying, song.key, clock, title, titleColor, rank = rank)
            NameLabel(if (isWaiting) Strings.LoadingSong else song.track?.let(Strings::artist).orEmpty(), artist, artistColor)
        }
    }
}

private data class PlayingSong(val key: Long?, val track: Track?)

private fun textMotion(from: Dp) = SwapMotion(
    Passage(move = { Motion.fade(65) }, fade = { Motion.fade(65) }),
    Passage(x = from, move = { Motion.enter(110, after = 55) }, fade = { Motion.fade(110, after = 55) }),
)

/** Where the song that plays came from: 1 when it is further on in the queue than the one before, -1 when it is further back, 0 for any other. */
@Composable
fun rememberSongDirection(playback: PlayerState): Int = remember { SongStep(playback) }.to(playback)

private class SongStep(private var playback: PlayerState) {
    private var direction = 0

    fun to(next: PlayerState): Int {
        val key = playback.currentKey
        if (next.currentKey != key) {
            val before = next.queue.indexOfFirst { it.key == key }
            val last = next.queue.lastIndex
            direction = when {
                before < 0 || next.index < 0 -> 0
                // Round the ends of a queue that repeats.
                last > 1 && before == last && next.index == 0 -> 1
                last > 1 && before == 0 && next.index == last -> -1
                else -> (next.index - before).sign
            }
        }
        playback = next
        return direction
    }
}
