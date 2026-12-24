package com.pixel.player.presentation.share

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.pixel.player.presentation.components.SegmentedActionItem
import com.pixel.player.presentation.stats.displayNameRes
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatListeningDurationCompact
import com.pixel.player.utils.formatListeningDurationLong
import com.pixel.player.utils.titleLabel

/**
 * Song options row: opens the editor with a song card for [song]. [isCurrentSong] is asked on
 * tap, so the card says "Now playing" only for the song that is playing then. The editor stays
 * open when the song's details change, as they do when its lyrics are found.
 */
@Composable
fun SongShareCardButton(song: Song, isCurrentSong: () -> Boolean, modifier: Modifier = Modifier) {
    var content by remember(song.id) { mutableStateOf<ShareCardContent?>(null) }
    val resources = LocalResources.current
    SegmentedActionItem(
        label = stringResource(R.string.song_share_card_action),
        icon = rememberVectorPainter(Icons.Rounded.Image),
        onClick = { content = ShareCardContent.NowPlaying(song.toShareCardSubject(resources), isCurrentSong()) },
        modifier = modifier,
    )
    content?.let { ShareCardEditorDialog(content = it, onDismiss = { content = null }) }
}

/**
 * Stats top bar action: a listening receipt of the selected range. Hidden until there is data.
 * The editor keeps the receipt it was opened with: the summary behind it changes with every song
 * that is played.
 */
@Composable
fun StatsShareCardButton(summary: PlaybackStatsSummary?, modifier: Modifier = Modifier) {
    var content by remember { mutableStateOf<ShareCardContent?>(null) }
    content?.let { ShareCardEditorDialog(content = it, onDismiss = { content = null }) }
    val topSongs = summary?.topSongs.orEmpty()
    if (summary == null || topSongs.isEmpty()) return
    val resources = LocalResources.current
    val rangeLabel = stringResource(summary.range.displayNameRes())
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
            title = resources.titleLabel(top.title),
            artist = resources.artistLabel(top.artist),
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
                title = resources.titleLabel(song.title),
                subtitle = resources.artistLabel(song.artist),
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
