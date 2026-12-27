package com.pixel.player.presentation.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.PlayerLayout
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.player.PlayerLayoutViewModel
import com.pixel.player.presentation.components.screenContentPadding

private val PreviewCorner = 24.dp

/** Chooses how the full player is arranged, from a small picture of each layout. */
@Composable
fun PlayerLayoutSettingsScreen(onBackClick: () -> Unit) {
    val viewModel: PlayerLayoutViewModel = hiltViewModel()
    val storedPreferences by viewModel.preferences.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.player_layout_title),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = miniPlayerClearance()
            )
        ) {
            // Only once they are read, or the previews would first show and then leave the defaults.
            val preferences = storedPreferences ?: return@LazyColumn
            item(key = "previews", contentType = "previews") {
                val coverSquareness = animateFloatAsState(
                    targetValue = if (preferences.squareCover) 1f else 0f,
                    animationSpec = tween(450, easing = FastOutSlowInEasing),
                    label = "previewCoverSquareness"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
                ) {
                    LayoutPreview(
                        label = stringResource(R.string.player_layout_default),
                        isSelected = preferences.layout == PlayerLayout.DEFAULT,
                        onClick = { viewModel.setLayout(PlayerLayout.DEFAULT) },
                        coverSquareness = null,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    LayoutPreview(
                        label = stringResource(R.string.player_layout_expressive),
                        isSelected = preferences.layout == PlayerLayout.EXPRESSIVE,
                        onClick = { viewModel.setLayout(PlayerLayout.EXPRESSIVE) },
                        coverSquareness = coverSquareness,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            item(key = "note", contentType = "note") {
                Text(
                    text = stringResource(R.string.player_layout_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)
                )
            }
            item(key = "options", contentType = "options") {
                ExpressiveSettingsGroup {
                    SwitchSettingItem(
                        title = stringResource(R.string.player_layout_square_cover_title),
                        subtitle = stringResource(R.string.player_layout_square_cover_subtitle),
                        checked = preferences.squareCover,
                        onCheckedChange = viewModel::setSquareCover,
                        enabled = preferences.layout == PlayerLayout.EXPRESSIVE,
                        leadingIcon = {
                            Icon(Icons.Rounded.CropSquare, null, tint = MaterialTheme.colorScheme.secondary)
                        }
                    )
                }
            }
        }
    }
}

/** @param coverSquareness for the expressive layout, how far its cover is inset; null draws the default one. */
@Composable
private fun LayoutPreview(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    coverSquareness: State<Float>?,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .widthIn(max = 220.dp)
            .clip(RoundedCornerShape(PreviewCorner))
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 18f)
                .clip(RoundedCornerShape(PreviewCorner))
                .background(colors.primaryContainer)
                .playerPicture(colors, coverSquareness)
                .border(
                    width = if (isSelected) 3.dp else 1.dp,
                    color = if (isSelected) colors.primary else colors.outlineVariant,
                    shape = RoundedCornerShape(PreviewCorner)
                )
        )
        Row(
            modifier = Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .then(
                        if (isSelected) {
                            Modifier.background(colors.primary)
                        } else {
                            Modifier.border(2.dp, colors.outline, CircleShape)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (isSelected) colors.primary else colors.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

/** Draws a small player in [colors]. All its measures are fractions of its width. */
private fun Modifier.playerPicture(colors: ColorScheme, coverSquareness: State<Float>?): Modifier =
    drawWithCache {
        val w = size.width
        val coverBrush = Brush.linearGradient(
            colors = listOf(colors.tertiary, colors.primary),
            start = Offset.Zero,
            end = Offset(w, w)
        )
        val wideCover = Rect(0f, 0f, w, w * 1.05f)
        val insetCover = Rect(Offset(w * 0.08f, w * 0.24f), Size(w * 0.84f, w * 0.84f))
        val meltTop = wideCover.height * 0.55f
        val melt = Brush.verticalGradient(
            colors = listOf(colors.primaryContainer.copy(alpha = 0f), colors.primaryContainer),
            startY = meltTop,
            endY = wideCover.bottom
        )
        val meltSize = Size(w, wideCover.bottom - meltTop)

        onDrawBehind {
            // Titles start on the side the language is read from.
            scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                if (coverSquareness == null) {
                    drawCover(insetCover, corner = w * 0.08f, coverBrush, colors)
                } else {
                    val square = coverSquareness.value
                    val cover = lerp(wideCover, insetCover, square)
                    drawCover(cover, corner = w * 0.08f * square, coverBrush, colors)
                    if (square < 1f) {
                        translate(top = cover.bottom - wideCover.bottom) {
                            drawRect(melt, topLeft = Offset(0f, meltTop), size = meltSize, alpha = 1f - square)
                        }
                    }
                }
                drawTopBar(colors)
                if (coverSquareness == null) drawDefaultControls(colors) else drawExpressiveControls(colors)
            }
        }
    }

private fun DrawScope.drawCover(cover: Rect, corner: Float, brush: Brush, colors: ColorScheme) {
    drawRoundRect(brush, topLeft = cover.topLeft, size = cover.size, cornerRadius = CornerRadius(corner))
    drawCircle(colors.onPrimary, radius = cover.width * 0.26f, center = cover.center, alpha = 0.3f)
    drawCircle(colors.onPrimary, radius = cover.width * 0.08f, center = cover.center, alpha = 0.6f)
}

private fun DrawScope.drawTopBar(colors: ColorScheme) {
    val w = size.width
    drawCircle(colors.onPrimary, radius = w * 0.045f, center = Offset(w * 0.125f, w * 0.14f))
    drawPill(colors.onPrimary, left = 0.72f, top = 0.095f, width = 0.2f, height = 0.09f)
}

private fun DrawScope.drawDefaultControls(colors: ColorScheme) {
    val text = colors.onPrimaryContainer
    drawPill(text, left = 0.08f, top = 1.17f, width = 0.5f, height = 0.055f)
    drawPill(text.copy(alpha = 0.6f), left = 0.08f, top = 1.255f, width = 0.32f, height = 0.035f)
    drawSeekBar(text, top = 1.38f)
    drawPill(colors.primary, left = 0.12f, top = 1.5f, width = 0.23f, height = 0.17f)
    drawPill(colors.tertiary, left = 0.37f, top = 1.5f, width = 0.26f, height = 0.17f, corner = 0.05f)
    drawPill(colors.primary, left = 0.65f, top = 1.5f, width = 0.23f, height = 0.17f)
    drawPill(colors.onPrimary, left = 0.1f, top = 1.76f, width = 0.8f, height = 0.12f)
}

private fun DrawScope.drawExpressiveControls(colors: ColorScheme) {
    val text = colors.onPrimaryContainer
    drawPill(text, left = 0.08f, top = 1.14f, width = 0.6f, height = 0.085f)
    drawPill(text.copy(alpha = 0.6f), left = 0.08f, top = 1.255f, width = 0.4f, height = 0.05f)
    drawPill(colors.onPrimary, left = 0.78f, top = 1.15f, width = 0.14f, height = 0.14f)
    drawSeekBar(text, top = 1.38f)
    drawPill(colors.primary, left = 0.08f, top = 1.48f, width = 0.19f, height = 0.22f)
    drawPill(colors.tertiary, left = 0.29f, top = 1.48f, width = 0.42f, height = 0.22f, corner = 0.065f)
    drawPill(colors.primary, left = 0.73f, top = 1.48f, width = 0.19f, height = 0.22f)
    drawPill(colors.onPrimary, left = 0.1f, top = 1.78f, width = 0.8f, height = 0.12f)
}

private fun DrawScope.drawSeekBar(color: Color, top: Float) {
    drawPill(color.copy(alpha = 0.25f), left = 0.08f, top = top, width = 0.84f, height = 0.025f)
    drawPill(color, left = 0.08f, top = top, width = 0.36f, height = 0.025f)
}

/** A round rect in fractions of the width of the picture, fully round unless it has a [corner]. */
private fun DrawScope.drawPill(
    color: Color,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    corner: Float = minOf(width, height) / 2f
) {
    val w = size.width
    drawRoundRect(
        color = color,
        topLeft = Offset(left * w, top * w),
        size = Size(width * w, height * w),
        cornerRadius = CornerRadius(corner * w)
    )
}
