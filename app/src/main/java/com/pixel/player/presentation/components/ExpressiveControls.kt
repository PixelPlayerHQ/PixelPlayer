package com.pixel.player.presentation.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap

/** The back button of every secondary screen: a tonal circle that squares off while pressed. */
@Composable
fun ExpressiveBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.auth_cd_back)
        )
    }
}

/**
 * Clips a row of a segmented group and rounds it further while it is pressed. The corner is read
 * in the layer block, so the morph never recomposes the row.
 */
@Composable
fun Modifier.pressMorphClip(
    interactionSource: InteractionSource,
    restCorner: Dp = SegmentedRowCorner,
    pressedCorner: Dp = SegmentedGroupCorner
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val corner = animateDpAsState(
        targetValue = if (pressed) pressedCorner else restCorner,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressMorphCorner"
    )
    return graphicsLayer {
        clip = true
        // The expressive spring overshoots, and a negative radius throws.
        shape = RoundedCornerShape(corner.value.coerceAtLeast(0.dp))
    }
}

/** Groups [SegmentedActionItem]s: large outer corners, small inner ones and a narrow gap. */
@Composable
fun SegmentedActionGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SegmentedGroupCorner)),
        verticalArrangement = Arrangement.spacedBy(SegmentedRowGap),
        content = content
    )
}

/** One action of a sheet or menu, drawn as a list row inside a [SegmentedActionGroup]. */
@Composable
fun SegmentedActionItem(
    label: String,
    icon: Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        // pressMorphClip draws the shape.
        shape = RectangleShape,
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            trailingContent?.invoke()
        }
    }
}

/** The title of a bottom sheet. */
@Composable
fun SheetTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    textAlign: TextAlign = TextAlign.Start,
    contentPadding: PaddingValues = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
    maxLines: Int = Int.MAX_VALUE,
    autoSize: TextAutoSize? = null
) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmallEmphasized,
        color = color,
        textAlign = textAlign,
        autoSize = autoSize,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
            .semantics { heading() }
    )
}

private val SelectionTitleAutoSize =
    WholeWordAutoSize(maxFontSizeSp = 24f, minFontSizeSp = 14f, singleLineMinFontSizeSp = 20f)

/**
 * The title of a multi-selection sheet, next to the covers of what is selected. It shrinks and
 * takes a second line there, because "seleccionadas" is wider than the room the covers leave.
 */
@Composable
fun SelectionSheetTitle(text: String, modifier: Modifier = Modifier) {
    SheetTitle(
        text = text,
        modifier = modifier,
        contentPadding = PaddingValues(),
        maxLines = 2,
        autoSize = SelectionTitleAutoSize
    )
}

/**
 * A secondary screen under the collapsing top bar the settings use. [content] fills the screen
 * and passes the bar it is given to [screenContentPadding], or takes its padding. Its list has to
 * use [lazyListState], because the bar only expands while that list is at its start.
 */
@Composable
fun CollapsibleTopBarScreen(
    title: String,
    onBackClick: () -> Unit,
    lazyListState: LazyListState,
    modifier: Modifier = Modifier,
    expandedHeight: Dp = 180.dp,
    titleMaxLines: Int = 2,
    collapsedTitleEndPadding: Dp = 24.dp,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable BoxScope.(topBar: CollapsibleTopBarState) -> Unit
) {
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = 64.dp + statusBarHeight,
        maxHeight = expandedHeight
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(topBarState.nestedScrollConnection)
    ) {
        content(topBarState)
        CollapsibleCommonTopBar(
            title = title,
            state = topBarState,
            onBackClick = onBackClick,
            collapsedTitleEndPadding = collapsedTitleEndPadding,
            maxLines = titleMaxLines,
            actions = actions
        )
    }
}
