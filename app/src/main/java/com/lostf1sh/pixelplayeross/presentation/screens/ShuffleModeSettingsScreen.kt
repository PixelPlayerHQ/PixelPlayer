package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.ShuffleMode
import com.lostf1sh.pixelplayeross.presentation.components.CollapsibleCommonTopBar
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SettingsViewModel
import com.lostf1sh.pixelplayeross.utils.QueueUtils
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@Composable
internal fun shuffleModeName(mode: ShuffleMode): String = stringResource(
    when (mode) {
        ShuffleMode.CURRENT_QUEUE -> R.string.shuffle_mode_current_queue
        ShuffleMode.WHOLE_LIBRARY -> R.string.shuffle_mode_library
    }
)

@Composable
private fun shuffleModeDescription(mode: ShuffleMode): String = stringResource(
    when (mode) {
        ShuffleMode.CURRENT_QUEUE -> R.string.shuffle_mode_current_queue_description
        ShuffleMode.WHOLE_LIBRARY -> R.string.shuffle_mode_library_description
    }
)

/** Picks what turning shuffle on mixes, with an animated example of each choice. */
@Composable
fun ShuffleModeSettingsScreen(
    onBackClick: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    ShuffleModeSettingsContent(
        selected = uiState.shuffleMode,
        onSelect = settingsViewModel::setShuffleMode,
        onBackClick = onBackClick,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShuffleModeSettingsContent(
    selected: ShuffleMode,
    onSelect: (ShuffleMode) -> Unit,
    onBackClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = remember { MotionScheme.expressive() }
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val maxTopBarHeight = 180.dp
    val minTopBarHeightPx = with(density) { minTopBarHeight.toPx() }
    val maxTopBarHeightPx = with(density) { maxTopBarHeight.toPx() }
    val topBarHeight = remember { Animatable(maxTopBarHeightPx) }

    LaunchedEffect(minTopBarHeightPx, maxTopBarHeightPx) {
        val clamped = topBarHeight.value.coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
        if (clamped != topBarHeight.value) topBarHeight.snapTo(clamped)
    }
    val collapseFraction = 1f - (
        (topBarHeight.value - minTopBarHeightPx) / (maxTopBarHeightPx - minTopBarHeightPx)
        ).coerceIn(0f, 1f)

    val nestedScrollConnection = remember(minTopBarHeightPx, maxTopBarHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val scrollingUp = available.y < 0f
                if (!scrollingUp && (
                        listState.firstVisibleItemIndex > 0 ||
                            listState.firstVisibleItemScrollOffset > 0
                        )
                ) return Offset.Zero

                val previous = topBarHeight.value
                val next = (previous + available.y).coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
                val consumed = next - previous
                if (consumed.roundToInt() != 0) {
                    coroutineScope.launch { topBarHeight.snapTo(next) }
                }
                return if (scrollingUp && next == minTopBarHeightPx) Offset.Zero else Offset(0f, consumed)
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            val canExpand = listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset == 0
            val expand = canExpand && topBarHeight.value > (minTopBarHeightPx + maxTopBarHeightPx) / 2f
            topBarHeight.animateTo(
                targetValue = if (expand) maxTopBarHeightPx else minTopBarHeightPx,
                animationSpec = spring(stiffness = Spring.StiffnessMedium)
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().nestedScroll(nestedScrollConnection)) {
        val currentTopBarHeight = with(density) { topBarHeight.value.toDp() }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = currentTopBarHeight + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "preview") { ShuffleModePreview(selected, motion) }
            item(key = "choices") {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ShuffleMode.entries.forEachIndexed { index, mode ->
                        ShuffleModeChoice(
                            mode = mode,
                            picked = mode == selected,
                            first = index == 0,
                            last = index == ShuffleMode.entries.lastIndex,
                            motion = motion,
                            onClick = { onSelect(mode) },
                        )
                    }
                }
            }
            item(key = "note") {
                Text(
                    stringResource(R.string.shuffle_mode_note),
                    Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        CollapsibleCommonTopBar(
            title = stringResource(R.string.shuffle_mode_title),
            collapseFraction = collapseFraction,
            headerHeight = currentTopBarHeight,
            onBackClick = onBackClick
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShuffleModeChoice(
    mode: ShuffleMode,
    picked: Boolean,
    first: Boolean,
    last: Boolean,
    motion: MotionScheme,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (picked) colors.primaryContainer else colors.surfaceContainer,
        motion.defaultEffectsSpec(),
        label = "shuffleChoiceColor"
    )
    val shape = remember(first, last) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = if (first) 24.dp else 8.dp, smoothnessAsPercentTL = 60,
            cornerRadiusTR = if (first) 24.dp else 8.dp, smoothnessAsPercentTR = 60,
            cornerRadiusBL = if (last) 24.dp else 8.dp, smoothnessAsPercentBL = 60,
            cornerRadiusBR = if (last) 24.dp else 8.dp, smoothnessAsPercentBR = 60,
        )
    }
    Surface(
        color = container,
        contentColor = if (picked) colors.onPrimaryContainer else colors.onSurface,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .selectable(selected = picked, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(shuffleModeName(mode), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                RadioButton(selected = picked, onClick = null)
            }
            Text(shuffleModeDescription(mode), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Preview
//
// One stage, ten example songs in a 5 x 2 grid read left-to-right, top-to-bottom as a timeline.
//  - Songs 1..5 are the current queue (secondary), song 3 is playing (primary).
//  - Songs 6..10 are the rest of the library: not in the queue, so they start plain.
//  - The outlined "well" is the scope of the shuffle.
//
// Three steps, so the mode is shown acting on the original order before anything is mixed:
//  1. Original order: everything in order, no mode applied yet.
//  2. The mode applies: the well wraps the queue, or grows over the library, whose songs join
//     (tertiary). Either way the playing song moves to the start.
//  3. The other songs in the well are mixed, as arcs, after the playing song.
//
// Positions and shapes use spatial springs; colour, alpha and text use effects springs.
// Finite animation on choice/replay; nothing runs while this settings screen is idle.
// ---------------------------------------------------------------------------------------------

private const val PREVIEW_COLUMNS = 5
private const val PREVIEW_QUEUE_SIZE = 5
private const val PREVIEW_LIBRARY_SIZE = 10
private const val PREVIEW_PLAYING = 2
private const val PREVIEW_HOLD_MS = 800L
private const val PREVIEW_APPLY_HOLD_MS = 550L
private const val PREVIEW_JOIN_DELAY_MS = 260L
private const val PREVIEW_ARRANGE_DELAY_MS = 560L
private const val PREVIEW_LEAD_MS = 140L
private const val PREVIEW_STAGGER_MS = 34L

private val PreviewTileHeight = 44.dp
private val PreviewTileGap = 8.dp
private val PreviewWellPadding = 8.dp
private val PreviewOutsideGap = 12.dp
private val PreviewTileShape = RoundedCornerShape(14.dp)

/**
 * Where each example song is at the three steps; every array maps a song to a slot
 * (row * columns + column). `arranged` is step 2 (the mode applied, nothing mixed yet) and
 * `destination` is step 3.
 */
private class ShufflePreviewPlan(
    val mode: ShuffleMode,
    val destination: IntArray,
) {
    val joinsLibrary: Boolean get() = mode == ShuffleMode.WHOLE_LIBRARY
    val arranged: IntArray get() = PlayingFirstArrangement

    /** Songs that change slot when the mode applies; the playing song leads the stagger. */
    val arrangers: List<Int> = (0 until PREVIEW_LIBRARY_SIZE)
        .filter { arranged[it] != it }
        .sortedBy { if (it == PREVIEW_PLAYING) -1 else it }

    /** Songs that are mixed in step 3. */
    val movers: List<Int> = (0 until PREVIEW_LIBRARY_SIZE).filter { destination[it] != arranged[it] }
}

// The playing song takes the first slot; the two songs it jumped over shift one slot back.
private val PlayingFirstArrangement = intArrayOf(1, 2, 0, 3, 4, 5, 6, 7, 8, 9)
private val CurrentQueueFallback = intArrayOf(3, 4, 0, 1, 2, 5, 6, 7, 8, 9)
private val WholeLibraryFallback = intArrayOf(5, 7, 0, 9, 6, 1, 8, 2, 4, 3)

/**
 * Uses the app's real Fisher-Yates so the example is a plausible shuffle, then rejects boring
 * draws: every mixed song must really move, and the result must show what the mode is about.
 */
private fun shufflePreviewPlan(mode: ShuffleMode, seed: Int): ShufflePreviewPlan {
    val random = Random(seed * 31 + mode.ordinal)
    val scopeSize = if (mode == ShuffleMode.WHOLE_LIBRARY) PREVIEW_LIBRARY_SIZE else PREVIEW_QUEUE_SIZE
    val songs = (0 until scopeSize).filter { it != PREVIEW_PLAYING }
    val open = (1 until scopeSize).toList()
    repeat(48) {
        val slots = QueueUtils.fisherYatesCopy(open, random)
        val allMoved = songs.indices.all { slots[it] != PlayingFirstArrangement[songs[it]] }
        // In the library example, library songs must reach the queue row and queue songs must be
        // pushed into the library row.
        val showsLibrary = mode != ShuffleMode.WHOLE_LIBRARY || run {
            val libraryUp = songs.indices.count { songs[it] >= PREVIEW_QUEUE_SIZE && slots[it] < PREVIEW_COLUMNS }
            val queueDown = songs.indices.count { songs[it] < PREVIEW_QUEUE_SIZE && slots[it] >= PREVIEW_COLUMNS }
            libraryUp >= 2 && queueDown >= 2
        }
        if (allMoved && showsLibrary) {
            val destination = IntArray(PREVIEW_LIBRARY_SIZE) { it }
            destination[PREVIEW_PLAYING] = 0
            songs.indices.forEach { destination[songs[it]] = slots[it] }
            return ShufflePreviewPlan(mode, destination)
        }
    }
    return ShufflePreviewPlan(
        mode,
        if (mode == ShuffleMode.WHOLE_LIBRARY) WholeLibraryFallback else CurrentQueueFallback
    )
}

/** Pixel geometry shared by the well and the songs so both follow the same animated row offsets. */
private class PreviewGeometry(
    val tileWidth: Float,
    val tileHeight: Float,
    val padding: Float,
    val gap: Float,
    val outsideGap: Float,
    val mirrored: Boolean,
) {
    private val rowPitch = tileHeight + gap

    fun x(slot: Int): Float {
        val column = slot % PREVIEW_COLUMNS
        val visual = if (mirrored) PREVIEW_COLUMNS - 1 - column else column
        return padding + visual * (tileWidth + gap)
    }

    /** Row 1 sits outside the well until the library joins, then settles inside it. */
    fun y(slot: Int, join: Float): Float =
        if (slot / PREVIEW_COLUMNS == 0) padding else padding + rowPitch + outsideGap * (1f - join)

    fun wellHeight(join: Float): Float = padding * 2f + tileHeight + join * rowPitch
}

/**
 * Every animated value of the preview, so a run is one rewind plus three steps.
 * `arrange[i]` carries song i from step 1 to 2, `mix[i]` from step 2 to 3.
 */
private class PreviewMotion {
    val arrange = List(PREVIEW_LIBRARY_SIZE) { Animatable(0f) }
    val mix = List(PREVIEW_LIBRARY_SIZE) { Animatable(0f) }
    val reveal = Animatable(0f)      // the well wraps in when the mode applies
    val join = Animatable(0f)        // the library row joins the well (Whole library only)

    suspend fun rewind(spec: AnimationSpec<Float>) = coroutineScope {
        (arrange + mix + listOf(reveal, join)).forEach { value ->
            if (value.value != 0f) launch { value.animateTo(0f, spec) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShuffleModePreview(mode: ShuffleMode, motion: MotionScheme) {
    var replay by remember { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf(shufflePreviewPlan(mode, 0)) }
    var step by remember { mutableIntStateOf(0) }
    val values = remember { PreviewMotion() }
    val travelSpec = remember(motion) { motion.defaultSpatialSpec<Float>() }
    val settleSpec = remember(motion) { motion.fastSpatialSpec<Float>() }

    LaunchedEffect(mode, replay) {
        step = 0
        // Rewind first, with the old plan still installed, so a mode switch never snaps songs.
        values.rewind(settleSpec)
        val next = shufflePreviewPlan(mode, replay)
        plan = next
        delay(PREVIEW_HOLD_MS)

        // Step 2: the mode applies to the original order.
        step = 1
        coroutineScope {
            launch { values.reveal.animateTo(1f, settleSpec) }
            if (next.joinsLibrary) {
                launch {
                    delay(PREVIEW_JOIN_DELAY_MS)
                    values.join.animateTo(1f, settleSpec)
                }
            }
            // The scope is set, then the playing song takes the front.
            next.arrangers.forEachIndexed { rank, song ->
                launch {
                    delay(PREVIEW_ARRANGE_DELAY_MS + rank * PREVIEW_STAGGER_MS)
                    values.arrange[song].animateTo(1f, travelSpec)
                }
            }
        }
        delay(PREVIEW_APPLY_HOLD_MS)

        // Step 3: everything else inside the scope is mixed.
        step = 2
        coroutineScope {
            next.movers.forEachIndexed { rank, song ->
                launch {
                    delay(PREVIEW_LEAD_MS + rank * PREVIEW_STAGGER_MS)
                    values.mix[song].animateTo(1f, travelSpec)
                }
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val description = stringResource(
        if (plan.joinsLibrary) R.string.shuffle_mode_library_preview_description
        else R.string.shuffle_mode_current_queue_preview_description
    )
    Surface(color = colors.surfaceContainerHigh, shape = AbsoluteSmoothCornerShape(28.dp, 60)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.shuffle_mode_preview), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { replay++ }) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.shuffle_mode_replay))
                }
            }
            ShuffleStage(plan, values, Modifier.clearAndSetSemantics { contentDescription = description })
            ShuffleCaption(step = step, plan = plan, motion = motion)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = colors.onPrimary)
                }
                Text(stringResource(R.string.shuffle_mode_keeps_playing), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ShuffleStage(
    plan: ShufflePreviewPlan,
    values: PreviewMotion,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val wellFill = colors.surfaceContainerLow
    val wellStroke = colors.primary.copy(alpha = 0.4f)
    val stageHeight = PreviewWellPadding * 2 + PreviewTileHeight * 2 + PreviewTileGap + PreviewOutsideGap
    BoxWithConstraints(modifier.fillMaxWidth().height(stageHeight)) {
        val tileWidth = (maxWidth - PreviewWellPadding * 2 - PreviewTileGap * (PREVIEW_COLUMNS - 1)) / PREVIEW_COLUMNS
        val geometry = remember(tileWidth, density, mirrored) {
            with(density) {
                PreviewGeometry(
                    tileWidth = tileWidth.toPx(),
                    tileHeight = PreviewTileHeight.toPx(),
                    padding = PreviewWellPadding.toPx(),
                    gap = PreviewTileGap.toPx(),
                    outsideGap = PreviewOutsideGap.toPx(),
                    mirrored = mirrored,
                )
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                // Step 1 has no scope at all; the well wraps in from just outside the songs.
                val reveal = values.reveal.value.coerceIn(0f, 1f)
                if (reveal > 0f) {
                    val inset = (1f - reveal) * 10.dp.toPx()
                    val well = Size(
                        (size.width - inset * 2f).coerceAtLeast(0f),
                        (geometry.wellHeight(values.join.value) - inset * 2f).coerceAtLeast(0f),
                    )
                    val radius = CornerRadius(22.dp.toPx())
                    drawRoundRect(wellFill.copy(alpha = reveal), Offset(inset, inset), well, radius)
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(
                        wellStroke.copy(alpha = wellStroke.alpha * reveal),
                        topLeft = Offset(inset + stroke / 2f, inset + stroke / 2f),
                        size = Size((well.width - stroke).coerceAtLeast(0f), (well.height - stroke).coerceAtLeast(0f)),
                        cornerRadius = radius,
                        style = Stroke(stroke),
                    )
                }
            }
        )
        repeat(PREVIEW_LIBRARY_SIZE) { song ->
            ShuffleSong(song, plan, geometry, tileWidth, values)
        }
    }
}

@Composable
private fun ShuffleSong(
    song: Int,
    plan: ShufflePreviewPlan,
    geometry: PreviewGeometry,
    tileWidth: Dp,
    values: PreviewMotion,
) {
    val colors = MaterialTheme.colorScheme
    val playing = song == PREVIEW_PLAYING
    val inQueue = song < PREVIEW_QUEUE_SIZE
    val arranged = plan.arranged[song]
    val destination = plan.destination[song]
    val arrange = values.arrange[song]
    val mix = values.mix[song]
    val join = values.join
    // The library row recolours as it joins: plain -> tertiary. Text flips once, at the midpoint.
    val joined by remember(join) { derivedStateOf { join.value > 0.5f } }

    val fill = when {
        playing -> colors.primary
        inQueue -> colors.secondaryContainer
        else -> colors.surfaceContainerHighest
    }
    val joinedFill = colors.tertiaryContainer
    val textColor = when {
        playing -> colors.onPrimary
        inQueue -> colors.onSecondaryContainer
        joined -> colors.onTertiaryContainer
        else -> colors.onSurfaceVariant
    }

    Box(
        Modifier
            .size(tileWidth, PreviewTileHeight)
            .zIndex(if (playing) 2f else if (arranged != song || destination != arranged) 1f else 0f)
            .graphicsLayer {
                val a = arrange.value
                val m = mix.value
                val j = join.value
                val x0 = geometry.x(song)
                val x1 = geometry.x(arranged)
                val x2 = geometry.x(destination)
                val y0 = geometry.y(song, j)
                val y1 = geometry.y(arranged, j)
                val y2 = geometry.y(destination, j)
                // Step 2 then step 3. Reading step 3 as "from wherever step 2 left it" keeps a
                // spring overshoot on step 2 from ever being mistaken for progress on step 3.
                val baseX = lerp(x0, x1, a)
                val baseY = lerp(y0, y1, a)
                // 0 at rest, 1 mid-flight; a spring overshoot past the target never dips below rest.
                val arcA = (4f * a * (1f - a)).coerceIn(0f, 1f)
                val arcM = (4f * m * (1f - m)).coerceIn(0f, 1f)
                val arc = maxOf(arcA, arcM)
                translationX = lerp(baseX, x2, m)
                translationY = lerp(baseY, y2, m) - 10.dp.toPx() * arc
                scaleX = 1f + (if (playing) 0.18f else 0.1f) * arc
                scaleY = scaleX
                rotationZ = sign(x1 - x0) * 7f * arcA + sign(x2 - x1) * 7f * arcM
                shadowElevation = 10.dp.toPx() * arc
                shape = PreviewTileShape
                clip = false
                // Songs outside the scope sit back while the mode applies, until they join.
                if (!inQueue) alpha = 1f - 0.35f * values.reveal.value.coerceIn(0f, 1f) * (1f - j.coerceIn(0f, 1f))
            }
            .drawBehind {
                val color: Color = if (inQueue) fill else lerpColor(fill, joinedFill, join.value.coerceIn(0f, 1f))
                drawRoundRect(color, cornerRadius = CornerRadius(14.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        if (playing) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = textColor)
        } else {
            Text(
                (song + 1).toString(),
                style = MaterialTheme.typography.labelLarge,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Step label, explanation, and a three-segment progress indicator for the preview. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShuffleCaption(step: Int, plan: ShufflePreviewPlan, motion: MotionScheme) {
    val colors = MaterialTheme.colorScheme
    // Step 1 reads the same for both modes, so it must not animate when only the mode changes.
    val key = if (step == 0) 0 else step * 2 + if (plan.joinsLibrary) 1 else 0
    val modeName = shuffleModeName(plan.mode)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedContent(
            targetState = key,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                (fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.fastSpatialSpec()) { it / 3 })
                    .togetherWith(fadeOut(motion.fastEffectsSpec()))
                    .using(SizeTransform(clip = false) { _, _ -> motion.fastSpatialSpec() })
            },
            label = "shuffleCaption",
        ) { caption ->
            val libraryMode = caption % 2 == 1
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    when (caption / 2) {
                        0 -> stringResource(R.string.shuffle_mode_before)
                        1 -> stringResource(R.string.shuffle_mode_step_apply, modeName)
                        else -> stringResource(R.string.shuffle_mode_after)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    when {
                        caption == 0 -> pluralStringResource(
                            R.plurals.shuffle_mode_preview_before,
                            PREVIEW_QUEUE_SIZE,
                            PREVIEW_QUEUE_SIZE
                        )
                        caption / 2 == 1 && libraryMode -> stringResource(R.string.shuffle_mode_preview_apply_library)
                        caption / 2 == 1 -> stringResource(R.string.shuffle_mode_preview_apply_current_queue)
                        libraryMode -> pluralStringResource(
                            R.plurals.shuffle_mode_preview_after_library,
                            PREVIEW_LIBRARY_SIZE,
                            PREVIEW_LIBRARY_SIZE
                        )
                        else -> pluralStringResource(
                            R.plurals.shuffle_mode_preview_after_current_queue,
                            PREVIEW_QUEUE_SIZE,
                            PREVIEW_QUEUE_SIZE
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        // Decorative: the label above already says which step this is.
        Row(
            Modifier.padding(top = 5.dp).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { index ->
                val width by animateDpAsState(
                    if (index == step) 24.dp else 8.dp, motion.fastSpatialSpec(), label = "shuffleStepWidth$index"
                )
                val color by animateColorAsState(
                    if (index <= step) colors.primary else colors.outlineVariant,
                    motion.defaultEffectsSpec(), label = "shuffleStepColor$index"
                )
                Box(Modifier.width(width.coerceAtLeast(0.dp)).height(8.dp).clip(CircleShape).background(color))
            }
        }
    }
}
