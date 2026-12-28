package com.pixel.player.presentation.components

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.CloudDownloadFeedback
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel

/**
 * Tells the user what became of a request to download tracks. Every page that asks [viewModel]
 * for downloads needs one; with two of them on a page, each message still shows once.
 */
@Composable
fun CloudDownloadToasts(viewModel: CloudDownloadsViewModel) {
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.feedback.collect { feedback ->
            val text = when (feedback) {
                is CloudDownloadFeedback.Message -> context.getString(feedback.text)
                is CloudDownloadFeedback.Queued -> context.resources.getQuantityString(
                    if (feedback.isPaused) {
                        R.plurals.download_queued_while_paused
                    } else {
                        R.plurals.cloud_download_selected_started
                    },
                    feedback.count,
                    feedback.count
                )
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
}
