package com.pixel.player.presentation.components.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import kotlinx.coroutines.launch

/**
 * Whether a "locate current song" control should show: the playing row exists in the list
 * ([targetIndex] ≥ 0) but none of it is on screen. A row only partly visible counts as visible.
 * [lastVisibleIndex] is -1 until the list is laid out; whether the row shows is unknown then.
 */
internal fun shouldOfferLocate(targetIndex: Int, firstVisibleIndex: Int, lastVisibleIndex: Int): Boolean =
    targetIndex >= 0 && lastVisibleIndex >= 0 &&
        (targetIndex < firstVisibleIndex || targetIndex > lastVisibleIndex)

/**
 * Small FAB for long song lists that scrolls the playing song back into view. It appears only
 * while that song is off screen; [targetIndex] is the playing row's item index in [listState]
 * (or -1), and [enabled] lets the screen hide it during selection or search.
 */
@Composable
fun LocateCurrentSongButton(
    listState: LazyListState,
    targetIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    scrollOffsetPx: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val latestTarget by rememberUpdatedState(targetIndex)
    val offerLocate by remember(listState) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            shouldOfferLocate(
                targetIndex = latestTarget,
                firstVisibleIndex = visible.firstOrNull()?.index ?: -1,
                lastVisibleIndex = visible.lastOrNull()?.index ?: -1
            )
        }
    }
    AnimatedVisibility(
        visible = enabled && offerLocate,
        modifier = modifier,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.6f),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.6f)
    ) {
        SmallFloatingActionButton(
            onClick = {
                val index = latestTarget
                if (index >= 0) scope.launch { listState.animateScrollToItem(index, scrollOffsetPx) }
            },
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Icon(
                imageVector = Icons.Rounded.MyLocation,
                contentDescription = stringResource(R.string.cd_locate_current_song)
            )
        }
    }
}
