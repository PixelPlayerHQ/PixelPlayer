package com.pixel.player.presentation.components.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import kotlinx.coroutines.delay

internal val AudioQualityChipTouchHeight = 48.dp

/** How long the previous label may stay while the new song's quality is still being read. */
private const val QUALITY_SETTLE_TIMEOUT_MS = 600L
private const val MORPH_MS = 350
private const val FADE_OUT_MS = 120

/**
 * The quality to show for [info], or null for none. A new song reports its codec, bitrate and bit
 * depth one after another, after the library's values for it; the previous label stays until they
 * are complete and [isFromDecoder], so the chip changes once per song instead of flickering
 * through what came before.
 */
@Composable
internal fun rememberSettledAudioQuality(
    info: AudioQualityInfo,
    isFromDecoder: Boolean,
    enabled: Boolean
): AudioQualityInfo? {
    var shown by remember { mutableStateOf(info.takeIf { enabled && it.isComplete }) }
    LaunchedEffect(info, isFromDecoder, enabled) {
        val isSettled = info.isComplete && (isFromDecoder || shown == null)
        if (enabled && !isSettled) delay(QUALITY_SETTLE_TIMEOUT_MS)
        shown = info.takeIf { enabled && it.chipLabel() != null }
    }
    return shown
}

/**
 * Small pill with the playing file's quality. Its touch target is 48 dp tall and starts at the
 * pill's top. When the quality changes, only the parts that differ roll over to the new value.
 */
@Composable
internal fun AudioQualityChip(
    quality: AudioQualityInfo?,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = updateTransition(quality, label = "audioQualityChip")
    transition.AnimatedVisibility(
        visible = { it != null },
        modifier = modifier,
        enter = fadeIn(morphSpec()) + scaleIn(morphSpec(), initialScale = 0.85f),
        exit = fadeOut(tween(FADE_OUT_MS)) + scaleOut(tween(FADE_OUT_MS), targetScale = 0.85f),
    ) {
        // The last quality stays drawn while the chip leaves.
        val shown = transition.targetState ?: transition.currentState ?: return@AnimatedVisibility
        val description = stringResource(R.string.player_audio_quality_chip_cd, shown.chipLabel().orEmpty())
        val interactionSource = remember { MutableInteractionSource() }
        val chipContentColor = contentColor.copy(alpha = 0.96f)
        Box(
            modifier = Modifier
                .heightIn(min = AudioQualityChipTouchHeight)
                .widthIn(min = AudioQualityChipTouchHeight)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick
                )
                .clearAndSetSemantics { contentDescription = description },
            contentAlignment = Alignment.TopCenter
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.14f))
                    .indication(interactionSource, ripple())
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = shown.tier == AudioQualityTier.HI_RES_LOSSLESS,
                    enter = fadeIn(morphSpec()) + expandHorizontally(morphSpec()),
                    exit = fadeOut(tween(FADE_OUT_MS)) + shrinkHorizontally(morphSpec()),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HighQuality,
                        contentDescription = null,
                        tint = chipContentColor,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(14.dp)
                    )
                }
                // The label reads left to right in every language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val parts = shown.chipParts
                        RollingLabelPart(parts.codec, chipContentColor)
                        RollingLabelPart(parts.detail, chipContentColor)
                        RollingLabelPart(parts.rate, chipContentColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun RollingLabelPart(text: String, color: Color) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(morphSpec()) + slideInVertically(morphSpec()) { it / 2 }) togetherWith
                (fadeOut(tween(FADE_OUT_MS)) + slideOutVertically(morphSpec()) { -it / 2 }) using
                SizeTransform(clip = false) { _, _ -> morphSpec() }
        },
        contentAlignment = Alignment.CenterStart,
        label = "audioQualityPart"
    ) { part ->
        Text(
            text = part,
            color = color,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** One spec for every part keeps the pill's edges moving as one; a spring could overshoot below zero width. */
private fun <T> morphSpec(): FiniteAnimationSpec<T> = tween(MORPH_MS, easing = FastOutSlowInEasing)
