package com.lostf1sh.pixelplayeross.presentation.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.WindowManager
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.net.toUri
import com.lostf1sh.pixelplayeross.BuildConfig
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.update.AppReleaseSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

/** Screen bounds of a laid-out node, or null while it is detached, empty or not yet placed. */
internal fun LayoutCoordinates.whatsNewAnchorBounds(): Rect? {
    if (!isAttached || size.width == 0 || size.height == 0) return null
    val topLeft = localToScreen(Offset.Zero)
    val bottomRight = localToScreen(Offset(size.width.toFloat(), size.height.toFloat()))
    if (!topLeft.isValid() || !bottomRight.isValid()) return null
    return Rect(topLeft, bottomRight).takeUnless { it.isEmpty }
}

private fun Offset.isValid() = x.isFinite() && y.isFinite()

/**
 * What's new for the installed version, with the full changelog one tap away. The panel grows out
 * of [anchor] (the button that opened it) or, without one, out of its own center, and follows the
 * predictive back gesture. [openProgress] is hoisted so the anchor can fade itself out in step.
 * [updated] titles it as the first launch after an upgrade. [onClosed] runs once the close
 * animation has finished.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WhatsNewDialog(
    open: Boolean,
    anchor: Rect?,
    openProgress: Animatable<Float, AnimationVector1D>,
    updated: Boolean,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
) {
    val motionScheme = remember { MotionScheme.expressive() }
    val scope = rememberCoroutineScope()
    var isPresented by remember { mutableStateOf(open) }
    val backProgress = remember { Animatable(0f) }
    val historyBackProgress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableStateOf<Int?>(null) }
    var panelBounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(open) {
        if (open) {
            isPresented = true
            backProgress.snapTo(0f)
            historyBackProgress.snapTo(0f)
            swipeEdge = null
        } else if (isPresented) {
            openProgress.animateTo(0f, animationSpec = motionScheme.slowEffectsSpec())
            backProgress.snapTo(0f)
            historyBackProgress.snapTo(0f)
            swipeEdge = null
            panelBounds = null
            isPresented = false
            onClosed()
        }
    }

    LaunchedEffect(open, panelBounds != null) {
        if (open && panelBounds != null) {
            openProgress.animateTo(1f, animationSpec = motionScheme.slowEffectsSpec())
        }
    }

    if (!open && !isPresented) {
        return
    }

    val context = LocalContext.current
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val releaseListState = rememberLazyListState()
    val historyListState = rememberLazyListState()
    val history = remember { changelogVersions() }
    val currentRelease = remember(history) { history.releaseFor(BuildConfig.VERSION_NAME) }

    Dialog(
        onDismissRequest = { if (showHistory) showHistory = false else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            PredictiveBackHandler(enabled = open && showHistory) { progressFlow ->
                try {
                    progressFlow.collect { backEvent ->
                        historyBackProgress.snapTo(backEvent.progress)
                    }
                    historyBackProgress.snapTo(0f)
                    showHistory = false
                } catch (_: CancellationException) {
                    scope.launch {
                        historyBackProgress.animateTo(0f, animationSpec = motionScheme.fastEffectsSpec())
                    }
                }
            }
            PredictiveBackHandler(enabled = open && !showHistory) { progressFlow ->
                try {
                    progressFlow.collect { backEvent ->
                        swipeEdge = backEvent.swipeEdge
                        backProgress.snapTo(backEvent.progress)
                    }
                    val currentFraction = (openProgress.value - backProgress.value * 0.24f).coerceIn(0f, 1f)
                    openProgress.snapTo(currentFraction)
                    backProgress.snapTo(0f)
                    onDismiss()
                } catch (_: CancellationException) {
                    scope.launch {
                        backProgress.animateTo(0f, animationSpec = motionScheme.fastEffectsSpec())
                        swipeEdge = null
                    }
                }
            }
        } else {
            BackHandler(enabled = open) {
                if (showHistory) showHistory = false else onDismiss()
            }
        }

        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            onDispose { }
        }
        val colors = MaterialTheme.colorScheme
        val corner = 28.dp
        val density = LocalDensity.current
        val cornerPx = with(density) { corner.toPx() }
        val anchorHeightPx = with(density) { 40.dp.toPx() }
        // The anchor includes the 48dp touch target; the morph starts from the visible button.
        val anchorBounds = anchor?.let {
            val inset = ((it.height - anchorHeightPx) / 2f).coerceAtLeast(0f)
            Rect(it.left, it.top + inset, it.right, it.bottom - inset)
        }
        val maxShiftPx = with(density) { 14.dp.toPx() }
        var windowOrigin by remember { mutableStateOf(Offset.Zero) }
        val morphPath = remember { Path() }

        // Read Animatable values only inside draw/layer lambdas so morph & predictive-back
        // frames never recompose the dialog content tree.
        fun predictiveFraction(): Float = backProgress.value.coerceIn(0f, 1f)
        fun morphFraction(): Float = (openProgress.value - predictiveFraction() * 0.24f).coerceAtLeast(0f)
        fun clampedMorph(): Float = morphFraction().coerceIn(0f, 1f)
        fun scrimAlpha(): Float = (clampedMorph() * (1f - predictiveFraction() * 0.35f)).coerceIn(0f, 1f)
        fun predictiveShiftPx(): Float {
            val edgeDirection = when (swipeEdge) {
                BackEventCompat.EDGE_LEFT -> 1f
                BackEventCompat.EDGE_RIGHT -> -1f
                else -> 0f
            }
            return maxShiftPx * predictiveFraction() * edgeDirection
        }

        fun sourceRect(target: Rect): Rect =
            anchorBounds ?: Rect(center = target.center, radius = minOf(target.width, target.height) * 0.25f)

        fun currentContainerRect(): Rect? {
            val target = panelBounds ?: return anchorBounds
            val source = sourceRect(target)
            val morph = morphFraction()
            val width = lerp(source.width, target.width, morph).coerceAtLeast(1f)
            val height = lerp(source.height, target.height, morph).coerceAtLeast(1f)
            val left = lerp(source.left, target.left, morph) + predictiveShiftPx()
            val top = lerp(source.top, target.top, morph)
            return Rect(left, top, left + width, top + height)
        }

        fun currentContainerRadiusPx(rect: Rect): Float {
            val sourceRadius = anchorBounds?.let { minOf(it.width, it.height) / 2f } ?: (minOf(rect.width, rect.height) / 2f)
            return lerp(sourceRadius, cornerPx, morphFraction()).coerceAtLeast(0f)
        }

        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { windowOrigin = it.whatsNewAnchorBounds()?.topLeft ?: Offset.Zero }
                .drawBehind {
                    val clamped = clampedMorph()
                    drawRect(colors.scrim.copy(alpha = 0.42f * scrimAlpha()))
                    val rect = currentContainerRect() ?: return@drawBehind
                    val radius = currentContainerRadiusPx(rect)
                    drawRoundRect(
                        color = lerp(colors.surfaceContainerHigh, colors.surfaceContainer, clamped),
                        topLeft = rect.topLeft - windowOrigin,
                        size = rect.size,
                        alpha = (clamped / 0.3f).coerceIn(0f, 1f),
                        cornerRadius = CornerRadius(radius),
                    )
                }
        ) {
            Box(
                Modifier.matchParentSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                    .clearAndSetSemantics { }
            )
            Box(
                Modifier.fillMaxSize()
                    .drawWithContent {
                        val rect = currentContainerRect()
                        if (rect == null) {
                            drawContent()
                            return@drawWithContent
                        }
                        val localRect = rect.translate(-windowOrigin)
                        morphPath.rewind()
                        morphPath.addRoundRect(RoundRect(localRect, CornerRadius(currentContainerRadiusPx(rect))))
                        clipPath(morphPath) {
                            this@drawWithContent.drawContent()
                        }
                    }
            ) {
                Box(
                    Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 680.dp)
                            .onGloballyPositioned { panelBounds = it.whatsNewAnchorBounds() }
                            .clip(RoundedCornerShape(corner))
                            .graphicsLayer {
                                val morph = morphFraction()
                                val clamped = morph.coerceIn(0f, 1f)
                                val shiftPx = predictiveShiftPx()
                                val contentAlpha = ((clamped - 0.35f) / 0.5f).coerceIn(0f, 1f)
                                val contentScale = lerp(0.88f, 1f, clamped) *
                                    (1f - historyBackProgress.value * 0.04f)
                                val target = panelBounds
                                if (target != null) {
                                    val delta = (sourceRect(target).center - target.center) * (1f - morph)
                                    translationX = delta.x + shiftPx
                                    translationY = delta.y
                                } else {
                                    translationX = shiftPx
                                }
                                scaleX = contentScale
                                scaleY = contentScale
                                alpha = contentAlpha * (1f - historyBackProgress.value * 0.12f)
                            }
                            .pointerInput(Unit) { detectTapGestures { } }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(painterResource(R.drawable.pixelplayer_base_monochrome), null, Modifier.size(24.dp))
                            AnimatedContent(
                                targetState = showHistory,
                                modifier = Modifier.weight(1f),
                                transitionSpec = {
                                    (fadeIn(motionScheme.fastEffectsSpec()) +
                                        slideInHorizontally(motionScheme.fastEffectsSpec()) {
                                            if (targetState) it / 4 else -it / 4
                                        })
                                        .togetherWith(
                                            fadeOut(motionScheme.fastEffectsSpec()) +
                                                slideOutHorizontally(motionScheme.fastEffectsSpec()) {
                                                    if (targetState) -it / 4 else it / 4
                                                }
                                        )
                                },
                                label = "whats_new_title",
                            ) { historyVisible ->
                                val title = when {
                                    historyVisible -> R.string.presentation_batch_g_changelog_title
                                    updated -> R.string.updates_installed_title
                                    else -> R.string.whats_new_title
                                }
                                Text(
                                    stringResource(title),
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                            }
                        }
                        AnimatedContent(
                            targetState = showHistory,
                            modifier = Modifier.weight(1f, fill = false),
                            transitionSpec = {
                                (fadeIn(motionScheme.fastEffectsSpec()) +
                                    slideInHorizontally(motionScheme.slowEffectsSpec()) {
                                        if (targetState) it / 5 else -it / 5
                                    })
                                    .togetherWith(
                                        fadeOut(motionScheme.fastEffectsSpec()) +
                                            slideOutHorizontally(motionScheme.slowEffectsSpec()) {
                                                if (targetState) -it / 5 else it / 5
                                            }
                                    )
                            },
                            label = "whats_new_body",
                        ) { historyVisible ->
                            LazyColumn(
                                state = if (historyVisible) historyListState else releaseListState,
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                if (historyVisible) {
                                    items(history, key = { it.version }, contentType = { "changelog_version" }) { version ->
                                        ChangelogVersionItem(version)
                                    }
                                } else {
                                    item(key = "installed_version") {
                                        Text(
                                            stringResource(R.string.updates_installed_version, BuildConfig.VERSION_NAME),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (currentRelease != null) {
                                        item(key = currentRelease.version) { ChangelogVersionItem(currentRelease) }
                                    } else {
                                        item(key = "no_release_notes") {
                                            Text(
                                                stringResource(R.string.whats_new_notes_online),
                                                style = MaterialTheme.typography.bodyLarge,
                                            )
                                        }
                                    }
                                    item(key = "changelog_history") {
                                        TextButton(
                                            onClick = { showHistory = true },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.whats_new_view_changelog))
                                        }
                                    }
                                }
                            }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            if (showHistory) {
                                TextButton(onClick = { showHistory = false }) {
                                    Text(stringResource(R.string.whats_new_back))
                                }
                                TextButton(onClick = { context.openUrl(AppReleaseSource.RELEASES_URL) }) {
                                    Text(stringResource(R.string.presentation_batch_g_changelog_view_github))
                                }
                            } else {
                                TextButton(onClick = {
                                    context.openUrl(AppReleaseSource.releasePageUrl(BuildConfig.VERSION_NAME))
                                }) {
                                    Text(stringResource(R.string.updates_action_release_notes))
                                }
                            }
                            Button(onClick = onDismiss) {
                                Text(stringResource(R.string.whats_new_close))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (error: ActivityNotFoundException) {
        Timber.w(error, "No activity to open $url")
    }
}
