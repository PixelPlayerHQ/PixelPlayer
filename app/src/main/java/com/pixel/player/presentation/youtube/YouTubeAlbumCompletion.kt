package com.pixel.player.presentation.youtube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.library.OwnCopies
import com.pixel.player.data.youtube.library.RecordingTitle
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.ui.theme.appCornerShape
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Above this many songs the parts of the bar would be too narrow to tell apart. */
private const val MAX_BAR_PARTS = 40

/** How much of an album the user has. */
@Immutable
data class AlbumCompletion(
    /** For each song of the album, in its order, whether the user has it. */
    val owned: ImmutableList<Boolean>,
    /** The others, as songs that stream. */
    val missing: ImmutableList<Song>,
) {
    val ownedCount: Int get() = owned.size - missing.size
}

/** How much the user has of an album with [tracks], again whenever that changes. Null for nothing of it. */
internal fun YouTubeLibrary.observeCompletion(tracks: List<YouTubeTrack>): Flow<AlbumCompletion?> {
    val recordings = recordingsOf(tracks)
    return observeOwned(tracks).map { ownedIds ->
        if (ownedIds.isEmpty()) return@map null
        val owned = recordings.map { ids -> ids.any { it.videoId in ownedIds } }
        AlbumCompletion(
            owned = owned.toImmutableList(),
            missing = recordings.filterIndexed { index, _ -> !owned[index] }.map { toSong(it.first()) }.toImmutableList()
        )
    }
}

/** An album can list a recording twice, also under two ids. Each recording with all of its tracks. */
internal fun recordingsOf(tracks: List<YouTubeTrack>): List<List<YouTubeTrack>> = tracks
    .distinctBy { it.videoId }
    .groupBy { track ->
        if (track.durationMs <= 0L) return@groupBy track.videoId
        // Two interludes can have one name, but hardly the same length as well.
        listOf(
            RecordingTitle.keyOf(track.title),
            track.durationMs,
            OwnCopies.artistKeysOf(track.artists.map { it.name }),
            track.isExplicit
        )
    }
    .values.toList()

/** Says how much of the album is there and gets the rest. */
@Composable
internal fun AlbumCompletionCard(
    completion: AlbumCompletion,
    onSaveMissing: () -> Unit,
    onDownloadMissing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val missingCount = completion.missing.size
    if (missingCount == 0) {
        AlbumCompleteLine(modifier)
        return
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = appCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = pluralStringResource(
                    R.plurals.youtube_album_owned,
                    completion.owned.size,
                    completion.ownedCount,
                    completion.owned.size
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            CompletionBar(completion.owned)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button(onClick = onSaveMissing, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    ButtonContent(
                        Icons.Rounded.LibraryAdd,
                        stringResource(R.string.youtube_album_save_missing, missingCount)
                    )
                }
                FilledTonalButton(
                    onClick = onDownloadMissing,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding
                ) {
                    ButtonContent(
                        Icons.Rounded.CloudDownload,
                        stringResource(R.string.youtube_album_download_missing, missingCount)
                    )
                }
            }
        }
    }
}

@Composable
private fun ButtonContent(icon: ImageVector, label: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
    Text(label)
}

/** One part for each song, filled for those that are there. The text above says the same. */
@Composable
private fun CompletionBar(owned: ImmutableList<Boolean>, modifier: Modifier = Modifier) {
    val filled = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Spacer(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .drawBehind {
                val radius = CornerRadius(size.height / 2)
                fun part(start: Float, width: Float, isFilled: Boolean) = drawRoundRect(
                    color = if (isFilled) filled else empty,
                    topLeft = Offset(if (isRtl) size.width - start - width else start, 0f),
                    size = Size(width, size.height),
                    cornerRadius = radius
                )
                if (owned.size > MAX_BAR_PARTS) {
                    part(0f, size.width, isFilled = false)
                    part(0f, size.width * owned.count { it } / owned.size, isFilled = true)
                } else {
                    val gap = 2.dp.toPx()
                    val width = (size.width - gap * (owned.size - 1)) / owned.size
                    owned.forEachIndexed { index, isOwned -> part(index * (width + gap), width, isOwned) }
                }
            }
    )
}

@Composable
private fun AlbumCompleteLine(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(start = 8.dp, top = 4.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = stringResource(R.string.youtube_album_all_owned),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Stands on the page of a library album while its page on YouTube Music is looked up. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumSearchLine(onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = appCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoadingIndicator(modifier = Modifier.size(28.dp))
            Text(
                text = stringResource(R.string.youtube_album_searching),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}
