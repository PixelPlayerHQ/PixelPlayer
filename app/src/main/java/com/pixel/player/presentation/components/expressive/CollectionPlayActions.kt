package com.pixel.player.presentation.components.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.presentation.components.DetailHeroMenuAction
import com.pixel.player.presentation.components.ExpressiveDropdownMenu
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.viewmodel.KeepPlayingViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * Connected buttons of a collection header: shuffle, play (or pause/resume when the collection is
 * the one playing) and a plus that opens [menuActions], followed by the entry for [homePin] if there
 * is one. The corners between the buttons are small and give way when a button is pressed; the play
 * button is round while the collection plays.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CollectionPlayActions(
    onShuffle: () -> Unit,
    playState: HeroPlayState,
    onPlay: () -> Unit,
    menuActions: ImmutableList<DetailHeroMenuAction>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    homePin: HomePin? = null,
    /** Shows that what one of the buttons plays is still loading. */
    isPreparing: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val isActive = playState == HeroPlayState.Playing
    val round = height / 2
    // Playing trades the neutral inverse surface for the primary colour, so "this collection
    // is playing" reads at a glance.
    val container by animateColorAsState(
        targetValue = if (isActive) colors.primary else colors.inverseSurface,
        animationSpec = motionScheme.defaultEffectsSpec(),
        label = "playActionsContainer"
    )
    val content by animateColorAsState(
        targetValue = if (isActive) colors.onPrimary else colors.inverseOnSurface,
        animationSpec = motionScheme.defaultEffectsSpec(),
        label = "playActionsContent"
    )

    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        ConnectedAction(
            onClick = onShuffle,
            enabled = enabled,
            startCorner = round,
            endCorner = ConnectedCorner,
            container = colors.surfaceContainerHighest,
            content = colors.onSurface,
            description = stringResource(R.string.detail_hero_shuffle),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Rounded.Shuffle, contentDescription = null)
        }
        ConnectedAction(
            onClick = onPlay,
            enabled = enabled,
            startCorner = if (isActive) round else ConnectedCorner,
            endCorner = if (isActive) round else ConnectedCorner,
            container = container,
            content = content,
            description = if (isPreparing) stringResource(R.string.detail_hero_play) else null,
            modifier = Modifier.weight(2f)
        ) {
            AnimatedContent(
                targetState = if (isPreparing) null else playState,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    ((fadeIn(motionScheme.fastEffectsSpec()) +
                        scaleIn(motionScheme.fastSpatialSpec(), initialScale = 0.7f)) togetherWith
                        (fadeOut(motionScheme.fastEffectsSpec()) +
                            scaleOut(motionScheme.fastSpatialSpec(), targetScale = 0.7f)))
                        // "Play" and "Pause" differ in width; nothing needs clipping.
                        .using(SizeTransform(clip = false))
                },
                label = "playActionsLabel"
            ) { state ->
                if (state == null) {
                    LoadingIndicator(color = content, modifier = Modifier.size(32.dp))
                    return@AnimatedContent
                }
                val isPause = state == HeroPlayState.Playing
                PlayLabel(
                    icon = if (isPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    glyphInsets = if (isPause) PauseGlyphInsets else PlayGlyphInsets,
                    text = stringResource(
                        when (state) {
                            HeroPlayState.Idle -> R.string.detail_hero_play
                            HeroPlayState.Playing -> R.string.detail_hero_pause
                            HeroPlayState.Paused -> R.string.detail_hero_resume
                        }
                    )
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            ConnectedAction(
                onClick = { menuOpen = true },
                enabled = enabled && menuActions.isNotEmpty(),
                startCorner = ConnectedCorner,
                endCorner = round,
                container = colors.surfaceContainerHighest,
                content = colors.onSurface,
                description = stringResource(R.string.library_m3e_play_options),
                modifier = Modifier.fillMaxWidth()
            ) {
                val rotationState = animateFloatAsState(
                    targetValue = if (menuOpen) 45f else 0f,
                    animationSpec = motionScheme.fastSpatialSpec(),
                    label = "playActionsPlus"
                )
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.graphicsLayer { rotationZ = rotationState.value }
                )
            }
            ExpressiveDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                actions = menuActions,
                vibrant = true,
                homePin = homePin
            )
        }
    }
}

private val ConnectedCorner = 8.dp
private val PressedCorner = 16.dp

/** One button of [CollectionPlayActions]. All of its corners move to [PressedCorner] while pressed. */
@Composable
private fun ConnectedAction(
    onClick: () -> Unit,
    enabled: Boolean,
    startCorner: Dp,
    endCorner: Dp,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    description: String? = null,
    label: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    // The effects spec does not overshoot, so a corner never gets a negative size.
    val cornerSpec = MaterialTheme.motionScheme.fastEffectsSpec<Dp>()
    val start by animateDpAsState(if (pressed) PressedCorner else startCorner, cornerSpec, label = "actionStart")
    val end by animateDpAsState(if (pressed) PressedCorner else endCorner, cornerSpec, label = "actionEnd")
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start),
        color = if (enabled) container else container.copy(alpha = 0.38f),
        contentColor = if (enabled) content else content.copy(alpha = 0.38f),
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) { label() }
    }
}

/**
 * The menu of [CollectionPlayActions] for a list of songs: play next, add to queue, play last, start
 * radio, add to playlist, then any screen-specific [extra] actions.
 */
