package com.pixel.player.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.BulkTagEditProgress
import kotlinx.coroutines.flow.StateFlow

/**
 * Pill that counts the songs of a running bulk tag edit. It has no pointer handling, so taps reach
 * what is below it, and is the only one to collect [progress], so a tick recomposes nothing else.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BulkTagEditStatus(progress: StateFlow<BulkTagEditProgress?>, modifier: Modifier = Modifier) {
    val running by progress.collectAsStateWithLifecycle()
    // What the pill shows while it fades out.
    val last = remember { Ref<BulkTagEditProgress>() }
    running?.let { last.value = it }
    val shown = running ?: last.value ?: return

    AnimatedVisibility(
        visible = running != null,
        modifier = modifier,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.85f),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.85f)
    ) {
        val colors = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val stroke = remember(density) {
            Stroke(width = with(density) { 2.5.dp.toPx() }, cap = StrokeCap.Round)
        }
        Row(
            modifier = Modifier
                .padding(vertical = 8.dp)
                .shadow(elevation = 3.dp, shape = CircleShape)
                .background(colors.surfaceContainerHigh, CircleShape)
                .heightIn(min = 36.dp)
                .padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularWavyProgressIndicator(
                progress = { (shown.current - 1).toFloat() / shown.total },
                modifier = Modifier.size(22.dp),
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
                stroke = stroke,
                trackStroke = stroke,
                wavelength = 8.dp
            )
            Text(
                text = stringResource(R.string.bulk_tag_edit_progress, shown.current, shown.total),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
