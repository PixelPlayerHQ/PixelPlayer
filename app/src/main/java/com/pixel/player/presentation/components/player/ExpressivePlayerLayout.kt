package com.pixel.player.presentation.components.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.AlbumArtQuality
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.data.preferences.FullPlayerLoadingTweaks
import com.pixel.player.data.preferences.PlayerToolbarButton
import com.pixel.player.presentation.components.AlbumCarouselSection
import com.pixel.player.presentation.components.LocalMaterialTheme
import com.pixel.player.presentation.components.scoped.animatePlayerColorAsState
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import com.pixel.player.ui.theme.LocalStatusBarOverlay
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList

internal val ExpressiveTransportHeight = 96.dp
internal const val EXPRESSIVE_PLAY_PAUSE_WEIGHT = 2.2f

private val SideMargin = 24.dp
private val SquareCoverSpacing = 8.dp
private val SquareCoverCorner = 24.dp
private val TitleProgressSpacing = 4.dp
private const val SQUARE_COVER_MS = 450

/** A wide cover may be this much taller than it is wide, which crops a little off its sides. */
private const val MAX_WIDE_COVER_RATIO = 1.15f

/** The part of the wide cover's height over which it fades into the player. */
private const val MELT_FRACTION = 0.25f
private const val MELT_STEPS = 8

/** Black this strong keeps white text at a contrast of 4.5:1, even on a white cover. */
private const val TOP_SCRIM_ALPHA = 0.6f
private val TopScrimFade = 40.dp

private const val COMPACT_WIDTH_DP = 600
private const val MIN_HEIGHT_TO_WIDTH = 1.35f

/** Whether a window is an upright phone with room for the expressive player. */
internal fun fitsExpressivePlayer(window: DpSize, fontScale: Float): Boolean =
    window.width < COMPACT_WIDTH_DP.dp &&
        window.height >= window.width * MIN_HEIGHT_TO_WIDTH &&
        window.height >= 560.dp + 80.dp * fontScale

/**
 * Where the cover is in the expressive player, in pixels.
 *
 * @property infoLimit the lowest place where the song details can start with everything below them
 * still on screen.
 */
internal data class ExpressiveCoverPlacement(
    val wideHeight: Int,
    val squareSide: Int,
    val squareTop: Int,
    val infoLimit: Int
)

/**
 * The cover gets what the details and controls leave: [wideHeight][ExpressiveCoverPlacement.wideHeight]
 * from the top of the screen, or a square between the top bar and the details.
 */
internal fun placeExpressiveCover(
    width: Int,
    height: Int,
    topBarHeight: Int,
    bottomInset: Int,
    infoHeight: Int,
    sideMargin: Int,
    spacing: Int
): ExpressiveCoverPlacement {
    val infoLimit = (height - bottomInset - infoHeight).coerceAtLeast(0)
    val squareTop = topBarHeight + spacing
    return ExpressiveCoverPlacement(
        wideHeight = minOf((width * MAX_WIDE_COVER_RATIO).roundToInt(), infoLimit),
        squareSide = minOf(width - 2 * sideMargin, infoLimit - spacing - squareTop).coerceAtLeast(0),
        squareTop = squareTop,
        infoLimit = infoLimit
    )
}

/**
 * The full player with its cover up to the edges of the screen, under the status bar and the top
 * bar. With [isSquareCover] the cover is inset instead. [cover] gets how far it is on the way from
 * the one (0) to the other (1), to be read only while measuring and drawing.
 */
