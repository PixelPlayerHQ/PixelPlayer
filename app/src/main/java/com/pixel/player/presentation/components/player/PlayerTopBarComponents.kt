package com.pixel.player.presentation.components.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.albumTitleMarquee
import com.pixel.player.presentation.components.subcomps.ExplicitBadge
import com.pixel.player.presentation.viewmodel.AudioOutputViewModel
import com.pixel.player.utils.builtInOutputLabel
import com.pixel.player.utils.deviceFormFactor

/**
 * How opaque secondary text in onPrimaryContainer is on the player and other primaryContainer
 * surfaces. Any less, and a light theme leaves small text under a contrast of 4.5:1.
 */
internal const val SecondaryOnPrimaryContainerAlpha = 0.85f

/**
 * "Playing from <source>" title for the full player's top bar. Falls back to [fallbackTitle]
 * when the queue has no nameable source; tappable when [onClick] is set.
 */
@Composable
internal fun PlayingFromHeader(
    source: QueueSource,
    fallbackTitle: String,
    contentColor: Color,
    secondaryContentColor: Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val label = source.label
    if (label == null) {
        Text(
            text = fallbackTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLargeEmphasized,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = modifier.padding(horizontal = 8.dp)
        )
        return
    }
    val openLabel = stringResource(R.string.player_playing_from_open_cd, label)
    Column(
        modifier = modifier
            // At least 48 dp to tap; the two short lines alone are about 36 dp tall.
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = stringResource(R.string.player_playing_from),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = secondaryContentColor
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLargeEmphasized,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = secondaryContentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** The song title and artist in the full player's top bar, while lyrics are shown in their place. */
@Composable
internal fun SongHeader(
    title: String,
    artist: String,
    isExplicit: Boolean,
    contentColor: Color,
    secondaryContentColor: Color,
    onArtistClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onArtistClick != null) Modifier.clickable(role = Role.Button, onClick = onArtistClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLargeEmphasized,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = Modifier.albumTitleMarquee(title)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isExplicit) {
                ExplicitBadge(tint = { secondaryContentColor }, size = 14.dp)
            }
            Text(
                text = artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = secondaryContentColor
            )
        }
    }
}

/**
 * Tonal chip naming where playback is heard, as on the Android 16 media card; opens the output
 * picker. The clickable [Surface] keeps a 48 dp touch target around the 36 dp pill.
 * Follows device changes only while [watching] (the full player is on screen); until the
 * device list arrives it falls back to this phone.
 */
@Composable
internal fun OutputDeviceChip(
    watching: Boolean,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxNameWidth: Dp = 112.dp,
    viewModel: AudioOutputViewModel = hiltViewModel()
) {
    DisposableEffect(viewModel, watching) {
        if (watching) viewModel.setPickerActive(true)
        onDispose { if (watching) viewModel.setPickerActive(false) }
    }
    val outputs by viewModel.outputs.collectAsStateWithLifecycle()
    val active = outputs.firstOrNull { it.isActive }
    val name = active?.name ?: stringResource(rememberBuiltInOutputLabel())
    val icon = active?.kind?.icon() ?: Icons.Rounded.PhoneAndroid
    val description = stringResource(R.string.player_output_chip_cd, name)

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.semantics { contentDescription = description }
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = maxNameWidth)
            )
        }
    }
}

/** The built-in speaker's label for this device, re-read when the configuration changes (fold). */
@Composable
private fun rememberBuiltInOutputLabel(): Int {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { context.deviceFormFactor().builtInOutputLabel }
}
