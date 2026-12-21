package com.lostf1sh.pixelplayeross.presentation.navidrome.playqueue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.NavidromeServerPlayQueue
import com.lostf1sh.pixelplayeross.presentation.components.QueueToolbarMenuButton
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.sharedPlayerViewModel
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans

private fun PlayerViewModel.playServerQueue(queue: NavidromeServerPlayQueue, queueName: String) =
    resumeQueue(queue.songs, queue.startIndex, queue.positionMs, queueName)

/** Queue menu entry: replaces the queue with the one saved on the server. Hidden when no server is connected. */
@Composable
fun ContinueFromServerMenuButton(
    onClick: () -> Unit,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    viewModel: NavidromePlayQueueViewModel = hiltViewModel()
) {
    val isAvailable by viewModel.isAvailable.collectAsStateWithLifecycle()
    if (!isAvailable) return
    val queueName = stringResource(R.string.subsonic_play_queue_source)
    QueueToolbarMenuButton(
        text = stringResource(R.string.subsonic_play_queue_continue),
        icon = Icons.Rounded.CloudDownload,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        onClick = {
            onClick()
            viewModel.continueFromServer { queue -> playerViewModel.playServerQueue(queue, queueName) }
        }
    )
}

/** Account screen card: the queue-saving switch and "Continue from server". */
@Composable
fun NavidromePlayQueueCard(
    shape: Shape,
    modifier: Modifier = Modifier,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    viewModel: NavidromePlayQueueViewModel = hiltViewModel()
) {
    val isSaveEnabled by viewModel.isSaveEnabled.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.subsonic_play_queue_sync_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.subsonic_play_queue_sync_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = RoundedSans,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(checked = isSaveEnabled, onCheckedChange = viewModel::setSaveEnabled)
            }
            Spacer(modifier = Modifier.height(12.dp))
            FilledTonalButton(
                onClick = {
                    viewModel.continueFromServer { queue ->
                        playerViewModel.playServerQueue(queue, resources.getString(R.string.subsonic_play_queue_source))
                    }
                },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.subsonic_play_queue_continue), fontFamily = RoundedSans)
            }
        }
    }
}
