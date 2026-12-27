package com.pixel.player.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.pixel.player.R
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import coil.size.Size
import com.pixel.player.data.image.withNavidromeCoverSize
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.presentation.components.scoped.PrefetchAlbumNeighbors
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.first

import com.pixel.player.data.preferences.AlbumArtQuality
import kotlin.math.abs

private const val SETTLED_PAGE_OFFSET_EPSILON = 0.001f

@Composable
fun AlbumCarouselSection(
    currentSong: Song?,
    queue: ImmutableList<Song>,
    expansionFraction: Float,
    currentMediaItemIndex: Int = -1,
    requestedScrollIndex: Int? = null,
    onSongSelected: (Song, Int) -> Unit,
    onAlbumClick: (Song) -> Unit = {},
    modifier: Modifier = Modifier,
    carouselStyle: String = CarouselStyle.NO_PEEK,
    itemSpacing: Dp = 8.dp,
    albumArtQuality: AlbumArtQuality = AlbumArtQuality.HIGH,
    carouselWidthOverride: Dp? = null,
    /** Double-tap on the start or end third of the current cover; `true` means forward. */
    onCoverDoubleTap: ((forward: Boolean) -> Unit)? = null,
    coverCornerRadius: Dp = 24.dp,
    /** Crops the cover to the whole page instead of showing it as a square. */
    coverFillsPage: Boolean = false
) {
    if (queue.isEmpty()) return
    val latestOnAlbumClick by rememberUpdatedState(onAlbumClick)
    val latestOnCoverDoubleTap by rememberUpdatedState(onCoverDoubleTap)
    val coverDoubleTapEnabled = onCoverDoubleTap != null
    val seekBackLabel = stringResource(R.string.player_cover_seek_back_cd)
    val seekForwardLabel = stringResource(R.string.player_cover_seek_forward_cd)

    val initialIndex = remember(currentSong?.id, currentMediaItemIndex, queue) {
        resolveCurrentQueueIndex(
            currentSong = currentSong,
            currentMediaItemIndex = currentMediaItemIndex,
            queue = queue
        )
    }

    val pagerState = rememberPagerState(initialPage = initialIndex) { queue.size }

    val targetSize = remember(albumArtQuality) {
        if (albumArtQuality.maxSize == 0) SafeOriginalAlbumArtSize
        else Size(albumArtQuality.maxSize, albumArtQuality.maxSize)
    }

    val currentSongIndex = remember(currentSong?.id, currentMediaItemIndex, queue) {
        resolveCurrentQueueIndex(
            currentSong = currentSong,
            currentMediaItemIndex = currentMediaItemIndex,
            queue = queue
        )
    }
    val requestedTargetIndex = remember(requestedScrollIndex, queue) {
        requestedScrollIndex?.takeIf { it in queue.indices }
    }
    val effectiveTargetIndex = requestedTargetIndex ?: currentSongIndex
    val carouselItemKeys = remember(queue) {
        buildQueueOccurrenceKeys(queue)
    }

    PrefetchAlbumNeighbors(
        isActive = expansionFraction > 0.08f,
        pagerState = pagerState,
        queue = queue,
        radius = 1,
        targetSize = targetSize,
        anchorIndex = effectiveTargetIndex,
        navidromeCoverSizePx = albumArtQuality.maxSize
    )
    // Scrolls this section runs itself: skips, and the snap when the queue shifts around the
    // playing song. A counter rather than a flag, because a cancelled scroll's cleanup can run
    // after the scroll that replaced it has already started.
    var ownScrollsInFlight by remember { mutableIntStateOf(0) }
    var lastSettledSongId by remember { mutableStateOf(currentSong?.id) }

    // A settle only picks a song after a scroll this section didn't start. User drags come
    // through the pager's interaction source. Accessibility page actions, keyboard and mouse-wheel
    // scrolls emit no DragInteraction, so any scroll that runs while none of ours does counts too.
    var isUserDragging by remember { mutableStateOf(false) }
    var userScrollSettlePending by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isUserDragging = true
                    userScrollSettlePending = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> isUserDragging = false
            }
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress && ownScrollsInFlight == 0 }
            .filter { it }
            .collect { userScrollSettlePending = true }
    }

    // Player -> Carousel. Each new target cancels the in-flight animation (the pager's
    // MutatorMutex) and animates on from the current position, so a burst of skips keeps moving.
    // Only an active user drag is waited for; waiting for our own just-cancelled scroll to go
    // idle stalled the carousel until the taps stopped. The request is not a key: it is dropped as
    // soon as the player reaches its song, which must not start the scroll there over again.
    LaunchedEffect(effectiveTargetIndex, queue) {
        if (isUserDragging) {
            snapshotFlow { isUserDragging }.first { !it }
        }

        val currentPage = pagerState.currentPage
        // A scroll cancelled past the halfway point already reports the target as its current
        // page, so also finish it when it was left between pages.
        val isBetweenPages =
            abs(pagerState.currentPageOffsetFraction) > SETTLED_PAGE_OFFSET_EPSILON
        if (currentPage != effectiveTargetIndex || isBetweenPages) {
            val isShiftOnly = currentSong?.id != null &&
                              currentSong.id == lastSettledSongId &&
                              requestedTargetIndex == null

            ownScrollsInFlight++
            try {
                if (isShiftOnly) {
                    pagerState.scrollToPage(effectiveTargetIndex)
                } else {
                    pagerState.animateScrollToPage(effectiveTargetIndex, animationSpec = spring())
                }
            } finally {
                ownScrollsInFlight--
            }
        }
        lastSettledSongId = queue.getOrNull(effectiveTargetIndex)?.id
    }

    val hapticFeedback = LocalHapticFeedback.current
    LaunchedEffect(pagerState, currentSongIndex, queue) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                // Only a settle that follows a user scroll picks a song. The player already drove
                // this section's own scrolls, and a skip burst cancels them on intermediate pages.
                if (!userScrollSettlePending) return@collect
                userScrollSettlePending = false
                val settled = pagerState.currentPage
                if (settled != currentSongIndex) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    queue.getOrNull(settled)?.let { onSongSelected(it, settled) }
                }
            }
    }

    val density = LocalDensity.current
    var measuredWidthDp by remember { mutableStateOf(carouselWidthOverride ?: 0.dp) }
    val availableWidth = carouselWidthOverride ?: measuredWidthDp

    Box(
        modifier = if (carouselWidthOverride != null) {
            modifier
        } else {
            modifier.onSizeChanged { size ->
                val nextWidth = with(density) { size.width.toDp() }
                if (nextWidth != measuredWidthDp) measuredWidthDp = nextWidth
            }
        }
    ) {
        if (availableWidth <= 0.dp) return@Box
        ParallaxAlbumPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            itemSpacing = itemSpacing,
            itemCornerRadius = coverCornerRadius,
            carouselStyle = if (pagerState.pageCount == 1) CarouselStyle.NO_PEEK else carouselStyle,
            carouselWidth = availableWidth,
            itemKey = { index -> carouselItemKeys.getOrNull(index) ?: index },
            content = { index ->
                val song = queue[index]
                // An edit can move the same song to another album while this page stays up.
                val latestSong by rememberUpdatedState(song)
                val coverUri = remember(song.albumArtUriString, albumArtQuality) {
                    song.albumArtUriString?.withNavidromeCoverSize(albumArtQuality.maxSize)
                }
                val isFocusedItem by remember(pagerState, index) {
                    derivedStateOf { pagerState.currentPage == index }
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val canOpenAlbum = isFocusedItem && song.albumId != -1L
                    Box(
                        Modifier
                            .then(if (coverFillsPage) Modifier.fillMaxSize() else Modifier.aspectRatio(1f))
                            .clip(RoundedCornerShape(coverCornerRadius))
                            .then(
                                if (coverDoubleTapEnabled && isFocusedItem) {
                                    // A double tap on the outer thirds seeks; a single tap
                                    // still opens the album, once the double-tap window passes.
                                    Modifier
                                        .semantics {
                                            if (canOpenAlbum) {
                                                onClick { latestOnAlbumClick(song); true }
                                            }
                                            customActions = listOf(
                                                CustomAccessibilityAction(seekBackLabel) {
                                                    latestOnCoverDoubleTap?.invoke(false); true
                                                },
                                                CustomAccessibilityAction(seekForwardLabel) {
                                                    latestOnCoverDoubleTap?.invoke(true); true
                                                }
                                            )
                                        }
                                        .pointerInput(song.id, canOpenAlbum) {
                                        detectTapGestures(
                                            onTap = { if (canOpenAlbum) latestOnAlbumClick(latestSong) },
                                            onDoubleTap = { offset ->
                                                val third = size.width / 3f
                                                when {
                                                    offset.x < third -> latestOnCoverDoubleTap?.invoke(false)
                                                    offset.x > third * 2f -> latestOnCoverDoubleTap?.invoke(true)
                                                    else -> Unit
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    Modifier.clickable(
                                        enabled = canOpenAlbum,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { onAlbumClick(song) }
                                    )
                                }
                            )
                    ) {
                        OptimizedAlbumArt(
                            uri = coverUri,
                            title = song.title,
                            modifier = Modifier.fillMaxSize(),
                            targetSize = targetSize
                        )
                    }
                }
            }
        )
    }
}

private fun resolveCurrentQueueIndex(
    currentSong: Song?,
    currentMediaItemIndex: Int,
    queue: ImmutableList<Song>
): Int {
    val songId = currentSong?.id ?: return 0
    if (currentMediaItemIndex in queue.indices && queue[currentMediaItemIndex].id == songId) {
        return currentMediaItemIndex
    }
    return queue.indexOfFirst { it.id == songId }
        .takeIf { it >= 0 }
        ?: queue.indexOf(currentSong)
            .takeIf { it >= 0 }
        ?: 0
}

private fun buildQueueOccurrenceKeys(queue: ImmutableList<Song>): List<Any> {
    val occurrencesBySongId = HashMap<String, Int>((queue.size * 4) / 3 + 1)
    return ArrayList<Any>(queue.size).apply {
        for (i in 0 until queue.size) {
            val songId = queue[i].id
            val occurrence = occurrencesBySongId[songId] ?: 0
            occurrencesBySongId[songId] = occurrence + 1
            // Avoid String template allocations for the common case where each song appears once.
            add(if (occurrence == 0) songId else "${songId}#$occurrence")
        }
    }
}