@Composable
fun rememberCollectionPlayMenuActions(
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onPlayLast: () -> Unit,
    onStartRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    extra: List<DetailHeroMenuAction> = emptyList(),
): ImmutableList<DetailHeroMenuAction> {
    val playNext = stringResource(R.string.detail_hero_play_next)
    val addToQueue = stringResource(R.string.detail_hero_add_to_queue)
    val playLast = stringResource(R.string.queue_play_last)
    val startRadio = stringResource(R.string.keep_playing_start_radio)
    val addToPlaylist = stringResource(R.string.detail_hero_add_to_playlist)
    return remember(
        playNext, addToQueue, playLast, startRadio, addToPlaylist,
        onPlayNext, onAddToQueue, onPlayLast, onStartRadio, onAddToPlaylist, extra
    ) {
        (
            listOf(
                DetailHeroMenuAction(playNext, Icons.Rounded.SkipNext, onPlayNext),
                DetailHeroMenuAction(addToQueue, Icons.AutoMirrored.Rounded.QueueMusic, onAddToQueue),
                DetailHeroMenuAction(playLast, Icons.Rounded.VerticalAlignBottom, onPlayLast),
                DetailHeroMenuAction(startRadio, Icons.Rounded.Radio, onStartRadio),
                DetailHeroMenuAction(addToPlaylist, Icons.AutoMirrored.Rounded.PlaylistAdd, onAddToPlaylist),
            ) + extra
        ).toImmutableList()
    }
}

/**
 * Returns a starter for a collection radio: a few of the collection's songs play first, then
 * Keep playing adds similar songs for as long as the queue runs.
 */
@Composable
fun rememberCollectionRadioStarter(
    playerViewModel: PlayerViewModel,
    keepPlayingViewModel: KeepPlayingViewModel = hiltViewModel(),
): (songs: List<Song>, collectionName: String) -> Unit {
    val resources = LocalResources.current
    return remember(playerViewModel, keepPlayingViewModel, resources) {
        { songs, collectionName ->
            val seeds = collectionRadioSeeds(songs)
            seeds.firstOrNull()?.let { seed ->
                keepPlayingViewModel.beginRadio(seed)
                playerViewModel.playSongs(
                    songsToPlay = seeds,
                    startSong = seed,
                    queueName = resources.getString(R.string.keep_playing_radio_queue_name, collectionName),
                    mixWithLibrary = false
                )
            }
        }
    }
}

/** Songs a collection radio starts with, at most [count], in random order without repeats. */
internal fun collectionRadioSeeds(
    songs: List<Song>,
    count: Int = CollectionRadioSeedCount,
    random: Random = Random.Default,
): List<Song> {
    if (songs.isEmpty() || count <= 0) return emptyList()
    return songs.distinctBy { it.id }.shuffled(random).take(count)
}

private const val CollectionRadioSeedCount = 5

/**
 * Empty space inside a 24dp Material icon on its leading and trailing sides, in viewport
 * units. Centring the icon box leaves that space in the button's width, so the visible
 * content drifts toward the label. Measured from the Rounded icon paths.
 */
private class GlyphInsets(val start: Float, val end: Float)

// Icons.Rounded.PlayArrow spans x = 8 → 18.1 of 24.
private val PlayGlyphInsets = GlyphInsets(start = 8f, end = 5.9f)

// Icons.Rounded.Pause spans x = 6 → 18 of 24.
private val PauseGlyphInsets = GlyphInsets(start = 6f, end = 6f)

private const val IconViewport = 24f

/** Google Sans cap height as a fraction of the font size. */
private const val CapHeightRatio = 0.7f

/**
 * Icon + label laid out on what the eye sees rather than on layout boxes:
 * - horizontally, the icon's built-in side padding is trimmed so the visible glyph and the
 *   text are centred as one block, with a true [gap] between them;
 * - vertically, the icon is centred on the middle of the label's cap height instead of on
 *   the text line box, which sits lower than the letters because of the descender space.
 *
 * Without room for the whole label only the icon is drawn; screen readers still get the label.
 */
@Composable
private fun PlayLabel(
    icon: ImageVector,
    glyphInsets: GlyphInsets,
    text: String,
    iconSize: Dp = 24.dp,
    gap: Dp = 8.dp,
) {
    val style = MaterialTheme.typography.titleMedium
    Layout(
        content = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize))
            Text(
                text = text,
                style = style,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        },
        modifier = Modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }
    ) { measurables, constraints ->
        val iconPlaceable = measurables[0].measure(Constraints())
        val iconSizePx = iconPlaceable.width.toFloat()
        val insetStart = (iconSizePx * glyphInsets.start / IconViewport).roundToInt()
        val insetEnd = (iconSizePx * glyphInsets.end / IconViewport).roundToInt()
        val gapPx = gap.roundToPx()
        val visibleIconWidth = iconPlaceable.width - insetStart - insetEnd

        val textPlaceable = measurables[1].measure(Constraints())
        if (visibleIconWidth + gapPx + textPlaceable.width > constraints.maxWidth) {
            return@Layout layout(visibleIconWidth, iconPlaceable.height) {
                iconPlaceable.placeRelative(-insetStart, 0)
            }
        }
        val baseline = textPlaceable[FirstBaseline].takeIf { it != AlignmentLine.Unspecified }
            ?: textPlaceable.height
        val capCenter = baseline - (style.fontSize.toPx() * CapHeightRatio / 2f).roundToInt()

        // Symmetric around the cap centre so the parent's vertical centring lands exactly on it.
        val halfHeight = maxOf(
            iconPlaceable.height / 2,
            capCenter,
            textPlaceable.height - capCenter
        )
        val width = visibleIconWidth + gapPx + textPlaceable.width
        val height = halfHeight * 2
        layout(width, height) {
            // The icon's transparent leading padding hangs outside the block.
            iconPlaceable.placeRelative(-insetStart, halfHeight - iconPlaceable.height / 2)
            textPlaceable.placeRelative(visibleIconWidth + gapPx, halfHeight - capCenter)
        }
    }
}
