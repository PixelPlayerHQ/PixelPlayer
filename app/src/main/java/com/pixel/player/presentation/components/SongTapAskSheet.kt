package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.SongTapAction
import com.pixel.player.presentation.viewmodel.PlayerViewModel

/**
 * Sheet shown when the Song tap action setting is "Ask me": tapping a song in
 * a list while another song is current offers Play now, Play next, Add to queue
 * and Play last. Hosted once at app level; driven by [PlayerViewModel.pendingSongTap].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongTapAskSheet(playerViewModel: PlayerViewModel) {
    val pending by playerViewModel.pendingSongTap.collectAsStateWithLifecycle()
    val tap = pending ?: return
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss = playerViewModel::dismissPendingSongTap)

    AppModalBottomSheet(
        onDismissRequest = playerViewModel::dismissPendingSongTap,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            SheetTitle(text = tap.song.title, maxLines = 2)
            SegmentedActionGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                SegmentedActionItem(
                    label = stringResource(R.string.setcat_song_tap_action_play_now),
                    icon = rememberVectorPainter(Icons.Rounded.PlayArrow),
                    onClick = { sheetCloser.close { playerViewModel.resolvePendingSongTap(SongTapAction.PLAY_NOW) } }
                )
                SegmentedActionItem(
                    label = stringResource(R.string.setcat_swipe_to_queue_next),
                    icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistPlay),
                    onClick = { sheetCloser.close { playerViewModel.resolvePendingSongTap(SongTapAction.PLAY_NEXT) } }
                )
                SegmentedActionItem(
                    label = stringResource(R.string.setcat_swipe_to_queue_add),
                    icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.QueueMusic),
                    onClick = { sheetCloser.close { playerViewModel.resolvePendingSongTap(SongTapAction.ADD_TO_QUEUE) } }
                )
                SegmentedActionItem(
                    label = stringResource(R.string.queue_play_last),
                    icon = rememberVectorPainter(Icons.Rounded.VerticalAlignBottom),
                    onClick = { sheetCloser.close { playerViewModel.resolvePendingSongTap(SongTapAction.PLAY_LAST) } }
                )
            }
        }
    }
}
