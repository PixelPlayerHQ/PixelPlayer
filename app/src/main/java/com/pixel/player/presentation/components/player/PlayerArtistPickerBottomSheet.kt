package com.pixel.player.presentation.components.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.isSameArtistName
import kotlinx.collections.immutable.ImmutableList

private data class PlayerArtistShortcutItem(
    val artist: Artist,
    val isPrimary: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerArtistPickerBottomSheet(
    song: Song,
    artists: ImmutableList<Artist>,
    onDismiss: () -> Unit,
    onArtistClick: (Artist) -> Unit
) {
    val shortcutItems = remember(song.id, song.artistId, song.artists, artists) {
        val primaryArtist = song.primaryArtist
        val computedItems = artists.mapIndexed { index, artist ->
            val isPrimary = when {
                primaryArtist.id != 0L && primaryArtist.id != -1L -> artist.id == primaryArtist.id
                primaryArtist.name.isNotBlank() -> isSameArtistName(artist.name, primaryArtist.name)
                else -> index == 0
            }
            PlayerArtistShortcutItem(
                artist = artist,
                isPrimary = isPrimary
            )
        }

        val hasPrimary = computedItems.any { it.isPrimary }
        val normalizedItems = if (hasPrimary || computedItems.isEmpty()) {
            computedItems
        } else {
            computedItems.mapIndexed { index, item ->
                item.copy(isPrimary = index == 0)
            }
        }
        normalizedItems.sortedByDescending { it.isPrimary }
    }

    val countLabel = pluralStringResource(R.plurals.stats_artists_count, shortcutItems.size, shortcutItems.size)

    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        SheetTitle(stringResource(R.string.artist_picker_title))
        SegmentedActionGroup(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            shortcutItems.forEach { item ->
                PlayerArtistShortcutCard(
                    artist = item.artist,
                    isPrimary = item.isPrimary,
                    onClick = { sheetCloser.close { onArtistClick(item.artist) } }
                )
            }
        }
    }
}

@Composable
private fun PlayerArtistShortcutCard(
    artist: Artist,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = if (isPrimary) {
        colorScheme.secondaryContainer
    } else {
        colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isPrimary) {
        colorScheme.onSecondaryContainer
    } else {
        colorScheme.onSurface
    }
    val labelContainerColor = if (isPrimary) {
        colorScheme.tertiary
    } else {
        colorScheme.surfaceContainerHighest
    }
    val labelContentColor = if (isPrimary) {
        colorScheme.onTertiary
    } else {
        colorScheme.onSurfaceVariant
    }
    val avatarBackground = if (isPrimary) {
        colorScheme.onSecondaryContainer.copy(alpha = 0.12f)
    } else {
        colorScheme.surfaceContainerHighest
    }
    val trailingContainerColor = contentColor.copy(alpha = 0.12f)
    val avatarSize = 52.dp
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        onClick = onClick,
        color = containerColor,
        contentColor = contentColor,
        // pressMorphClip draws the shape.
        shape = RectangleShape,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(avatarBackground),
                contentAlignment = Alignment.Center
            ) {
                SmartImage(
                    model = artist.effectiveImageUrl,
                    contentDescription = artistLabel(artist.name),
                    modifier = Modifier.fillMaxSize(),
                    placeholderResId = R.drawable.rounded_artist_24,
                    errorResId = R.drawable.rounded_artist_24,
                    shape = CircleShape,
                    contentScale = ContentScale.Crop,
                    targetSize = Size(180, 180),
                    placeHolderBackgroundColor = Color.Transparent
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = artistLabel(artist.name),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    color = labelContainerColor,
                    shape = CircleShape
                ) {
                    Text(
                        text = stringResource(
                            if (isPrimary) {
                                R.string.artist_picker_primary_label
                            } else {
                                R.string.artist_picker_shortcut_label
                            }
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = labelContentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(trailingContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = contentColor
                )
            }
        }
    }
}
