package com.pixel.player.presentation.equalizer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.pixel.player.R
import com.pixel.player.data.equalizer.EqualizerDsp
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.roundToInt

private const val BANDS = EqualizerDsp.BAND_COUNT
private const val MAX_DB = EqualizerDsp.MAX_BAND_DB
private const val READOUT_MS = 2_500L
private const val DOUBLE_TAP_MS = 300L

/** Above and below the highest and lowest value, so a handle at the limit is drawn whole. */
private val PlotInset = 12.dp
private val HandleRadius = 6.dp
private val DraggedHandleRadius = 9.dp
private val HaloRadius = 20.dp

/** How far from a handle a finger still grabs it; anywhere else a swipe scrolls the page. */
private val GrabReach = 28.dp

/** Which band is touched or was just touched; the card header shows its value. */
@Stable
internal class BandPlotState {
    var activeBand by mutableStateOf<Int?>(null)
        private set
    /** Band a keyboard would change now. */
    var focusedBand by mutableStateOf<Int?>(null)
        private set
    var isTouched by mutableStateOf(false)
        private set
    var isDragging by mutableStateOf(false)
        internal set
    internal var shownBand by mutableIntStateOf(0)
        private set
    private var touches by mutableIntStateOf(0)
    /** Finished drags; a drag too short to change a level still leaves a handle to put back. */
    internal var finishedDrags by mutableIntStateOf(0)
        private set

    internal fun touch(band: Int) {
        shownBand = band
        activeBand = band
        isTouched = true
        touches++
    }

    internal fun release() {
        isTouched = false
        if (isDragging) finishedDrags++
        isDragging = false
    }

    internal fun focusChanged(band: Int, isFocused: Boolean) {
        if (isFocused) focusedBand = band else if (focusedBand == band) focusedBand = null
    }

    /** Gives the header back at once, for something else that has to show there. */
    internal fun hideReadout() {
        activeBand = null
    }

    /** Shows [band]'s value for a moment. */
    internal fun peek(band: Int) {
        touch(band)
        release()
    }

    internal suspend fun hideReadoutWhenIdle() {
        snapshotFlow { touches to isTouched }.collectLatest { (_, touched) ->
            if (touched) return@collectLatest
            delay(READOUT_MS)
            activeBand = null
        }
    }
}

/**
 * The ten bands as one curve. Handles are dragged from where they are, a double tap returns a
 * band to 0 dB, and every band is a slider for screen readers and keyboards.
 *
 * [levels] is read while drawing, so a drag redraws the plot without recomposing it.
 *
 * @param isOn false draws the flat line that plays, with the curve as a dashed outline.
 */
