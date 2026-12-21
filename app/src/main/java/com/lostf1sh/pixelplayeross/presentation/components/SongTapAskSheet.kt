package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.SongTapAction
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel

/**
 * Sheet shown when the Song tap action setting is "Ask me": tapping a song in
 * a list while another song is current offers Play now, Play next and Add to
 * queue. Hosted once at app level; driven by [PlayerViewModel.pendingSongTap].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongTapAskSheet(playerViewModel: PlayerViewModel) {
    val pending by playerViewModel.pendingSongTap.collectAsStateWithLifecycle()
    val tap = pending ?: return
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = { playerViewModel.dismissPendingSongTap() },
        sheetState = sheetState
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                text = tap.song.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.setcat_song_tap_action_play_now)) },
                modifier = Modifier.clickable {
                    playerViewModel.resolvePendingSongTap(SongTapAction.PLAY_NOW)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.setcat_swipe_to_queue_next)) },
                modifier = Modifier.clickable {
                    playerViewModel.resolvePendingSongTap(SongTapAction.PLAY_NEXT)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.setcat_swipe_to_queue_add)) },
                modifier = Modifier.clickable {
                    playerViewModel.resolvePendingSongTap(SongTapAction.ADD_TO_QUEUE)
                }
            )
        }
    }
}
