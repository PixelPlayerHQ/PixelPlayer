package com.pixel.player.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Offers to undo for a moment after a song is taken out of the queue. */
@Composable
internal fun QueueUndoBar(
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val removedSongTitle by remember(playerViewModel) {
        playerViewModel.playerUiState
            .map { state -> state.lastRemovedQueueSong?.title?.takeIf { state.showQueueItemUndoBar } }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val shownTitle = rememberLastShown(removedSongTitle).orEmpty()

    AnimatedVisibility(
        visible = removedSongTitle != null,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 480.dp),
        enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it })
    ) {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.inverseSurface,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = shownTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inverseOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.presentation_batch_e_removed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inverseOnSurface.copy(alpha = 0.7f),
                )
                TextButton(
                    onClick = { playerViewModel.undoRemoveSongFromQueue() }
                ) {
                    Text(
                        text = stringResource(R.string.action_undo),
                        color = colors.inversePrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Dims the queue and lists [actions] over its lower end, which fades out so they stand out from
 * the rows and the toolbar. A tap beside the actions closes the menu.
 */
@Composable
internal fun BoxScope.QueueActionsMenu(
    visible: Boolean,
    onDismiss: () -> Unit,
    bottomPadding: Dp,
    actions: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, colors.surfaceContainerLowest)))
                .background(colors.scrim.copy(alpha = 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.cd_close),
                    onClick = onDismiss
                )
        )
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 }),
    ) {
        Column(
            modifier = Modifier.padding(bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = actions
        )
    }
}
