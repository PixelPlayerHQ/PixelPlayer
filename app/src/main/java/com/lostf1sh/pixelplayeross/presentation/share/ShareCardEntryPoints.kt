package com.lostf1sh.pixelplayeross.presentation.share

import android.content.res.Resources
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.lostf1sh.pixelplayeross.presentation.stats.displayNameRes
import com.lostf1sh.pixelplayeross.utils.formatListeningDurationCompact
import com.lostf1sh.pixelplayeross.utils.formatListeningDurationLong

/**
 * Song options entry: opens the editor with a song card for [song]. [isCurrentSong] is asked on
 * tap, so the card says "Now playing" only for the song that is playing then.
 */
@Composable
fun SongShareCardButton(song: Song, isCurrentSong: () -> Boolean, modifier: Modifier = Modifier) {
    var content by remember(song) { mutableStateOf<ShareCardContent?>(null) }
    FilledTonalButton(
        modifier = modifier,
        shape = CircleShape,
        onClick = { content = ShareCardContent.NowPlaying(song.toShareCardSubject(), isCurrentSong()) },
    ) {
        Icon(Icons.Rounded.Image, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.song_share_card_action))
    }
    content?.let { ShareCardEditorDialog(content = it, onDismiss = { content = null }) }
}

/** Stats top bar action: a listening receipt of the selected range. Hidden until there is data. */
@Composable
fun StatsShareCardButton(summary: PlaybackStatsSummary?, modifier: Modifier = Modifier) {
    val topSongs = summary?.topSongs.orEmpty()
    if (summary == null || topSongs.isEmpty()) return
    val resources = LocalResources.current
    val rangeLabel = stringResource(summary.range.displayNameRes())
    var content by remember(summary) { mutableStateOf<ShareCardContent?>(null) }
    FilledIconButton(
        modifier = modifier,
        onClick = { content = listeningShareContent(resources, summary, rangeLabel) },
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.stats_share_card_cd))
    }
    content?.let { ShareCardEditorDialog(content = it, onDismiss = { content = null }) }
}

private fun listeningShareContent(
    resources: Resources,
    summary: PlaybackStatsSummary,
    rangeLabel: String,
): ShareCardContent.Listening {
    val top = summary.topSongs.first()
    val entries = ShareCardAspect.STORY.listeningEntries
    return ShareCardContent.Listening(
        subject = ShareCardSubject(
            title = top.title,
            artist = top.artist,
            album = "",
            artworkUri = top.albumArtUri,
            durationMs = top.totalDurationMs,
        ),
        rangeLabel = rangeLabel,
        periodEndMillis = summary.endTimestamp,
        totalTime = formatListeningDurationLong(resources, summary.totalDurationMs),
        playCount = summary.totalPlayCount,
        uniqueSongs = summary.uniqueSongs,
        topSongs = summary.topSongs.take(entries).map { song ->
            ShareCardRankedEntry(
                title = song.title,
                subtitle = song.artist,
                value = resources.getQuantityString(R.plurals.share_card_play_count, song.playCount, song.playCount),
            )
        },
        topArtists = summary.topArtists.take(entries).map { artist ->
            ShareCardRankedEntry(
                title = artist.artist,
                subtitle = null,
                value = formatListeningDurationCompact(resources, artist.totalDurationMs),
            )
        },
    )
}
