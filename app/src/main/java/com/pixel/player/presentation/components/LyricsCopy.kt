package com.pixel.player.presentation.components

import android.content.ClipData
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

/** Copies the given text and confirms it with the given message. */
@Composable
internal fun rememberLyricsCopier(): (text: String, confirmation: String) -> Unit {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.lyrics)
    val scope = rememberCoroutineScope()
    return remember(clipboard, context, clipLabel, scope) {
        copy@{ text, confirmation ->
            if (text.isBlank()) return@copy
            scope.launch {
                try {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, text)))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Failed to copy lyrics to the clipboard")
                    return@launch
                }
                // Android 13+ confirms clipboard writes with its own overlay.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, confirmation, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
