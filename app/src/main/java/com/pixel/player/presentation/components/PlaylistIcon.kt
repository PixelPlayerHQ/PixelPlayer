package com.pixel.player.presentation.components

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MicExternalOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.pixel.player.R
import com.pixel.player.data.playlist.DEFAULT_PLAYLIST_ICON
import com.pixel.player.data.playlist.PlaylistIconFit
import com.pixel.player.data.playlist.checkPlaylistIcon
import com.pixel.player.data.playlist.isCustomPlaylistIcon
import com.pixel.player.presentation.utils.rememberPickerLauncher

private val BuiltInPlaylistIcons =
    listOf(DEFAULT_PLAYLIST_ICON, "Headphones", "Album", "Mic", "Speaker", "Favorite", "Piano", "Queue")

private fun builtInPlaylistIcon(name: String?): ImageVector = when (name) {
    "Headphones" -> Icons.Rounded.Headphones
    "Album" -> Icons.Rounded.Album
    "Mic" -> Icons.Rounded.MicExternalOn
    "Speaker" -> Icons.Rounded.Speaker
    "Favorite" -> Icons.Rounded.Favorite
    "Piano" -> Icons.Rounded.Piano
    "Queue" -> Icons.AutoMirrored.Rounded.QueueMusic
    else -> Icons.Rounded.MusicNote
}

/**
 * The icon [name] of a playlist cover in the color [tint]: a built-in one, or the silhouette of the
 * user's image. An image that is gone is replaced by the default icon.
 *
 * @param modifier has to give the icon its size.
 */
@Composable
fun PlaylistIcon(name: String?, tint: Color, modifier: Modifier = Modifier) {
    if (name != null && isCustomPlaylistIcon(name)) {
        AsyncImage(
            model = name,
            contentDescription = null,
            modifier = modifier,
            error = rememberVectorPainter(builtInPlaylistIcon(DEFAULT_PLAYLIST_ICON)),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint)
        )
    } else {
        Icon(
            imageVector = builtInPlaylistIcon(name),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}

/** The built-in icons for a playlist cover and, after them, one the user makes of an image. */
@Composable
internal fun PlaylistIconPicker(
    selectedIconName: String?,
    onIconChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentOnIconChange by rememberUpdatedState(onIconChange)
    var pickedImage by rememberSaveable { mutableStateOf<Uri?>(null) }
    var rejection by rememberSaveable { mutableStateOf<PlaylistIconFit?>(null) }
    val imagePicker = rememberPickerLauncher(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) pickedImage = uri
    }

    LaunchedEffect(pickedImage) {
        val image = pickedImage ?: return@LaunchedEffect
        val fit = checkPlaylistIcon(context, image)
        rejection = fit.takeIf { it != PlaylistIconFit.USABLE }
        if (fit == PlaylistIconFit.USABLE) currentOnIconChange(image.toString())
        pickedImage = null
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            BuiltInPlaylistIcons.forEach { iconName ->
                IconSwatch(
                    isSelected = selectedIconName == iconName,
                    onClick = {
                        // An image still being checked would replace this choice.
                        pickedImage = null
                        rejection = null
                        onIconChange(iconName)
                    }
                ) { tint ->
                    PlaylistIcon(name = iconName, tint = tint, modifier = Modifier.size(24.dp))
                }
            }

            val customIcon = selectedIconName?.takeIf(::isCustomPlaylistIcon)
            IconSwatch(
                isSelected = customIcon != null,
                onClick = { imagePicker.launch("image/*") },
                description = stringResource(R.string.playlist_icon_custom)
            ) { tint ->
                if (customIcon != null) {
                    PlaylistIcon(name = customIcon, tint = tint, modifier = Modifier.size(24.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = tint
                    )
                }
            }
        }

        Text(
            text = stringResource(
                when (rejection) {
                    PlaylistIconFit.NO_TRANSPARENCY -> R.string.playlist_icon_needs_transparency
                    PlaylistIconFit.UNUSABLE -> R.string.playlist_icon_unusable
                    PlaylistIconFit.USABLE, null -> R.string.playlist_icon_custom_hint
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (rejection == null) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun IconSwatch(
    isSelected: Boolean,
    onClick: () -> Unit,
    description: String? = null,
    icon: @Composable (tint: Color) -> Unit
) {
    val cornerRadius by animateDpAsState(targetValue = if (isSelected) 12.dp else 24.dp, label = "CornerRadius")
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .clickable(onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        icon(if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
    }
}
