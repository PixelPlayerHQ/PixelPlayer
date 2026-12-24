package com.pixel.player.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Top bar for a list that starts with its own large header: only the back button over the header,
 * gaining a background and [title] once the list has scrolled by [handoverOffset], so rows never
 * show through the status bar.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HeaderRevealTopBar(
    title: String,
    lazyListState: LazyListState,
    handoverOffset: Dp,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val handoverPx = with(LocalDensity.current) { handoverOffset.roundToPx() }
    val headerGone by remember(lazyListState, handoverPx) {
        derivedStateOf {
            lazyListState.firstVisibleItemIndex > 0 || lazyListState.firstVisibleItemScrollOffset > handoverPx
        }
    }
    val reveal = animateFloatAsState(
        targetValue = if (headerGone) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "headerRevealTopBar"
    )
    val containerColor = MaterialTheme.colorScheme.surfaceContainer
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind { drawRect(containerColor, alpha = reveal.value) }
            .statusBarsPadding()
            .padding(LocalScreenSideMargins.current)
            .height(64.dp)
            // The bottom padding puts the button where the collapsing top bar has it.
            .padding(start = 12.dp, end = 24.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExpressiveBackButton(onClick = onBackClick)
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // The header already announces the title while it is on screen.
            modifier = Modifier
                .graphicsLayer { alpha = reveal.value }
                .then(if (headerGone) Modifier else Modifier.clearAndSetSemantics { })
        )
    }
}