@Composable
internal fun ExpressivePlayerContent(
    isSquareCover: Boolean,
    paddingValues: PaddingValues,
    backgroundColor: Color,
    isOnCoverBackdrop: Boolean,
    cover: @Composable (squareness: State<Float>) -> Unit,
    songMetadata: @Composable () -> Unit,
    playerProgress: @Composable () -> Unit,
    controls: @Composable () -> Unit
) {
    val squareness = animateFloatAsState(
        targetValue = if (isSquareCover) 1f else 0f,
        animationSpec = tween(SQUARE_COVER_MS, easing = FastOutSlowInEasing),
        label = "expressiveCoverSquareness"
    )
    val background = animatePlayerColorAsState(backgroundColor)

    Layout(
        content = {
            Box(
                Modifier.meltingCover(
                    squareness = squareness,
                    background = background,
                    isOnCoverBackdrop = isOnCoverBackdrop,
                    topBarHeight = paddingValues.calculateTopPadding()
                )
            ) {
                cover(squareness)
            }
            Box { songMetadata() }
            Box { playerProgress() }
            Box { controls() }
        },
        modifier = Modifier.fillMaxSize()
    ) { (coverMeasurable, metadataMeasurable, progressMeasurable, controlsMeasurable), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = SideMargin.roundToPx()
        val infoWidth = (width - 2 * margin).coerceAtLeast(0)
        val infoConstraints = Constraints(minWidth = infoWidth, maxWidth = infoWidth)
        val metadata = metadataMeasurable.measure(infoConstraints)
        val progress = progressMeasurable.measure(infoConstraints)
        val controlsPlaceable = controlsMeasurable.measure(infoConstraints)
        val titleSpacing = TitleProgressSpacing.roundToPx()

        val placement = placeExpressiveCover(
            width = width,
            height = height,
            topBarHeight = paddingValues.calculateTopPadding().roundToPx(),
            bottomInset = paddingValues.calculateBottomPadding().roundToPx(),
            infoHeight = metadata.height + titleSpacing + progress.height + controlsPlaceable.height,
            sideMargin = margin,
            spacing = SquareCoverSpacing.roundToPx()
        )
        val square = squareness.value
        val coverWidth = lerp(width, placement.squareSide, square)
        val coverHeight = lerp(placement.wideHeight, placement.squareSide, square)
        val coverTop = lerp(0, placement.squareTop, square)
        val coverPlaceable = coverMeasurable.measure(Constraints.fixed(coverWidth, coverHeight))

        val infoTop = coverTop + coverHeight + lerp(0, SquareCoverSpacing.roundToPx(), square)
        // Room that is left goes above the details, above the controls and below them.
        val share = ((placement.infoLimit - infoTop) / 3).coerceAtLeast(0)

        layout(width, height) {
            coverPlaceable.place((width - coverWidth) / 2, coverTop)
            val metadataTop = minOf(infoTop, placement.infoLimit) + share
            metadata.place(margin, metadataTop)
            val progressTop = metadataTop + metadata.height + titleSpacing
            progress.place(margin, progressTop)
            controlsPlaceable.place(margin, progressTop + progress.height + share)
        }
    }
}

/**
 * Darkens the top of a wide cover for the bars above it and lets its lower part fade into the
 * player. Over a plain [background] the fade is a gradient in that color, which needs no offscreen
 * buffer. The blurred backdrop has no single color, so there the cover itself becomes transparent;
 * its buffer is only drawn again when the cover changes.
 */
private fun Modifier.meltingCover(
    squareness: State<Float>,
    background: State<Color>,
    isOnCoverBackdrop: Boolean,
    topBarHeight: Dp
): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (isOnCoverBackdrop && squareness.value < 1f) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithCache {
        val meltTop = size.height * (1f - MELT_FRACTION)
        val melt = Brush.verticalGradient(*MeltStops, startY = meltTop, endY = size.height)
        val meltSize = Size(size.width, size.height - meltTop)
        val scrimHeight = (topBarHeight + TopScrimFade).toPx()
        val scrim = Brush.verticalGradient(
            0f to Color.Black.copy(alpha = TOP_SCRIM_ALPHA),
            topBarHeight.toPx() / scrimHeight to Color.Black.copy(alpha = TOP_SCRIM_ALPHA),
            1f to Color.Transparent,
            startY = 0f,
            endY = scrimHeight
        )
        val scrimSize = Size(size.width, minOf(scrimHeight, size.height))
        var tintColor = Color.Unspecified
        var tint: ColorFilter? = null

        onDrawWithContent {
            drawContent()
            val strength = 1f - squareness.value
            if (strength <= 0f) return@onDrawWithContent
            drawRect(brush = scrim, size = scrimSize, alpha = strength)
            if (isOnCoverBackdrop) {
                drawRect(
                    brush = melt,
                    topLeft = Offset(0f, meltTop),
                    size = meltSize,
                    alpha = strength,
                    blendMode = BlendMode.DstOut
                )
            } else {
                val color = background.value
                if (color != tintColor) {
                    tintColor = color
                    tint = ColorFilter.tint(color)
                }
                drawRect(
                    brush = melt,
                    topLeft = Offset(0f, meltTop),
                    size = meltSize,
                    alpha = strength,
                    colorFilter = tint
                )
            }
        }
    }

/** Eased at both ends, so that neither the start of the fade nor the edge of the cover shows. */
private val MeltStops: Array<Pair<Float, Color>> = Array(MELT_STEPS + 1) { step ->
    val position = step / MELT_STEPS.toFloat()
    position to Color.Black.copy(alpha = position * position * (3f - 2f * position))
}

