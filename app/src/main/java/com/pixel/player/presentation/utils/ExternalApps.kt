package com.pixel.player.presentation.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityOptionsCompat
import androidx.core.net.toUri
import com.pixel.player.R

/**
 * [rememberLauncherForActivityResult] for a [contract] that opens another app, such as a file
 * picker. Some devices have none: launching it then shows a message instead of closing this app.
 */
@Composable
fun <I, O> rememberPickerLauncher(
    contract: ActivityResultContract<I, O>,
    onResult: (O) -> Unit
): ActivityResultLauncher<I> {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(contract, onResult)
    return remember(context, launcher) { PickerLauncher(context, launcher) }
}

private class PickerLauncher<I>(
    private val context: Context,
    private val launcher: ActivityResultLauncher<I>
) : ActivityResultLauncher<I>() {
    override val contract: ActivityResultContract<I, *> get() = launcher.contract

    override fun launch(input: I, options: ActivityOptionsCompat?) =
        context.runOrExplain(R.string.no_app_to_pick_files) { launcher.launch(input, options) }

    override fun unregister() = launcher.unregister()
}

/** Opens [url] in the browser, or says that no app can. */
fun Context.openLink(url: String) = runOrExplain(R.string.song_info_open_source_failed) {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
}

private inline fun Context.runOrExplain(@StringRes message: Int, open: () -> Unit) {
    try {
        open()
        return
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