@Composable
internal fun BandPlot(
    levels: State<List<Int>>,
    state: BandPlotState,
    isOn: Boolean,
    isEditable: Boolean,
    onBandChange: (Int, Int) -> Unit,
    onBandChangeFinished: () -> Unit,
    onBandReset: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(state) { state.hideReadoutWhenIdle() }
    // Low frequencies are on the left in every language, as on any graph of them.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier = modifier) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                BandCanvas(levels, state, isOn, isEditable, onBandChange, onBandChangeFinished, onBandReset)
                BandSemantics(levels, isEditable, onBandChange, onBandChangeFinished, onBandReset, state)
            }
            FrequencyLabels(state, Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun BandCanvas(
    levels: State<List<Int>>,
    state: BandPlotState,
    isOn: Boolean,
    isEditable: Boolean,
    onBandChange: (Int, Int) -> Unit,
    onBandChangeFinished: () -> Unit,
    onBandReset: (Int) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    // Levels as drawn: the dragged band follows the finger between the whole steps that play, and
    // after a release or a preset pick all of them move to the real ones.
    val shown = remember { FloatArray(BANDS) { levels.value[it].toFloat() } }
    var frame by remember { mutableIntStateOf(0) }
    val presetSpec = motion.defaultSpatialSpec<Float>()
    LaunchedEffect(levels, shown) {
        val from = FloatArray(BANDS)
        // The first emission counts too: the levels can have changed since [shown] was filled.
        snapshotFlow { Triple(levels.value, state.isDragging, state.finishedDrags) }.collectLatest { (next, isDragging) ->
            if (isDragging || shown.indices.all { shown[it] == next[it].toFloat() }) return@collectLatest
            shown.copyInto(from)
            Animatable(0f).animateTo(1f, presetSpec) {
                for (i in shown.indices) shown[i] = from[i] + (next[i] - from[i]) * value
                frame++
            }
        }
    }

    val onFraction = animateFloatAsState(if (isOn) 1f else 0f, motion.fastSpatialSpec(), label = "eqOn")
    val grab = animateFloatAsState(if (state.isTouched) 1f else 0f, motion.fastSpatialSpec(), label = "eqGrab")

    val view = LocalView.current
    val haptics = LocalAppHapticsConfig.current
    val change by rememberUpdatedState(onBandChange)
    val finish by rememberUpdatedState(onBandChangeFinished)
    val reset by rememberUpdatedState(onBandReset)

    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val zeroColor = MaterialTheme.colorScheme.outlineVariant

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(isEditable) {
                if (!isEditable) return@pointerInput
                var tappedBand = -1
                var tappedAt = 0L
                fun tick(level: Int) = performAppCompatHapticFeedback(
                    view,
                    haptics,
                    if (level == 0 || abs(level) == MAX_DB) {
                        HapticFeedbackConstantsCompat.SEGMENT_TICK
                    } else {
                        HapticFeedbackConstantsCompat.SEGMENT_FREQUENT_TICK
                    },
                )
                fun tap(band: Int, uptime: Long) {
                    if (band == tappedBand && uptime - tappedAt < DOUBLE_TAP_MS) {
                        tappedBand = -1
                        if (levels.value[band] != 0) tick(0)
                        reset(band)
                    } else {
                        tappedBand = band
                        tappedAt = uptime
                    }
                    state.peek(band)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val band = (down.position.x / size.width * BANDS).toInt().coerceIn(0, BANDS - 1)
                    val perDb = (size.height - 2 * PlotInset.toPx()) / (2 * MAX_DB)
                    val start = levels.value[band]
                    val handleY = size.height / 2f - start * perDb
                    if (abs(down.position.y - handleY) > GrabReach.toPx()) {
                        waitForUpOrCancellation()?.let { tap(band, it.uptimeMillis) }
                        return@awaitEachGesture
                    }
                    state.touch(band)
                    try {
                        var moved = 0f
                        var last = start
                        fun follow() {
                            val position = (start - moved / perDb).coerceIn(-MAX_DB.toFloat(), MAX_DB.toFloat())
                            val level = levelFor(position)
                            shown[band] = if (level == 0) 0f else position
                            frame++
                            if (level == last) return
                            last = level
                            tick(level)
                            change(band, level)
                        }
                        val drag = awaitVerticalTouchSlopOrCancellation(down.id) { move, over ->
                            move.consume()
                            moved = over
                        }
                        if (drag != null) {
                            state.isDragging = true
                            follow()
                            verticalDrag(drag.id) {
                                moved += it.positionChange().y
                                it.consume()
                                follow()
                            }
                        } else {
                            currentEvent.changes
                                .firstOrNull { it.id == down.id && !it.pressed && !it.isConsumed }
                                ?.let { tap(band, it.uptimeMillis) }
                        }
                    } finally {
                        state.release()
                        finish()
                    }
                }
            }
            .drawWithCache {
                val inset = PlotInset.toPx()
                val middle = size.height / 2f
                val perDb = (size.height - 2 * inset) / (2 * MAX_DB)
                val step = size.width / BANDS
                val ys = FloatArray(BANDS)
                val slopes = FloatArray(BANDS)
                val curve = Path()
                val fill = Path()
                val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val dash = 4.dp.toPx()
                val ghostStroke = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, 2 * dash)),
                )
                val focusRing = Stroke(2.dp.toPx())
                fun Path.follow(fraction: Float) {
                    for (i in ys.indices) {
                        ys[i] = (middle - shown[i] * fraction * perDb).coerceIn(inset, size.height - inset)
                    }
                    setCurve(ys, step / 2f, step, slopes)
                }
                onDrawBehind {
                    frame // Redraws for every change of [shown].
                    val on = onFraction.value
                    val visible = on.coerceIn(0f, 1f)
                    drawLine(zeroColor, Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())

                    if (visible < 1f) {
                        curve.follow(1f)
                        drawPath(curve, outline, alpha = 1f - visible, style = ghostStroke)
                    }

                    curve.follow(on)
                    fill.rewind()
                    fill.addPath(curve)
                    fill.lineTo(size.width - step / 2f, middle)
                    fill.lineTo(step / 2f, middle)
                    fill.close()
                    drawPath(fill, primary, alpha = 0.14f * visible)
                    drawPath(curve, outline, alpha = 1f - visible, style = stroke)
                    drawPath(curve, primary, alpha = visible, style = stroke)

                    if (!isEditable) return@onDrawBehind
                    val touched = grab.value.coerceAtLeast(0f)
                    for (i in ys.indices) {
                        val center = Offset(step * (i + 0.5f), ys[i])
                        val growth = if (i == state.shownBand) touched else 0f
                        if (growth > 0f) {
                            drawLine(zeroColor, Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx(), alpha = growth.coerceAtMost(1f))
                            drawCircle(primary, HaloRadius.toPx() * growth, center, alpha = 0.16f)
                        }
                        val radius = HandleRadius.toPx() + (DraggedHandleRadius - HandleRadius).toPx() * growth
                        drawCircle(primary, radius, center, alpha = visible)
                        if (i == state.focusedBand) drawCircle(primary, HaloRadius.toPx(), center, style = focusRing)
                    }
                }
            },
    )
}

