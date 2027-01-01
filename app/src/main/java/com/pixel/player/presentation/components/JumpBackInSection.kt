package com.pixel.player.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.collections.immutable.ImmutableList

/** A shortcut in Pinned or Jump back in. */
@Immutable
sealed interface HomeMediaItem {
    val pin: HomePin
    val title: String
    val subtitle: String?
    val artworkModel: String?

    data class SongEntry(val song: Song) : HomeMediaItem {
        override val pin = HomePin.Song(song.id)
        override val title = song.title
        override val subtitle = song.displayArtist
        override val artworkModel = song.albumArtUriString
    }

    data class AlbumEntry(
        val albumId: Long,
        override val title: String,
        override val subtitle: String?,
        override val artworkModel: String?,
        /** The song the album is known from; its page is not always in the library. */
        val playedSong: Song? = null,
    ) : HomeMediaItem {
        override val pin = HomePin.Album(albumId)
    }

    data class PlaylistEntry(
        val playlistId: String,
        override val title: String,
        override val subtitle: String?,
        override val artworkModel: String?,
    ) : HomeMediaItem {
        override val pin = HomePin.Playlist(playlistId)
    }
}

/**
 * Albums of [recentSongs] (most recent first), one entry per album, at most [maxAlbums].
 * Songs without a real album (unknown id or blank title) are skipped. Server albums have
 * negative ids; only 0 and -1 stand for an unknown one.
 */
internal fun jumpBackInAlbums(recentSongs: List<Song>, maxAlbums: Int): List<HomeMediaItem.AlbumEntry> {
    if (maxAlbums <= 0) return emptyList()
    val seen = HashSet<Long>()
    val albums = ArrayList<HomeMediaItem.AlbumEntry>(maxAlbums)
    for (song in recentSongs) {
        if (song.albumId == 0L || song.albumId == -1L || song.album.isBlank() || !seen.add(song.albumId)) continue
        albums += HomeMediaItem.AlbumEntry(
            albumId = song.albumId,
            title = song.album,
            subtitle = song.albumArtist?.takeIf { it.isNotBlank() } ?: song.displayArtist,
            artworkModel = song.albumArtUriString,
            playedSong = song
        )
        if (albums.size == maxAlbums) break
    }
    return albums
}

/**
 * Jump back in entries: the last played playlist (if it still exists) ahead of the recently
 * played albums, [maxItems] in total.
 */
internal fun buildJumpBackInItems(
    recentSongs: List<Song>,
    lastPlaylist: Playlist?,
    lastPlaylistArtwork: String?,
    maxItems: Int = JumpBackInMaxItems,
): List<HomeMediaItem> {
    val playlist = lastPlaylist?.takeIf { it.songIds.isNotEmpty() }?.let {
        HomeMediaItem.PlaylistEntry(
            playlistId = it.id,
            title = it.name,
            subtitle = null,
            artworkModel = it.coverImageUri ?: lastPlaylistArtwork
        )
    }
    val albums = jumpBackInAlbums(recentSongs, maxItems - if (playlist != null) 1 else 0)
    return if (playlist != null) listOf(playlist) + albums else albums
}

internal const val JumpBackInMaxItems = 10

/** Jump back in needs at least two suggestions. A single explicit pin is still useful. */
internal const val JumpBackInMinItems = 2

private val LabelScrimFade = 48.dp

/**
 * Items grow as they scroll toward the start; the label fades with the item's size, read
 * in the draw phase. Only the Pinned section offers a long press to unpin.
 */
@Composable
internal fun HomeMediaCarousel(
    title: String,
    items: ImmutableList<HomeMediaItem>,
    onItemClick: (HomeMediaItem) -> Unit,
    modifier: Modifier = Modifier,
    onUnpin: ((HomePin) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val unpinLabel = if (onUnpin != null) stringResource(R.string.home_unpin) else null
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 20.dp),
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        val carouselState = rememberCarouselState { items.size }
        // Fades in above the label and stays level behind it, so white text is readable on a white
        // cover whatever the number of lines and the font size.
        val scrimFadePx = with(LocalDensity.current) { LabelScrimFade.toPx() }
        val scrimBrush = remember(scrimFadePx) {
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                endY = scrimFadePx
            )
        }
        HorizontalMultiBrowseCarousel(
            state = carouselState,
            preferredItemWidth = 184.dp,
            itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(208.dp)
        ) { index ->
            val item = items.getOrNull(index) ?: return@HorizontalMultiBrowseCarousel
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .maskClip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(
                        onClick = { onItemClick(item) },
                        onLongClickLabel = unpinLabel,
                        onLongClick = onUnpin?.let { unpin -> { unpin(item.pin) } }
                    )
            ) {
                SmartImage(
                    model = item.artworkModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    targetSize = Size(512, 512),
                    modifier = Modifier.fillMaxSize()
                )
                // Label and scrim fade out as the item shrinks toward the carousel's edges.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val info = carouselItemDrawInfo
                            val span = info.maxSize - info.minSize
                            alpha = if (span <= 0f) 1f else ((info.size - info.minSize) / span).coerceIn(0f, 1f)
                        }
                ) {
                    val kind = stringResource(
                        when (item) {
                            is HomeMediaItem.AlbumEntry -> R.string.library_m3e_album_kind
                            is HomeMediaItem.PlaylistEntry -> R.string.library_m3e_playlist_kind
                            is HomeMediaItem.SongEntry -> R.string.home_song_kind
                        }
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(30.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (item) {
                                is HomeMediaItem.AlbumEntry -> Icons.Rounded.Album
                                is HomeMediaItem.PlaylistEntry -> Icons.AutoMirrored.Rounded.PlaylistPlay
                                is HomeMediaItem.SongEntry -> Icons.Rounded.MusicNote
                            },
                            contentDescription = kind,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(scrimBrush)
                            .padding(start = 14.dp, top = LabelScrimFade, end = 14.dp, bottom = 14.dp)
                    ) {
                        Text(
                            text = when (item) {
                                is HomeMediaItem.AlbumEntry -> albumLabel(item.title)
                                is HomeMediaItem.PlaylistEntry -> item.title
                                is HomeMediaItem.SongEntry -> titleLabel(item.title)
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.subtitle?.let { artistLabel(it) } ?: kind,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
