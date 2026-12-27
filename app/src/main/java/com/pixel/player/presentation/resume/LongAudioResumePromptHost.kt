package com.pixel.player.presentation.resume

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.utils.formatDuration

/** Clears the buttons at the top of the open player. */
private val PlayerTopBarHeight = 72.dp

/**
 * Offers to continue a long song where it was left: [bottomPadding] above the bottom edge, or
 * over the cover while [isPlayerOpen]. The controller takes the offer back after a while.
 */
@Composable
fun BoxScope.LongAudioResumePromptHost(
    isPlayerOpen: () -> Boolean,
    bottomPadding: Dp,
    viewModel: LongAudioResumeViewModel = hiltViewModel()
) {
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    // Stays while the prompt fades out.
    val shownPosition = rememberLastShown(prompt)?.let { formatDuration(it.positionMs) }.orEmpty()
    val isAtTop = isPlayerOpen()

    AnimatedVisibility(
        visible = prompt != null,
        modifier = Modifier
            .align(if (isAtTop) Alignment.TopCenter else Alignment.BottomCenter)
            .then(
                if (isAtTop) {
                    Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = PlayerTopBarHeight)
                } else {
                    Modifier.padding(bottom = bottomPadding)
                }
            )
            .padding(horizontal = 16.dp)
            .widthIn(max = 420.dp),
        enter = fadeIn() + slideInVertically(initialOffsetY = { if (isAtTop) -it else it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { if (isAtTop) -it else it })
    ) {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.inverseSurface,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
                Text(
                    text = stringResource(R.string.long_audio_resume_prompt, shownPosition),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inverseOnSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = viewModel::startOver) {
                        Text(
                            text = stringResource(R.string.long_audio_resume_start_over),
                            color = colors.inverseOnSurface
                        )
                    }
                    TextButton(onClick = viewModel::continueFromPrompt) {
                        Text(
                            text = stringResource(R.string.long_audio_resume_continue),
                            color = colors.inversePrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
