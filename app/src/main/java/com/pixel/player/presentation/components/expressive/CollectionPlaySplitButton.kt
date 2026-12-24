package com.pixel.player.presentation.components.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
 * Material 3 Expressive split button for a collection header: the leading half plays (or
 * pauses/resumes when the collection is the one playing), the trailing chevron opens
 * [menuActions]. The two halves are the M3 split-button buttons, so pressing squishes their
 * inner corners and an open menu rounds the chevron into a circle.
 */
@Composable
fun CollectionPlaySplitButton(
    playState: HeroPlayState,
    onPlay: () -> Unit,
    menuActions: ImmutableList<DetailHeroMenuAction>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 56.dp,
) {
    val colors = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val isActive = playState == HeroPlayState.Playing
    // Playing trades the neutral inverse surface for the primary colour, so "this collection
    // is playing" reads at a glance.
    val container by animateColorAsState(
        targetValue = if (isActive) colors.primary else colors.inverseSurface,
        animationSpec = motionScheme.defaultEffectsSpec(),
        label = "playSplitContainer"
    )
    val content by animateColorAsState(
        targetValue = if (isActive) colors.onPrimary else colors.inverseOnSurface,
        animationSpec = motionScheme.defaultEffectsSpec(),
        label = "playSplitContent"
    )
    val buttonColors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content)
    val menuDescription = stringResource(R.string.library_m3e_play_options)

    // A Row rather than SplitButtonLayout: the layout sizes the leading button to its content,
    // while headers want it to take every bit of width the chevron leaves.
    Row(modifier = modifier.height(height), verticalAlignment = Alignment.CenterVertically) {
        SplitButtonDefaults.LeadingButton(
            onClick = onPlay,
            enabled = enabled,
            shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
            colors = buttonColors,
            contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            AnimatedContent(
                targetState = playState,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    ((fadeIn(motionScheme.fastEffectsSpec()) +
                        scaleIn(motionScheme.fastSpatialSpec(), initialScale = 0.7f)) togetherWith
                        (fadeOut(motionScheme.fastEffectsSpec()) +
                            scaleOut(motionScheme.fastSpatialSpec(), targetScale = 0.7f)))
                        // "Play" and "Pause" differ in width; nothing needs clipping.
                        .using(SizeTransform(clip = false))
                },
                label = "playSplitLabel"
            ) { state ->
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
        Spacer(Modifier.width(SplitButtonDefaults.Spacing))
        Box {
            SplitButtonDefaults.TrailingButton(
                checked = menuOpen,
                onCheckedChange = { menuOpen = it },
                enabled = enabled && menuActions.isNotEmpty(),
                shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
                colors = buttonColors,
                contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
                modifier = Modifier
                    .height(height)
                    .semantics { contentDescription = menuDescription }
            ) {
                val rotationState = animateFloatAsState(
                    targetValue = if (menuOpen) 180f else 0f,
                    animationSpec = motionScheme.fastSpatialSpec(),
                    label = "playSplitChevron"
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier
                        .size(SplitButtonDefaults.trailingButtonIconSizeFor(height))
                        .graphicsLayer { rotationZ = rotationState.value }
                )
            }
            ExpressiveDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                actions = menuActions,
                vibrant = true
            )
        }
    }
}

/**
 * The split button's menu for a list of songs: play next, add to queue, start radio, add to
 * playlist, then any screen-specific [extra] actions.
 */
@Composable
fun rememberCollectionPlayMenuActions(
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    extra: List<DetailHeroMenuAction> = emptyList(),
): ImmutableList<DetailHeroMenuAction> {
    val playNext = stringResource(R.string.detail_hero_play_next)
    val addToQueue = stringResource(R.string.detail_hero_add_to_queue)
    val startRadio = stringResource(R.string.keep_playing_start_radio)
    val addToPlaylist = stringResource(R.string.detail_hero_add_to_playlist)
    return remember(playNext, addToQueue, startRadio, addToPlaylist, onPlayNext, onAddToQueue, onStartRadio, onAddToPlaylist, extra) {
        (
            listOf(
                DetailHeroMenuAction(playNext, Icons.Rounded.SkipNext, onPlayNext),
                DetailHeroMenuAction(addToQueue, Icons.AutoMirrored.Rounded.QueueMusic, onAddToQueue),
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
