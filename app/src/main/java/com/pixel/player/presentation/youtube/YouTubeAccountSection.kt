package com.pixel.player.presentation.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubePlaylist
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** What Discover shows of the account's library. */
@Immutable
sealed interface YouTubeAccountSection {
    /** Nobody has looked yet whether there is an account. */
    data object Unknown : YouTubeAccountSection
    data object SignedOut : YouTubeAccountSection
    data object Expired : YouTubeAccountSection
    data object Loading : YouTubeAccountSection

    /** Without the liked songs, which have a card of their own. */
    data class Ready(val playlists: ImmutableList<YouTubeItem>) : YouTubeAccountSection
    data object Failed : YouTubeAccountSection
}

/** The entries of a library list, once each and without the liked songs, which are pinned above them. */
internal fun List<YouTubeItem>.withoutLikedSongs(): ImmutableList<YouTubeItem> =
    filter { it.id != YouTubeAccounts.LIKED_SONGS }.distinctBy { it.javaClass to it.id }.toImmutableList()

/** The liked songs as the playlist they are. [YouTubeArtwork] gives them a heart. */
@Composable
internal fun rememberLikedSongsItem(): YouTubeItem {
    val title = stringResource(R.string.youtube_liked_songs)
    return remember(title) { YouTubePlaylist(YouTubeAccounts.LIKED_SONGS, title) }
}

/** The account's library in Discover. Nothing at all without an account. */
internal fun LazyListScope.youTubeAccountSection(
    section: YouTubeAccountSection,
    actions: YouTubeActions,
    onShowAll: () -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
) {
    when (section) {
        YouTubeAccountSection.Unknown, YouTubeAccountSection.SignedOut -> Unit
        YouTubeAccountSection.Expired -> item(key = "account_expired", contentType = "youtube_notice") {
            YouTubeNotice(
                icon = Icons.Rounded.AccountCircle,
                text = stringResource(R.string.youtube_account_expired),
                actionLabel = stringResource(R.string.youtube_account_sign_in_again),
                onAction = onSignIn
            )
        }
        YouTubeAccountSection.Loading -> item(key = "account_loading", contentType = "youtube_loading_cards") {
            YouTubeCardsPlaceholder(Modifier.padding(top = 12.dp))
        }
        is YouTubeAccountSection.Ready -> {
            accountTitle(onShowAll)
            item(key = "account_cards", contentType = "youtube_cards") {
                val likedSongs = rememberLikedSongsItem()
                YouTubeCardRow(
                    items = remember(likedSongs, section) { (listOf(likedSongs) + section.playlists).toImmutableList() },
                    onItemClick = actions::open
                )
            }
        }
        YouTubeAccountSection.Failed -> {
            accountTitle(onShowAll)
            item(key = "account_failed", contentType = "youtube_notice") {
                YouTubeNotice(
                    icon = Icons.Rounded.WifiOff,
                    text = stringResource(R.string.youtube_account_library_failed),
                    actionLabel = stringResource(R.string.youtube_retry),
                    onAction = onRetry
                )
            }
        }
    }
}

private fun LazyListScope.accountTitle(onShowAll: () -> Unit) {
    item(key = "account_title", contentType = "youtube_section_title") {
        YouTubeSectionHeader(
            title = stringResource(R.string.youtube_account_library),
            onShowAll = onShowAll,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

/** One quiet line with something to do about it. With [onDismiss] it can be sent away. */
@Composable
internal fun YouTubeNotice(
    icon: ImageVector,
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .padding(start = 16.dp, top = 12.dp, end = 16.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(20.dp))
            .padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp)
        )
        TextButton(onClick = onAction) { Text(actionLabel) }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.youtube_account_hint_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
