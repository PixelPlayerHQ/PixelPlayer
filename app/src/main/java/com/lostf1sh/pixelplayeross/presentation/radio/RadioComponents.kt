package com.lostf1sh.pixelplayeross.presentation.radio

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.radio.RadioStation
import com.lostf1sh.pixelplayeross.data.radio.RadioStationMedia
import com.lostf1sh.pixelplayeross.utils.AudioMetaUtils
import java.util.Locale

/** Station logo; the radio glyph stands in while it loads or when the station has none. */
@Composable
fun RadioStationArtwork(
    favicon: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    var loaded by remember(favicon) { mutableStateOf(false) }
    val context = LocalContext.current
    val pixelSize = with(LocalDensity.current) { size.roundToPx() }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (loaded) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.secondaryContainer
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Icon(
                imageVector = Icons.Rounded.Radio,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(size * 0.45f),
            )
        }
        if (favicon != null) {
            val request = remember(favicon, pixelSize) {
                ImageRequest.Builder(context)
                    .data(favicon)
                    .size(pixelSize.coerceAtLeast(1))
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

/** Station row: logo, name, description; tapping plays, the menu opens the station sheet. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RadioStationRow(
    station: RadioStation,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onPlay: (RadioStation) -> Unit,
    onShowDetails: (RadioStation) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.radio_action_play),
                onLongClickLabel = stringResource(R.string.radio_action_details),
                onClick = { onPlay(station) },
                onLongClick = { onShowDetails(station) },
            ),
        color = if (isCurrent) colors.secondaryContainer else colors.surfaceContainerLow,
        contentColor = if (isCurrent) colors.onSecondaryContainer else colors.onSurface,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 72.dp)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioStationArtwork(favicon = station.favicon, size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = station.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = radioStationSubtitle(station),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCurrent) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isCurrent) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = stringResource(R.string.radio_now_playing),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            IconButton(onClick = { onToggleFavorite(station) }) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.radio_action_unfavorite else R.string.radio_action_favorite
                    ),
                    tint = if (isFavorite) colors.primary else colors.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onShowDetails(station) }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.radio_action_details),
                )
            }
        }
    }
}

/** Square station tile for the horizontal favorites and recents rows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RadioStationTile(
    station: RadioStation,
    isCurrent: Boolean,
    onPlay: (RadioStation) -> Unit,
    onShowDetails: (RadioStation) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(112.dp)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.radio_action_play),
                onLongClickLabel = stringResource(R.string.radio_action_details),
                onClick = { onPlay(station) },
                onLongClick = { onShowDetails(station) },
            )
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            RadioStationArtwork(
                favicon = station.favicon,
                size = 104.dp,
                shape = RoundedCornerShape(if (isCurrent) 52.dp else 24.dp),
            )
            if (isCurrent) {
                RadioLiveChip(
                    isLive = true,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp),
                )
            }
        }
        Spacer(Modifier.size(6.dp))
        Text(
            text = station.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * "LIVE" badge. The dot pulses while [isLive] and the stream is playing; the pulse runs in the
 * draw phase and stops with the system's animator scale.
 */
@Composable
fun RadioLiveChip(
    isLive: Boolean,
    modifier: Modifier = Modifier,
    isPulsing: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.errorContainer,
    contentColor: Color = MaterialTheme.colorScheme.onErrorContainer,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dotModifier = if (isPulsing) {
                val transition = rememberInfiniteTransition(label = "radioLivePulse")
                val pulseState = transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 0.35f,
                    animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
                    label = "radioLivePulseAlpha",
                )
                Modifier.graphicsLayer { alpha = pulseState.value }
            } else {
                Modifier
            }
            Box(
                modifier = dotModifier
                    .size(8.dp)
                    .background(if (isLive) MaterialTheme.colorScheme.error else contentColor, CircleShape),
            )
            Text(
                text = stringResource(R.string.radio_live),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Takes the seek bar's place in the full player for a live station: a LIVE badge and the
 * stream format, at the seek bar's height so the controls below do not move.
 */
@Composable
fun RadioLiveProgressSection(
    stationName: String,
    audioMimeType: String?,
    audioBitrate: Int?,
    isPlayingProvider: () -> Boolean,
    accentColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
) {
    val formatLabel = remember(audioMimeType, audioBitrate) { streamFormatLabel(audioMimeType, audioBitrate) }
    val isPulsing by remember(isVisible, isPlayingProvider) {
        derivedStateOf { isVisible && isPlayingProvider() }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 70.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        // A full track: a live stream always plays at its newest point.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.85f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioLiveChip(
                isLive = true,
                isPulsing = isPulsing,
                containerColor = accentColor.copy(alpha = 0.18f),
                contentColor = contentColor,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stationName,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (formatLabel != null) {
                Text(
                    text = formatLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Country, first genres and stream format of a station, for list rows. */
fun radioStationSubtitle(station: RadioStation): String {
    val format = listOfNotNull(
        station.codec,
        station.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" },
    ).joinToString(" ")
    return listOf(RadioStationMedia.describe(station), format)
        .filter { it.isNotEmpty() && it != station.name }
        .joinToString(" · ")
}

private fun streamFormatLabel(mimeType: String?, bitrate: Int?): String? {
    val format = AudioMetaUtils.mimeTypeToFormat(mimeType).takeIf { it != "-" }?.uppercase(Locale.getDefault())
    val kbps = bitrate?.takeIf { it > 0 }?.let { "${it / 1000} kbps" }
    return listOfNotNull(kbps, format).joinToString(" \u2022 ").ifEmpty { null }
}
