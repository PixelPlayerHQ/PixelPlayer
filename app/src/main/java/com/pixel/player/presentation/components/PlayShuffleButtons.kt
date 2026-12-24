package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixel.player.R

private val PlayButtonShapes = ButtonShapes(
    shape = RoundedCornerShape(topStart = 60.dp, topEnd = 14.dp, bottomStart = 60.dp, bottomEnd = 14.dp),
    pressedShape = RoundedCornerShape(14.dp)
)
private val ShuffleButtonShapes = ButtonShapes(
    shape = RoundedCornerShape(topStart = 14.dp, topEnd = 60.dp, bottomStart = 14.dp, bottomEnd = 60.dp),
    pressedShape = RoundedCornerShape(14.dp)
)

/** Play and Shuffle above a list of songs. Labels too long for one row put them on two. */
@Composable
fun PlayShuffleButtons(
    playLabel: String,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onPlay,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp),
            enabled = enabled,
            shapes = PlayButtonShapes
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(playLabel, textAlign = TextAlign.Center)
        }
        FilledTonalButton(
            onClick = onShuffle,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp),
            enabled = enabled,
            shapes = ShuffleButtonShapes
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.shortcut_shuffle_short), textAlign = TextAlign.Center)
        }
    }
}