/** The covers of the queue for [ExpressivePlayerContent], one page as large as the space it gets. */
@Composable
internal fun ExpressiveCoverSection(
    gate: SectionGate,
    squareness: State<Float>,
    song: Song,
    currentPlaybackQueue: ImmutableList<Song>,
    currentMediaItemIndex: Int,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean,
    placeholderColor: Color,
    placeholderOnColor: Color,
    albumArtQuality: AlbumArtQuality,
    requestedScrollIndex: Int?,
    onSongSelected: (Song, Int) -> Unit,
    onAlbumClick: (Song) -> Unit,
    onCoverSeek: ((forward: Boolean) -> Unit)?
) {
    val coverSeek = rememberCoverSeekGesture(onCoverSeek, currentSheetState)
    val pausedScale = pausedCoverScaleAsState(isPlayingProvider, playWhenReadyProvider)
    // While the cover moves it is clipped as a whole, below; the pages have corners only at rest.
    val isSquareAtRest by remember(squareness) { derivedStateOf { squareness.value >= 1f } }
    val pageCorner = if (isSquareAtRest) SquareCoverCorner else 0.dp

    DelayedContent(
        gate = gate,
        shouldDelay = loadingTweaks.delayAll || loadingTweaks.delayAlbumCarousel,
        showPlaceholders = loadingTweaks.showPlaceholders,
        applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
        switchOnDragRelease = loadingTweaks.switchOnDragRelease,
        isSheetDragGestureActive = isSheetDragGestureActive,
        sharedBoundsModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val square = squareness.value
                // A wide cover has nothing behind its edges to shrink away from.
                val scale = lerp(1f, pausedScale.value, square)
                scaleX = scale
                scaleY = scale
                if (square > 0f && square < 1f) {
                    shape = RoundedCornerShape(SquareCoverCorner * square)
                    clip = true
                }
            },
        expansionFractionProvider = expansionFractionProvider,
        isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
        delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
        delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
        placeholder = {
            if (!loadingTweaks.transparentPlaceholders) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(placeholderColor, RoundedCornerShape(pageCorner)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.pixelplayer_base_monochrome),
                        contentDescription = null,
                        tint = placeholderOnColor,
                        modifier = Modifier.size(86.dp)
                    )
                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize()) {
            AlbumCarouselSection(
                currentSong = song,
                queue = currentPlaybackQueue,
                expansionFraction = 1f,
                currentMediaItemIndex = currentMediaItemIndex,
                requestedScrollIndex = requestedScrollIndex,
                onSongSelected = { newSong, index ->
                    if (newSong.id != song.id || index != currentMediaItemIndex) {
                        onSongSelected(newSong, index)
                    }
                },
                onAlbumClick = onAlbumClick,
                modifier = Modifier.fillMaxSize(),
                carouselStyle = CarouselStyle.NO_PEEK,
                itemSpacing = if (isSquareAtRest) 8.dp else 0.dp,
                albumArtQuality = albumArtQuality,
                // Without peeking neighbours the pages take their width from the layout.
                carouselWidthOverride = LocalWindowInfo.current.containerDpSize.width,
                onCoverDoubleTap = coverSeek.onDoubleTap,
                coverCornerRadius = pageCorner,
                coverFillsPage = true
            )
            CoverSeekFeedbackOverlay(
                event = coverSeek.event,
                cornerRadius = pageCorner,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** The favorite button beside the large title. */
@Composable
internal fun PlayerFavoriteButton(isFavoriteProvider: () -> Boolean, onToggle: () -> Unit) {
    val scheme = LocalMaterialTheme.current
    val colors = remember(scheme) { PlayerToolbarColors(scheme) }
    val isFavorite = isFavoriteProvider()
    FilledTonalIconToggleButton(
        checked = isFavorite,
        onCheckedChange = { onToggle() },
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
            containerColor = colors.container,
            contentColor = colors.content,
            checkedContainerColor = colors.tertiary.container,
            checkedContentColor = colors.tertiary.content
        ),
        modifier = Modifier
            .padding(start = 12.dp)
            .size(56.dp)
    ) {
        Icon(
            painter = if (isFavorite) {
                painterResource(R.drawable.round_favorite_24)
            } else {
                PlayerToolbarButton.FAVORITE.icon()
            },
            contentDescription = stringResource(PlayerToolbarButton.FAVORITE.labelRes),
            modifier = Modifier.size(28.dp)
        )
    }
}

/** Gives the status bar light icons while [active], for the darkened cover that is under it. */
@Composable
internal fun LightStatusBarIcons(active: Boolean) {
    val overlay = LocalStatusBarOverlay.current
    DisposableEffect(overlay, active) {
        if (active) overlay.needsLightIcons = true
        onDispose { if (active) overlay.needsLightIcons = false }
    }
}
