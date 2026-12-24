package com.pixel.player.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import kotlin.math.floor
import kotlin.math.sqrt
import kotlinx.collections.immutable.ImmutableList

/** Share of the collage's width a cover takes when it is not alone; the largest is in a trio. */
private const val LargestSharedCoverFraction = 0.54f

/**
 * Up to four covers of [songs] as circles.
 *
 * @param size about how large the collage is drawn; its covers are decoded for that size.
 */
@Composable
fun PlaylistArtCollage(
    songs: ImmutableList<Song>,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    if (songs.isEmpty()) {
        Box(
            modifier = modifier
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = stringResource(R.string.cd_playlist_artwork),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    } else {
        Surface(
            modifier = modifier
                .aspectRatio(1f),
            shape = RoundedCornerShape(0.dp),
            color = Color.Transparent
        ) {
            val imageModifier = Modifier
            val coverTargetSize = rememberArtworkTargetSize(
                if (songs.size == 1) size else size * LargestSharedCoverFraction
            )

            when (songs.size) {
                1 -> {
                    SmartImage(
                        model = songs[0].albumArtUriString,
                        contentDescription = songs[0].title,
                        contentScale = ContentScale.Crop,
                        targetSize = coverTargetSize,
                        modifier = imageModifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
                2 -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SmartImage(
                            model = songs[0].albumArtUriString,
                            contentDescription = songs[0].title,
                            contentScale = ContentScale.Crop,
                            targetSize = coverTargetSize,
                            modifier = imageModifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                        )
                        SmartImage(
                            model = songs[1].albumArtUriString,
                            contentDescription = songs[1].title,
                            contentScale = ContentScale.Crop,
                            targetSize = coverTargetSize,
                            modifier = imageModifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                        )
                    }
                }
                3 -> {
                    Layout(
                        content = {
                            songs.take(3).forEach { song ->
                                SmartImage(
                                    model = song.albumArtUriString,
                                    contentDescription = song.title,
                                    contentScale = ContentScale.Crop,
                                    targetSize = coverTargetSize,
                                    modifier = imageModifier.clip(CircleShape)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    ) { measurables, constraints ->
                        val separation = 2.dp.toPx()
                        val itemSize = floor((constraints.maxWidth * 2f / (2f + sqrt(3f))) - separation).toInt()


                        val placeables = measurables.map {
                            it.measure(
                                constraints.copy(
                                    minWidth = itemSize, maxWidth = itemSize,
                                    minHeight = itemSize, maxHeight = itemSize
                                )
                            )
                        }

                        val L = itemSize + separation
                        val h = L * sqrt(3f) / 2f

                        val collageHeight = h + itemSize
                        val collageWidth = L + itemSize

                        val offsetX = ((constraints.maxWidth - collageWidth) / 2f).toInt()
                        val offsetY = ((constraints.maxHeight - collageHeight) / 2f).toInt()


                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeables[0].placeRelative(
                                x = (offsetX + (collageWidth - itemSize) / 2f).toInt(),
                                y = offsetY
                            )
                            placeables[1].placeRelative(
                                x = offsetX,
                                y = (offsetY + h).toInt()
                            )
                            placeables[2].placeRelative(
                                x = (offsetX + L).toInt(),
                                y = (offsetY + h).toInt()
                            )
                        }
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            SmartImage(
                                model = songs[0].albumArtUriString,
                                contentDescription = songs[0].title,
                                contentScale = ContentScale.Crop,
                                targetSize = coverTargetSize,
                                modifier = imageModifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                            )
                            SmartImage(
                                model = songs[1].albumArtUriString,
                                contentDescription = songs[1].title,
                                contentScale = ContentScale.Crop,
                                targetSize = coverTargetSize,
                                modifier = imageModifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                            )
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            SmartImage(
                                model = songs[2].albumArtUriString,
                                contentDescription = songs[2].title,
                                contentScale = ContentScale.Crop,
                                targetSize = coverTargetSize,
                                modifier = imageModifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                            )
                            SmartImage(
                                model = songs[3].albumArtUriString,
                                contentDescription = songs[3].title,
                                contentScale = ContentScale.Crop,
                                targetSize = coverTargetSize,
                                modifier = imageModifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }
            }
        }
    }
}
