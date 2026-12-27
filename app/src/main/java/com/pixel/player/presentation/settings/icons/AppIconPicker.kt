package com.pixel.player.presentation.settings.icons

import com.pixel.player.presentation.screens.SettingsTextSpacing
import com.pixel.player.presentation.screens.settingsSubtitleStyle
import com.pixel.player.presentation.screens.settingsTitleStyle
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback

private const val IconsPerRow = 3

/** Visible part of an adaptive icon layer: the launcher masks the centre 72dp of 108dp. */
private const val AdaptiveLayerScale = 108f / 72f

/**
 * Appearance row that switches the launcher icon. Shows every [AppIcon] drawn from its own
 * adaptive-icon layers, with the current one marked.
 */
@Composable
fun AppIconSelectorItem(
    modifier: Modifier = Modifier,
    viewModel: AppIconViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = LocalActivity.current
    val selected by viewModel.selected.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is AppIconEvent.Changed -> {
                    activity?.let(event.icon::showInRecents)
                    resources.getString(
                        R.string.app_icon_changed_toast,
                        resources.getString(event.icon.labelRes)
                    )
                }
                AppIconEvent.Failed -> resources.getString(R.string.app_icon_change_failed_toast)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 16.dp).size(24.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_icon_title),
                        style = settingsTitleStyle(),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(SettingsTextSpacing))
                    Text(
                        text = stringResource(R.string.app_icon_subtitle),
                        style = settingsSubtitleStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.selectableGroup()
            ) {
                AppIcon.entries.chunked(IconsPerRow).forEach { rowIcons ->
                    Row(Modifier.fillMaxWidth()) {
                        rowIcons.forEach { icon ->
                            AppIconOption(
                                icon = icon,
                                selected = icon == selected,
                                onSelect = { viewModel.select(icon) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppIconOption(
    icon: AppIcon,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val hapticsConfig = LocalAppHapticsConfig.current
    val selection by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "appIconSelection"
    )
    val ringColor = MaterialTheme.colorScheme.primary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = {
                    performAppCompatHapticFeedback(view, hapticsConfig, HapticFeedbackConstantsCompat.CONTEXT_CLICK)
                    onSelect()
                }
            )
            .padding(vertical = 8.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(68.dp)
                    .graphicsLayer {
                        alpha = selection.coerceIn(0f, 1f)
                        scaleX = 0.85f + 0.15f * selection
                        scaleY = 0.85f + 0.15f * selection
                    }
                    .border(3.dp, ringColor, CircleShape)
            )
            AdaptiveIconPreview(
                icon = icon,
                size = 56.dp,
                modifier = Modifier.graphicsLayer {
                    val scale = 1f - 0.06f * selection
                    scaleX = scale
                    scaleY = scale
                }
            )
            if (selected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(icon.labelRes),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Draws [icon]'s adaptive layers the way a launcher with a circular mask shows them. */
@Composable
private fun AdaptiveIconPreview(icon: AppIcon, size: Dp, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
    ) {
        val layerSize = size * AdaptiveLayerScale
        Image(
            painter = painterResource(icon.backgroundRes),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.requiredSize(layerSize)
        )
        Image(
            painter = painterResource(icon.foregroundRes),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.requiredSize(layerSize)
        )
    }
}
