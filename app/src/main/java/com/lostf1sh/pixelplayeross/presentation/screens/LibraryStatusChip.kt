package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.worker.SyncManager
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress

/** What the library status chip says. */
internal enum class LibraryStatus { Hidden, Syncing, UpToDate }

internal fun resolveLibraryStatus(syncing: Boolean, recentlyFinished: Boolean): LibraryStatus = when {
    syncing -> LibraryStatus.Syncing
    recentlyFinished -> LibraryStatus.UpToDate
    else -> LibraryStatus.Hidden
}

/**
 * Number of files to name in "Scanning N files", or null while the sync is in a phase that
 * isn't about files (lyrics, cache, cloud) or hasn't counted them yet.
 */
internal fun scanningFileCount(progress: SyncProgress): Int? = when (progress.phase) {
    SyncProgress.SyncPhase.FETCHING_MEDIASTORE,
    SyncProgress.SyncPhase.PROCESSING_FILES,
    SyncProgress.SyncPhase.SAVING_TO_DATABASE -> progress.totalCount.takeIf { it > 0 }
    else -> null
}

/**
 * Compact pill under the library action row: a wavy circular indicator and "Scanning 230
 * files" while a sync runs, then "Library up to date" for a moment once it is done.
 *
 * It takes no layout space (the list below never moves, issue #325) and has no pointer
 * handling, so taps reach the list. [SyncManager.syncProgress] is collected here only, so
 * progress ticks recompose this pill and nothing else.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryStatusChip(
    status: LibraryStatus,
    syncManager: SyncManager,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = status != LibraryStatus.Hidden,
        modifier = modifier
            .fillMaxWidth()
            // Report zero height to the parent and draw the content in place.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                layout(placeable.width, 0) { placeable.place(0, 0) }
            },
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.85f),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.85f)
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val colors = MaterialTheme.colorScheme
            // Plain background instead of Surface: a non-clickable Surface still swallows touches.
            val contentEnter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.6f)
            val contentExit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
            Row(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .shadow(elevation = 3.dp, shape = CircleShape)
                    .background(colors.surfaceContainerHigh, CircleShape)
                    .heightIn(min = 36.dp)
                    .padding(start = 8.dp, end = 14.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedContent(
                    targetState = status == LibraryStatus.UpToDate,
                    transitionSpec = { contentEnter togetherWith contentExit },
                    label = "libraryStatusContent"
                ) { upToDate ->
                    if (upToDate) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(colors.primary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            StatusText(stringResource(R.string.library_m3e_library_up_to_date))
                        }
                    } else {
                        SyncingContent(syncManager)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncingContent(syncManager: SyncManager) {
    val syncProgress by syncManager.syncProgress
        .collectAsStateWithLifecycle(initialValue = SyncProgress())
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val stroke = remember(density) {
        Stroke(width = with(density) { 2.5.dp.toPx() }, cap = StrokeCap.Round)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (syncProgress.hasProgress) {
            CircularWavyProgressIndicator(
                progress = { syncProgress.progress },
                modifier = Modifier.size(22.dp),
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
                stroke = stroke,
                trackStroke = stroke,
                wavelength = 8.dp
            )
        } else {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
                stroke = stroke,
                trackStroke = stroke,
                wavelength = 8.dp
            )
        }
        val fileCount = scanningFileCount(syncProgress)
        val label = when {
            fileCount != null -> pluralStringResource(R.plurals.library_m3e_scanning_files, fileCount, fileCount)
            else -> when (syncProgress.phase) {
                SyncProgress.SyncPhase.FETCHING_MEDIASTORE -> stringResource(R.string.sync_scanning)
                SyncProgress.SyncPhase.PROCESSING_FILES,
                SyncProgress.SyncPhase.SAVING_TO_DATABASE -> stringResource(R.string.sync_processing)
                SyncProgress.SyncPhase.SCANNING_LRC -> stringResource(R.string.library_background_sync_lyrics)
                SyncProgress.SyncPhase.CLEANING_CACHE -> stringResource(R.string.library_background_sync_cache)
                SyncProgress.SyncPhase.SYNCING_CLOUD -> stringResource(R.string.library_background_sync_cloud)
                else -> stringResource(R.string.sync_in_progress)
            }
        }
        StatusText(label)
    }
}

@Composable
private fun StatusText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
