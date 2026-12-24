package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatDuration
import com.pixel.player.utils.titleLabel
import kotlinx.coroutines.flow.StateFlow

private val ArtworkSize = 72.dp

/**
 * Home card for a paused or restored queue: the song, where it is in the queue and how much
 * of it is left, a progress line, and a Resume button. Tapping the card opens the player.
 *
 * The position is collected here only; Home shows the card while playback is paused, so it
 * barely ticks.
 */
@Composable
fun ContinueListeningCard(
    song: Song,
    queueIndex: Int,
    queueSize: Int,
    durationMs: Long,
    positionFlow: StateFlow<Long>,
    onResume: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val position by positionFlow.collectAsStateWithLifecycle()
    val duration = durationMs.takeIf { it > 0L } ?: song.duration
    val colors = MaterialTheme.colorScheme
    val details = listOfNotNull(
        stringResource(R.string.library_m3e_track_of, queueIndex + 1, queueSize)
            .takeIf { queueIndex >= 0 && queueSize > 1 },
        stringResource(R.string.library_m3e_time_left, formatDuration((duration - position).coerceAtLeast(0L)))
            .takeIf { duration > 0L }
    ).joinToString(" · ")

    Surface(
        onClick = onOpenPlayer,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SmartImage(
                model = song.albumArtUriString,
                contentDescription = null,
                shape = RoundedCornerShape(20.dp),
                targetSize = rememberArtworkTargetSize(ArtworkSize),
                modifier = Modifier.size(ArtworkSize)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_m3e_continue_listening),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                Text(
                    text = titleLabel(song.title),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOf(artistLabel(song.displayArtist), details).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSecondaryContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // A live station has no length.
                if (duration > 0L) {
                    LinearProgressIndicator(
                        progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .fillMaxWidth()
                            .height(4.dp),
                        color = colors.primary,
                        trackColor = colors.onSecondaryContainer.copy(alpha = 0.15f),
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {}
                    )
                }
            }
            FilledIconButton(
                onClick = onResume,
                modifier = Modifier.size(56.dp),
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.library_m3e_resume),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
