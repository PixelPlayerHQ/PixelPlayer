package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pixel.player.R
import kotlinx.coroutines.flow.first

/**
 * Goes back once the album or artist of the page is [isRemoved]. A back gesture already shows the
 * page while another one is on top, where [goBack] does nothing, so this waits until it is resumed.
 */
@Composable
internal fun CloseRemovedDetailPage(isRemoved: Boolean, goBack: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isRemoved, lifecycle, goBack) {
        if (isRemoved) {
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            goBack()
        }
    }
}

/** An album or artist page without its content: it is loading, or it failed with [error]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DetailPageStatus(
    error: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (error == null) {
            ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                FilledTonalButton(onClick = onRetry) {
                    Text(stringResource(R.string.library_retry))
                }
            }
        }
        // In the same place as in CollapsibleCommonTopBar, which takes over with the content.
        ExpressiveBackButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(LocalScreenSideMargins.current)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 4.dp)
        )
    }
}
