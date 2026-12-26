package com.pixel.player.presentation.components.subcomps

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.R

/** The "E" in front of an explicit song's artist. [tint] is read while drawing, so it can animate. */
@Composable
fun ExplicitBadge(
    tint: ColorProducer,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Icon(
        painter = rememberVectorPainter(Icons.Rounded.Explicit),
        tint = tint,
        contentDescription = stringResource(R.string.cd_explicit_song),
        modifier = modifier
            .padding(end = 4.dp)
            .size(size)
    )
}
