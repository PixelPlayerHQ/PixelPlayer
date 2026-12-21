package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans

/** Height of the control, collapsed or expanded; also the collapsed width. */
internal val ExpandingSearchFabSize: Dp = 56.dp
private val SearchFabCorner = 16.dp
private val SearchFabPressedCorner = 10.dp

/**
 * The container width for [animatedWidth] inside a slot [availableWidth] wide. Spring overshoot
 * must not exceed the slot, and an exit animation can measure the slot narrower than the
 * collapsed FAB (even zero wide), so the lower bound shrinks with it instead of crashing
 * `coerceIn` with an empty range.
 */
internal fun boundedSearchFabWidth(animatedWidth: Dp, availableWidth: Dp): Dp =
    animatedWidth.coerceIn(ExpandingSearchFabSize.coerceAtMost(availableWidth), availableWidth)

/**
 * A FAB that morphs into a search bar: the container grows from its end edge to the full width
 * it is given, its corners round into a pill and its colours move from the FAB's primary
 * container to a calmer secondary container while the field fades in. Spatial springs drive
 * size and shape, effects springs drive colour and alpha.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpandingSearchFab(
    expanded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    placeholder: String,
    searchContentDescription: String,
    closeContentDescription: String,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = remember { MotionScheme.expressive() }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val pressInteraction = remember { MutableInteractionSource() }
    val pressed by pressInteraction.collectIsPressedAsState()

    var wasExpanded by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (expanded) {
            // The field joins composition in the same frame; wait for it to attach.
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        } else if (wasExpanded) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
        wasExpanded = expanded
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.BottomEnd) {
        val transition = updateTransition(targetState = expanded, label = "searchFab")
        val width by transition.animateDp(
            transitionSpec = { motion.defaultSpatialSpec() },
            label = "searchFabWidth"
        ) { if (it) maxWidth else ExpandingSearchFabSize }
        val restingCorner by transition.animateDp(
            transitionSpec = { motion.defaultSpatialSpec() },
            label = "searchFabCorner"
        ) { if (it) ExpandingSearchFabSize / 2 else SearchFabCorner }
        // Expressive press response on the FAB: its corners tighten while held.
        val pressedCornerDelta by animateDpAsState(
            targetValue = if (pressed && !expanded) SearchFabCorner - SearchFabPressedCorner else 0.dp,
            animationSpec = motion.fastSpatialSpec(),
            label = "searchFabPress"
        )
        val containerColor by transition.animateColor(
            transitionSpec = { motion.defaultEffectsSpec() },
            label = "searchFabContainer"
        ) { if (it) colors.secondaryContainer else colors.primaryContainer }
        val contentColor by transition.animateColor(
            transitionSpec = { motion.defaultEffectsSpec() },
            label = "searchFabContent"
        ) { if (it) colors.onSecondaryContainer else colors.onPrimaryContainer }
        val fieldAlpha by transition.animateFloat(
            transitionSpec = { if (targetState) motion.slowEffectsSpec() else motion.fastEffectsSpec() },
            label = "searchFieldAlpha"
        ) { if (it) 1f else 0f }

        val shape = RoundedCornerShape((restingCorner - pressedCornerDelta).coerceAtLeast(0.dp))
        val showField = transition.currentState || transition.targetState

        Box(
            modifier = Modifier
                .size(width = boundedSearchFabWidth(width, maxWidth), height = ExpandingSearchFabSize)
                .shadow(elevation = 6.dp, shape = shape, clip = false)
                .clip(shape)
                .background(containerColor)
                .then(
                    if (!expanded) {
                        Modifier
                            .clickable(
                                interactionSource = pressInteraction,
                                indication = ripple(color = contentColor),
                                onClick = onExpand
                            )
                            .semantics {
                                role = Role.Button
                                contentDescription = searchContentDescription
                            }
                    } else {
                        Modifier
                    }
                ),
        ) {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The leading slot is as wide as the container is tall, so the icon stays centred
                // in the FAB and slides out with the container's start edge as it grows.
                Box(
                    modifier = Modifier.size(ExpandingSearchFabSize),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = expanded,
                        transitionSpec = {
                            (scaleIn(motion.fastSpatialSpec(), initialScale = 0.6f) + fadeIn(motion.fastEffectsSpec()))
                                .togetherWith(scaleOut(motion.fastSpatialSpec(), targetScale = 0.6f) + fadeOut(motion.fastEffectsSpec()))
                        },
                        label = "searchFabLeadingIcon"
                    ) { isExpanded ->
                        if (isExpanded) {
                            IconButton(
                                onClick = onCollapse,
                                colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = closeContentDescription)
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                if (showField) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = fieldAlpha },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = RoundedSans,
                            color = contentColor
                        )
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            enabled = expanded,
                            singleLine = true,
                            textStyle = textStyle,
                            cursorBrush = SolidColor(contentColor),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier
                                .focusRequester(focusRequester)
                                .padding(end = 4.dp),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = placeholder,
                                            style = textStyle,
                                            color = contentColor.copy(alpha = 0.7f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded && query.isNotEmpty(),
                        enter = scaleIn(motion.fastSpatialSpec(), initialScale = 0.4f) + fadeIn(motion.fastEffectsSpec()),
                        exit = scaleOut(motion.fastSpatialSpec(), targetScale = 0.4f) + fadeOut(motion.fastEffectsSpec())
                    ) {
                        IconButton(
                            onClick = {
                                onQueryChange("")
                                runCatching { focusRequester.requestFocus() }
                            },
                            modifier = Modifier.padding(end = 4.dp),
                            colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(contentColor.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = clearContentDescription,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