/** Whole dB for a dragged handle, with a slightly wider stop at 0 so it is easy to come back to. */
internal fun levelFor(db: Float): Int =
    if (abs(db) < 0.75f) 0 else db.roundToInt().coerceIn(-MAX_DB, MAX_DB)

/** One slider per band over the drawing, in reading order. */
@Composable
private fun BandSemantics(
    levels: State<List<Int>>,
    isEditable: Boolean,
    onBandChange: (Int, Int) -> Unit,
    onBandChangeFinished: () -> Unit,
    onBandReset: (Int) -> Unit,
    state: BandPlotState,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        repeat(BANDS) { band ->
            BandNode(
                band = band,
                levels = levels,
                isEditable = isEditable,
                onChange = { db ->
                    state.peek(band)
                    onBandChange(band, db)
                    onBandChangeFinished()
                },
                onReset = { onBandReset(band) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { state.focusChanged(band, it.isFocused) },
            )
        }
    }
}

/** Its own function so that a step of a drag recomposes only the band that moves. */
@Composable
private fun BandNode(
    band: Int,
    levels: State<List<Int>>,
    isEditable: Boolean,
    onChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val name = stringResource(R.string.eq_band_frequency_cd, EqualizerPreset.BAND_FREQUENCIES_HZ[band].toString())
    val resetLabel = stringResource(R.string.eq_editor_reset_band)
    val change by rememberUpdatedState(onChange)
    val reset by rememberUpdatedState(onReset)
    Box(
        modifier = modifier
            // Read here, the level updates the semantics alone, without recomposition.
            .semantics {
                val level = levels.value[band]
                contentDescription = name
                stateDescription = resources.getString(R.string.eq_band_gain_cd, signedDb(level))
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = level.toFloat(),
                    range = -MAX_DB.toFloat()..MAX_DB.toFloat(),
                    steps = 2 * MAX_DB - 1,
                )
                if (!isEditable) {
                    disabled()
                    return@semantics
                }
                setProgress { target ->
                    change(target.roundToInt())
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(resetLabel) {
                        reset()
                        true
                    },
                )
            }
            .onKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionUp -> 1
                    Key.DirectionDown -> -1
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) change(levels.value[band] + step)
                true
            }
            .focusable(enabled = isEditable),
    )
}

@Composable
private fun FrequencyLabels(state: BandPlotState, modifier: Modifier = Modifier) {
    // Ten labels stop fitting side by side when the text is enlarged; every second one still reads.
    val stride = if (LocalDensity.current.fontScale > 1.3f) 2 else 1
    Row(modifier = modifier.fillMaxWidth().height(16.dp * LocalDensity.current.fontScale).clearAndSetSemantics {}) {
        EqualizerPreset.BAND_FREQUENCIES_HZ.forEachIndexed { band, hz ->
            val isActive by remember(state, band) {
                derivedStateOf { state.activeBand == band || state.focusedBand == band }
            }
            // Every band keeps its own share of the width, so a label stays under its handle.
            if (band % stride == 0) {
                Text(
                    text = if (hz < 1_000) hz.toString() else "${hz / 1_000}k",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isActive) FontWeight.Bold else null,
                    color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .weight(1f)
                        .wrapContentWidth(unbounded = true),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** "+4", "0", "-3", with a left-to-right mark that keeps the sign before the digits in Arabic. */
internal fun signedDb(db: Int): String = if (db > 0) "\u200E+$db" else "\u200E$db"

/** "125 Hz", "2 kHz". */
@Composable
internal fun bandLabel(hz: Int): String = if (hz < 1_000) {
    stringResource(R.string.audio_value_hz, hz.toString())
} else {
    stringResource(R.string.audio_value_khz, (hz / 1_000).toString())
}
