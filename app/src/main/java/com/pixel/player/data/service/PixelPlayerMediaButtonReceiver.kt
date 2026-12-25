@file:Suppress("DEPRECATION")
package com.pixel.player.data.service

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.core.content.IntentCompat
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.util.UnstableApi
import timber.log.Timber

/**
 * Whether a media key may start playback from a closed app: only the first press of a play key,
 * as in Media3's own receiver. A start for any other event (key up, repeats, pause, next) has
 * nothing to play and would stop the service again.
 */
internal fun isPlayKeyPress(action: Int, repeatCount: Int, keyCode: Int): Boolean =
    action == KeyEvent.ACTION_DOWN && repeatCount == 0 && when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_HEADSETHOOK -> true
        else -> false
    }

internal fun Intent.isPlayKeyPress(): Boolean {
    val event = IntentCompat.getParcelableExtra(this, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        ?: return false
    return isPlayKeyPress(event.action, event.repeatCount, event.keyCode)
}

@Suppress("DEPRECATION")
class PixelPlayerMediaButtonReceiver : MediaButtonReceiver() {

    @OptIn(UnstableApi::class)
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) {
            super.onReceive(context, intent)
            return
        }
        if (!intent.isPlayKeyPress()) return

        MusicService.markPendingTemporaryForegroundStart()
        try {
            super.onReceive(context, intent)
        } catch (e: IllegalStateException) {
            MusicService.unmarkPendingTemporaryForegroundStart()
            Timber.tag(TAG).w(e, "Media button start denied while app cached")
        } catch (throwable: Throwable) {
            MusicService.unmarkPendingTemporaryForegroundStart()
            Timber.tag(TAG).w(throwable, "Media button dispatch failed before MusicService start")
            throw throwable
        }
    }

    /** The library reports a refused start here instead of throwing. */
    @RequiresApi(Build.VERSION_CODES.S)
    @OptIn(UnstableApi::class)
    override fun onForegroundServiceStartNotAllowedException(
        intent: Intent,
        e: ForegroundServiceStartNotAllowedException,
    ) {
        MusicService.unmarkPendingTemporaryForegroundStart()
        Timber.tag(TAG).w(e, "Media button start refused in the background")
    }

    companion object {
        private const val TAG = "MediaButtonReceiver"
    }
}
